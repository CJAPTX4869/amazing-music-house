package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.common.response.ResultCode;
import com.example.music.entity.Song;
import com.example.music.mapper.SongMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 语义搜歌：曲库向量索引（内存）+ 余弦相似度检索。
 * <p>
 * 设计：
 * 1. 索引首次使用时后台构建（全部上架歌曲的 标题/歌手/专辑/标签/歌词 → BGE-M3 向量）；
 * 2. 构建结果落盘缓存 storage/ai/song-embeddings.json，重启直接加载不再重新计费；
 * 3. 962 首规模无需独立向量库，纯内存余弦即可（毫秒级）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SemanticSearchService {

    /** SiliconFlow embedding 单请求批量上限内取安全值 */
    private static final int BATCH_SIZE = 32;
    /** 歌词参与向量化的最大字符数（控制成本，bge-m3 长文本支持充足） */
    private static final int LYRIC_MAX_CHARS = 600;
    private static final Path CACHE_FILE = Paths.get(System.getProperty("user.dir"), "storage", "ai", "song-embeddings.json");

    private final SongMapper songMapper;
    private final ObjectMapper objectMapper;
    private final FileStorageService fileStorageService;

    @Value("${spring.ai.openai.api-key:}")
    private String apiKey;
    @Value("${spring.ai.openai.base-url:https://api.siliconflow.cn}")
    private String baseUrl;
    @Value("${spring.ai.openai.embedding.options.model:BAAI/bge-m3}")
    private String embedModel;

    /** 向量客户端按需构建（自动装配在无 key 时会让应用起不来，故手动懒加载） */
    private volatile EmbeddingModel embeddingClient;

    private EmbeddingModel embeddingClient() {
        if (!isConfigured()) {
            throw new BusinessException(ResultCode.SERVER_ERROR,
                    "AI 功能未配置：请在 .env.local 设置 SILICONFLOW_API_KEY 后重启服务");
        }
        EmbeddingModel client = embeddingClient;
        if (client == null) {
            synchronized (this) {
                if (embeddingClient == null) {
                    OpenAiApi api = OpenAiApi.builder()
                            .baseUrl(baseUrl)
                            .apiKey(apiKey)
                            .build();
                    embeddingClient = new OpenAiEmbeddingModel(api, MetadataMode.EMBED,
                            OpenAiEmbeddingOptions.builder().model(embedModel).build());
                }
                client = embeddingClient;
            }
        }
        return client;
    }

    /** 一首已向量化歌曲（record 供 Jackson 直接序列化缓存） */
    public record IndexedSong(long id, String title, String artist, String album, float[] vec) {}

    /** 磁盘缓存封装：模型、维度、曲库元数据签名任一变化都不得复用。 */
    public record EmbeddingCache(String model, String baseUrl, int dimension, String signature, List<IndexedSong> songs) {}

    private volatile List<IndexedSong> index;
    private final AtomicBoolean building = new AtomicBoolean(false);
    private final AtomicLong generation = new AtomicLong();

    /**
     * 主动失效内存索引（歌曲增删改、上下架、歌词/标签变更后调用）。
     * generation 递增后，正在构建的旧任务不会把过期结果写回。
     */
    public void invalidateIndex() {
        generation.incrementAndGet();
        index = null;
    }

    /** AI 通道是否已配置密钥 */
    public boolean isConfigured() {
        return StringUtils.hasText(apiKey);
    }

    /** 状态概览（运维/前端探测用） */
    public java.util.Map<String, Object> status() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("configured", isConfigured());
        m.put("indexed", index != null);
        m.put("count", index == null ? 0 : index.size());
        m.put("building", building.get());
        return m;
    }

    /**
     * 语义搜歌。索引未就绪时返回空列表（前端可轮询 /ai/status 看 building）。
     */
    public List<java.util.Map<String, Object>> search(String query, int limit) {
        if (!isConfigured()) {
            throw new BusinessException(ResultCode.SERVER_ERROR,
                    "AI 功能未配置：请在 .env.local 设置 SILICONFLOW_API_KEY 后重启服务");
        }
        ensureIndex();
        List<IndexedSong> snapshot = index;
        if (snapshot == null || snapshot.isEmpty()) {
            return List.of();
        }
        float[] qv = embeddingClient().embed(query);
        float[] first = snapshot.get(0).vec();
        if (first == null || qv.length != first.length) {
            invalidateIndex();
            throw new BusinessException(ResultCode.SERVER_ERROR, "语义索引与当前模型维度不一致，已重置，请稍后重试");
        }
        record Hit(IndexedSong song, double score) {}
        List<Hit> hits = new ArrayList<>(snapshot.size());
        for (IndexedSong s : snapshot) {
            hits.add(new Hit(s, cosine(qv, s.vec())));
        }
        hits.sort((a, b) -> Double.compare(b.score(), a.score()));
        List<java.util.Map<String, Object>> out = new ArrayList<>(limit);
        for (int i = 0; i < Math.min(limit, hits.size()); i++) {
            IndexedSong s = hits.get(i).song();
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", s.id());
            row.put("title", s.title());
            row.put("artist", s.artist());
            row.put("album", s.album());
            row.put("score", Math.round(hits.get(i).score() * 1000) / 1000.0);
            out.add(row);
        }
        return out;
    }

    /** 未构建则触发后台构建；构建中直接返回（幂等） */
    private void ensureIndex() {
        if (index != null || !building.compareAndSet(false, true)) {
            return;
        }
        long buildGeneration = generation.get();
        Thread worker = new Thread(() -> buildIndex(buildGeneration), "ai-index-builder");
        worker.setDaemon(true);
        worker.start();
    }

    /** 构建向量索引：优先加载落盘缓存（模型/维度/元数据签名一致才复用），否则全量向量化 */
    private void buildIndex(long buildGeneration) {
        try {
            List<Song> songs = songMapper.selectList(new LambdaQueryWrapper<Song>()
                    .eq(Song::getStatus, 1)); // @TableLogic 自动过滤已删；只索引上架歌曲
            if (songs.isEmpty()) {
                // 空库不能固化为"已建成空索引"：保持 null，之后新增歌曲仍会自动重建。
                if (buildGeneration == generation.get()) {
                    index = null;
                }
                return;
            }
            String signature = signatureOf(songs);
            List<IndexedSong> cached = loadCache(songs, signature);
            if (cached != null) {
                if (buildGeneration == generation.get()) {
                    index = List.copyOf(cached);
                    log.info("语义索引从缓存加载：{} 首", cached.size());
                }
                return;
            }
            log.info("开始构建语义索引：{} 首（批量 {}）", songs.size(), BATCH_SIZE);
            List<IndexedSong> built = new ArrayList<>(songs.size());
            for (int i = 0; i < songs.size(); i += BATCH_SIZE) {
                if (buildGeneration != generation.get()) {
                    log.info("语义索引构建期间曲库已变化，放弃本次旧结果");
                    return;
                }
                List<Song> chunk = songs.subList(i, Math.min(i + BATCH_SIZE, songs.size()));
                List<String> texts = chunk.stream().map(this::toText).toList();
                List<float[]> vecs = embeddingClient().embed(texts);
                for (int j = 0; j < chunk.size(); j++) {
                    Song s = chunk.get(j);
                    built.add(new IndexedSong(s.getId(), s.getTitle(), s.getArtist(),
                            s.getAlbum() == null ? "" : s.getAlbum(), vecs.get(j)));
                }
                log.info("语义索引进度 {}/{}", Math.min(i + BATCH_SIZE, songs.size()), songs.size());
            }
            if (buildGeneration == generation.get()) {
                index = List.copyOf(built);
                saveCache(built, signature);
                log.info("语义索引构建完成：{} 首，已落盘缓存", built.size());
            }
        } catch (Exception e) {
            log.error("语义索引构建失败（下次请求将重试）", e);
            if (buildGeneration == generation.get()) {
                index = null;
            }
        } finally {
            building.set(false);
        }
    }

    /** 向量化文本：标题 + 歌手 + 专辑 + 标签 + 歌词片段（全部可缺省） */
    private String toText(Song s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.getTitle() == null ? "" : s.getTitle()).append(' ');
        sb.append(s.getArtist() == null ? "" : s.getArtist()).append(' ');
        if (StringUtils.hasText(s.getAlbum())) {
            sb.append(s.getAlbum()).append(' ');
        }
        if (StringUtils.hasText(s.getLyricPath())) {
            Path lrc = null;
            try {
                // 走存储抽象层取文件：本地模式拿到真实路径，OBS 模式先落临时文件
                lrc = fileStorageService.downloadToTempFile(s.getLyricPath());
                if (Files.exists(lrc)) {
                    String lyric = Files.readString(lrc).replaceAll("\\[\\d{2}:\\d{2}[.:]\\d{2,3}\\]", " ").trim();
                    if (lyric.length() > LYRIC_MAX_CHARS) {
                        lyric = lyric.substring(0, LYRIC_MAX_CHARS);
                    }
                    sb.append(lyric);
                }
            } catch (Exception ignore) {
                // 单首歌词读取失败不阻断索引
            } finally {
                fileStorageService.cleanupTempFile(lrc);
            }
        }
        return sb.toString();
    }

    /** 缓存校验：模型、baseUrl、维度、曲库内容签名全部一致才复用。 */
    private List<IndexedSong> loadCache(List<Song> songs, String expectedSignature) {
        if (!Files.exists(CACHE_FILE)) {
            return null;
        }
        try {
            String json = Files.readString(CACHE_FILE);
            EmbeddingCache cache = objectMapper.readValue(json, new TypeReference<EmbeddingCache>() {});
            List<IndexedSong> cached = cache.songs();
            if (cached == null || cache.dimension() <= 0
                    || !embedModel.equals(cache.model()) || !baseUrl.equals(cache.baseUrl())
                    || !expectedSignature.equals(cache.signature())
                    || cached.size() != songs.size()) {
                log.info("语义索引缓存已过期（模型/维度/元数据签名不一致），将重建");
                return null;
            }
            for (IndexedSong item : cached) {
                if (item.vec() == null || item.vec().length != cache.dimension()) {
                    log.info("语义索引缓存存在维度异常，将重建");
                    return null;
                }
            }
            return cached;
        } catch (Exception e) {
            log.warn("语义索引缓存读取失败，将重建：{}", e.getMessage());
        }
        return null;
    }

    private void saveCache(List<IndexedSong> data, String signature) {
        try {
            Files.createDirectories(CACHE_FILE.getParent());
            int dimension = data.isEmpty() || data.get(0).vec() == null ? 0 : data.get(0).vec().length;
            EmbeddingCache cache = new EmbeddingCache(embedModel, baseUrl, dimension, signature, data);
            Files.writeString(CACHE_FILE, objectMapper.writeValueAsString(cache));
        } catch (Exception e) {
            log.warn("语义索引缓存写盘失败（不影响本次使用）：{}", e.getMessage());
        }
    }

    /**
     * 仅对影响向量内容的字段做签名，不用易变的播放计数/更新时间；
     * 同时包含模型与 baseUrl，换模型后必然重建。
     */
    private String signatureOf(List<Song> songs) {
        StringBuilder sb = new StringBuilder();
        sb.append(embedModel).append('\n').append(baseUrl).append('\n');
        songs.stream().sorted(Comparator.comparing(Song::getId)).forEach(s -> sb
                .append(s.getId()).append('\u001f')
                .append(nullSafe(s.getTitle())).append('\u001f')
                .append(nullSafe(s.getArtist())).append('\u001f')
                .append(nullSafe(s.getAlbum())).append('\u001f')
                .append(nullSafe(s.getLyricPath())).append('\n'));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("计算语义索引签名失败", e);
        }
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    /** 余弦相似度（向量已单位化与否均可，除以各自模长） */
    private double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length && i < b.length; i++) {
            dot += (double) a[i] * b[i];
            na += (double) a[i] * a[i];
            nb += (double) b[i] * b[i];
        }
        if (na == 0 || nb == 0) {
            return 0;
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
