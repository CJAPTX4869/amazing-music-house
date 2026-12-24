package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.dto.RecommendEmbeddingBatchDTO;
import com.example.music.entity.Song;
import com.example.music.entity.SongEmbedding;
import com.example.music.entity.SongTag;
import com.example.music.mapper.SongEmbeddingMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.SongTagMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 阶段 2 离线向量：Spring Boot 调 SiliconFlow BGE-M3，写 song_embedding。
 * 文本 = 歌名/歌手/专辑 + 五类导航标签 + 系统属性（固定顺序拼接）。
 * 只有文本 hash 或模型变化才重算；force=true 才全量重算。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendEmbeddingService {

    private static final int BATCH_SIZE = 16;
    private static final String[] DIMENSION_ORDER = {
            "vocal_type", "language_group", "language", "style", "instrument", "emotion", "scene", "theme"
    };

    private final SongMapper songMapper;
    private final SongTagMapper songTagMapper;
    private final SongEmbeddingMapper songEmbeddingMapper;
    private final RecommendTagService recommendTagService;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Value("${EMBED_BASE_URL:https://api.siliconflow.cn/v1}")
    private String embedBaseUrl;

    @Value("${EMBED_MODEL:BAAI/bge-m3}")
    private String embedModel;

    @Value("${EMBED_API_KEY:${SILICONFLOW_API_KEY:}}")
    private String embedApiKey;

    public Map<String, Object> run(RecommendEmbeddingBatchDTO dto) {
        if (!running.compareAndSet(false, true)) {
            throw new BusinessException(409, "已有向量生成任务运行中，请稍后再试");
        }
        try {
            return runInternal(dto);
        } finally {
            running.set(false);
        }
    }

    private Map<String, Object> runInternal(RecommendEmbeddingBatchDTO dto) {
        if (!StringUtils.hasText(embedApiKey)) {
            throw new BusinessException(500, "EMBED_API_KEY 未配置");
        }
        RecommendEmbeddingBatchDTO req = dto == null ? new RecommendEmbeddingBatchDTO() : dto;
        boolean force = Boolean.TRUE.equals(req.getForce());
        JsonNode dimensions = recommendTagService.vocab().path("dimensions");

        List<Song> all = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .eq(Song::getDeleted, 0).eq(Song::getStatus, 1).orderByAsc(Song::getId));
        Map<Long, Song> byId = new HashMap<>();
        for (Song s : all) byId.put(s.getId(), s);

        List<Song> candidates = new ArrayList<>();
        int scanLimit = Integer.MAX_VALUE;
        boolean explicitIds = req.getSongIds() != null && !req.getSongIds().isEmpty();
        if (req.getSongIds() != null && !req.getSongIds().isEmpty()) {
            for (Long id : req.getSongIds()) {
                Song s = byId.get(id);
                if (s != null) candidates.add(s);
            }
        } else {
            // 增量扫描必须先检查全体歌曲，再筛选缺失/hash 过期的。
            // 旧实现固定只看前 limit 首：补齐这500首后下一轮仍只看同样500首，
            // 后面的歌曲永远不会生成向量（自动恢复会停在500左右）。
            scanLimit = req.getLimit() == null ? 500 : Math.min(500, Math.max(1, req.getLimit()));
            candidates = new ArrayList<>(all);
        }

        List<Long> candidateIds = new ArrayList<>();
        for (Song s : candidates) candidateIds.add(s.getId());
        Map<Long, List<SongTag>> tagsBySong = new HashMap<>();
        if (!candidateIds.isEmpty()) {
            List<SongTag> rows = songTagMapper.selectList(new LambdaQueryWrapper<SongTag>()
                    .in(SongTag::getSongId, candidateIds));
            for (SongTag t : rows) {
                tagsBySong.computeIfAbsent(t.getSongId(), k -> new ArrayList<>()).add(t);
            }
        }
        Map<Long, SongEmbedding> existing = new HashMap<>();
        for (SongEmbedding e : songEmbeddingMapper.selectList(null)) existing.put(e.getSongId(), e);

        List<Job> jobs = new ArrayList<>();
        int skippedExisting = 0;
        for (Song s : candidates) {
            String text = buildText(s, tagsBySong.getOrDefault(s.getId(), List.of()), dimensions);
            String hash = sha256(text);
            SongEmbedding old = existing.get(s.getId());
            if (!force && old != null && hash.equals(old.getContentHash()) && embedModel.equals(old.getModel())) {
                skippedExisting++;
                continue;
            }
            jobs.add(new Job(s, text, hash));
        }
        int eligible = jobs.size();
        if (!explicitIds && jobs.size() > scanLimit) {
            // 每次最多处理 limit 首缺失/过期歌曲；自动任务下一轮会从剩余缺失继续。
            jobs = new ArrayList<>(jobs.subList(0, scanLimit));
        }

        int processed = 0, failed = 0, tagsWritten = 0, batches = 0;
        List<String> errors = new ArrayList<>();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int from = 0; from < jobs.size(); from += BATCH_SIZE) {
            List<Job> batch = jobs.subList(from, Math.min(jobs.size(), from + BATCH_SIZE));
            batches++;
            try {
                List<JsonNode> embeddings = callEmbedding(batch);
                for (int i = 0; i < batch.size(); i++) {
                    Job job = batch.get(i);
                    try {
                        JsonNode vec = embeddings.get(i);
                        if (vec == null || !vec.isArray() || vec.isEmpty()) throw new IllegalStateException("空向量");
                        SongEmbedding row = new SongEmbedding();
                        row.setSongId(job.song.getId());
                        row.setModel(embedModel);
                        row.setDim(vec.size());
                        row.setVector(vec.toString());
                        row.setContentHash(job.hash);
                        tx.executeWithoutResult(status -> {
                            songEmbeddingMapper.deleteById(job.song.getId());
                            songEmbeddingMapper.insert(row);
                        });
                        processed++;
                        tagsWritten += vec.size();
                    } catch (Exception e) {
                        failed++;
                        errors.add(job.song.getId() + ": " + shortMsg(e));
                    }
                }
            } catch (Exception e) {
                failed += batch.size();
                errors.add("batch " + batches + ": " + shortMsg(e));
                log.warn("向量 batch {} 失败: {}", batches, e.toString());
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("model", embedModel);
        out.put("requested", candidates.size());
        out.put("eligible", eligible);
        out.put("processed", processed);
        out.put("skippedExisting", skippedExisting);
        out.put("failed", failed);
        out.put("batches", batches);
        out.put("vectorNumbers", tagsWritten);
        out.put("errors", errors.size() > 30 ? errors.subList(0, 30) : errors);
        return out;
    }

    private String buildText(Song s, List<SongTag> tags, JsonNode dimensions) {
        StringBuilder sb = new StringBuilder();
        sb.append("歌名: ").append(nullSafe(s.getTitle()));
        sb.append("\n歌手: ").append(nullSafe(s.getArtist()));
        if (StringUtils.hasText(s.getAlbum())) sb.append("\n专辑: ").append(s.getAlbum());
        // tags 行按维度固定顺序 + 同维度 tag 排序，保证同一份标签生成相同文本/哈希
        Map<String, String> labelOf = new HashMap<>();
        for (var it = dimensions.fields(); it.hasNext(); ) {
            var e = it.next();
            labelOf.put(e.getKey(), e.getValue().path("label").asText(e.getKey()));
        }
        for (String dim : DIMENSION_ORDER) {
            List<String> vals = new ArrayList<>();
            for (SongTag t : tags) if (dim.equals(t.getDimension()) && t.getTag() != null) vals.add(t.getTag());
            if (vals.isEmpty()) continue;
            vals.sort(Comparator.naturalOrder());
            sb.append('\n').append(labelOf.getOrDefault(dim, dim)).append(": ").append(String.join("、", vals));
        }
        return sb.toString();
    }

    private List<JsonNode> callEmbedding(List<Job> batch) throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", embedModel);
        ArrayNode input = body.putArray("input");
        for (Job job : batch) input.add(job.text);
        body.put("encoding_format", "float");

        String endpoint = embedBaseUrl.endsWith("/") ? embedBaseUrl + "embeddings" : embedBaseUrl + "/embeddings";
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(120))
                .header("Authorization", "Bearer " + embedApiKey)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            String text = resp.body() == null ? "" : resp.body().replaceAll("\\s+", " ");
            throw new IllegalStateException("Embedding HTTP " + resp.statusCode() + ": " +
                    text.substring(0, Math.min(300, text.length())));
        }
        JsonNode root = objectMapper.readTree(resp.body());
        JsonNode data = root.path("data");
        List<JsonNode> out = new ArrayList<>();
        for (int i = 0; i < batch.size(); i++) {
            JsonNode item = data.get(i);
            out.add(item == null ? null : item.path("embedding"));
        }
        return out;
    }

    private static String nullSafe(String s) { return s == null ? "" : s; }

    private static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String shortMsg(Exception e) {
        String s = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return s.length() > 250 ? s.substring(0, 250) : s;
    }

    private record Job(Song song, String text, String hash) {}
}
