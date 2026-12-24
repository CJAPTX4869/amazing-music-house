package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.dto.RecommendTagBatchDTO;
import com.example.music.entity.Song;
import com.example.music.entity.SongTag;
import com.example.music.event.RecommendTagsChangedEvent;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.SongTagMapper;
import com.example.music.mapper.SongEmbeddingMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * 阶段 2 离线打标：Spring Boot 调 DeepSeek，校验后写 song_tag（source=llm）。
 * FastAPI 不参与；本服务只做离线批量任务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendTagBatchService {

    private static final int BATCH_SIZE = 10;
    private static final int MAX_PROMPT_LYRICS = 450;
    private static final Pattern TIMESTAMP_PREFIX = Pattern.compile("^\\[[^\\]]+\\]");

    private final SongMapper songMapper;
    private final SongTagMapper songTagMapper;
    private final SongEmbeddingMapper songEmbeddingMapper;
    private final RecommendTagService recommendTagService;
    private final FileStorageService fileStorageService;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final ApplicationEventPublisher eventPublisher;
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Value("${LLM_BASE_URL:https://api.deepseek.com/v1}")
    private String llmBaseUrl;

    @Value("${LLM_MODEL:deepseek-chat}")
    private String llmModel;

    @Value("${LLM_API_KEY:}")
    private String llmApiKey;

    public Map<String, Object> run(RecommendTagBatchDTO dto) {
        if (!running.compareAndSet(false, true)) {
            throw new BusinessException(409, "已有批量打标任务运行中，请稍后再试");
        }
        try {
            return runInternal(dto);
        } finally {
            running.set(false);
        }
    }

    private Map<String, Object> runInternal(RecommendTagBatchDTO dto) {
        if (!StringUtils.hasText(llmApiKey)) {
            throw new BusinessException(500, "LLM_API_KEY 未配置");
        }
        RecommendTagBatchDTO req = dto == null ? new RecommendTagBatchDTO() : dto;
        boolean force = Boolean.TRUE.equals(req.getForce());
        JsonNode dimensions = recommendTagService.vocab().path("dimensions");

        List<Song> all = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .eq(Song::getDeleted, 0).eq(Song::getStatus, 1).orderByAsc(Song::getId));
        Map<Long, Song> byId = new HashMap<>();
        for (Song s : all) byId.put(s.getId(), s);

        List<SongTag> allTags = songTagMapper.selectList(null);
        Set<Long> manualIds = new HashSet<>();
        Set<Long> llmIds = new HashSet<>();
        for (SongTag t : allTags) {
            if ("manual".equals(t.getSource())) manualIds.add(t.getSongId());
            if ("llm".equals(t.getSource())) llmIds.add(t.getSongId());
        }

        List<Song> candidates = new ArrayList<>();
        if (req.getSongIds() != null && !req.getSongIds().isEmpty()) {
            for (Long id : req.getSongIds()) {
                Song s = byId.get(id);
                if (s != null) candidates.add(s);
            }
        } else {
            int limit = req.getLimit() == null ? 500 : Math.min(500, req.getLimit());
            for (Song s : all) {
                if (manualIds.contains(s.getId())) continue;
                if (!force && llmIds.contains(s.getId())) continue;
                candidates.add(s);
                if (candidates.size() >= limit) break;
            }
        }

        int skippedManual = 0, skippedExisting = 0, processed = 0, failed = 0, tagsWritten = 0, batches = 0;
        List<String> errors = new ArrayList<>();
        List<Long> processedIds = new ArrayList<>();
        List<Song> toRun = new ArrayList<>();
        for (Song s : candidates) {
            if (manualIds.contains(s.getId())) { skippedManual++; continue; }
            if (!force && llmIds.contains(s.getId())) { skippedExisting++; continue; }
            toRun.add(s);
        }

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        for (int from = 0; from < toRun.size(); from += BATCH_SIZE) {
            List<Song> batch = toRun.subList(from, Math.min(toRun.size(), from + BATCH_SIZE));
            batches++;
            try {
                ArrayNode songsNode = objectMapper.createArrayNode();
                for (Song s : batch) {
                    ObjectNode n = objectMapper.createObjectNode();
                    n.put("id", s.getId());
                    n.put("title", safe(s.getTitle()));
                    n.put("artist", safe(s.getArtist()));
                    n.put("album", safe(s.getAlbum()));
                    String lyric = lyricSnippet(s.getLyricPath());
                    n.put("lyric_snippet", lyric.isEmpty() ? null : lyric);
                    songsNode.add(n);
                }
                String prompt = buildPrompt(dimensions, songsNode);
                JsonNode result = callDeepSeek(prompt);
                Map<Long, JsonNode> got = new HashMap<>();
                for (JsonNode x : result.path("songs")) {
                    if (x.has("id")) got.put(x.get("id").asLong(), x);
                }
                for (Song s : batch) {
                    try {
                        JsonNode x = got.get(s.getId());
                        if (x == null) { failed++; errors.add(s.getId() + ": 模型未返回"); continue; }
                        List<String> songErrors = new ArrayList<>();
                        List<SongTag> rows = buildRows(s.getId(), x, dimensions, songErrors);
                        if (!songErrors.isEmpty()) {
                            failed++; errors.add(s.getId() + ": " + String.join("; ", songErrors));
                            continue;
                        }
                        // 每首歌一个事务：删旧 llm 标签 + 写新标签；插入失败整首歌回滚，不留下半套标签
                        txTemplate.executeWithoutResult(status -> {
                            songTagMapper.delete(new LambdaQueryWrapper<SongTag>()
                                    .eq(SongTag::getSongId, s.getId()).eq(SongTag::getSource, "llm"));
                            for (SongTag row : rows) songTagMapper.insert(row);
                            // 标签已变，旧向量立即失效；后续 embed-batch 按缺失自动重算
                            songEmbeddingMapper.deleteById(s.getId());
                        });
                        processed++; tagsWritten += rows.size();
                        processedIds.add(s.getId());
                    } catch (Exception e) {
                        failed++;
                        errors.add(s.getId() + ": " + shortMsg(e));
                        log.warn("推荐标签 song {} 写库失败: {}", s.getId(), e.toString());
                    }
                }
            } catch (Exception e) {
                failed += batch.size();
                errors.add("batch " + batches + ": " + shortMsg(e));
                log.warn("推荐标签 batch {} 失败: {}", batches, e.toString());
            }
        }

        // 批量完成后统一触发，事务均已提交；监听器会自动重算这些歌的向量并刷新 user_tag。
        if (!processedIds.isEmpty()) {
            eventPublisher.publishEvent(new RecommendTagsChangedEvent(processedIds));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("model", llmModel);
        out.put("requested", candidates.size());
        out.put("processed", processed);
        out.put("failed", failed);
        out.put("skippedManual", skippedManual);
        out.put("skippedExisting", skippedExisting);
        out.put("tagsWritten", tagsWritten);
        out.put("batches", batches);
        out.put("errors", errors.size() > 30 ? errors.subList(0, 30) : errors);
        return out;
    }

    private String buildPrompt(JsonNode dimensions, ArrayNode songs) throws Exception {
        StringBuilder schema = new StringBuilder();
        for (var it = dimensions.fields(); it.hasNext(); ) {
            var e = it.next();
            JsonNode d = e.getValue();
            String nav = d.path("navigationGroup").isTextual() ? d.path("navigationGroup").asText() : "系统属性";
            schema.append("- ").append(e.getKey()).append(" [").append(nav).append("]: ")
                    .append(d.path("required").asBoolean() ? "必填" : "可空").append("; ")
                    .append(d.path("multi").asBoolean() ? "多选最多" + d.path("max").asInt() : "单选")
                    .append("。允许值: ");
            List<String> vals = new ArrayList<>();
            for (JsonNode v : d.path("values")) {
                String s = v.asText();
                if (d.path("descriptions").has(s)) s += "(" + d.path("descriptions").get(s).asText() + ")";
                vals.add(s);
            }
            schema.append(String.join(", ", vals)).append('\n');
        }
        String songJson = objectMapper.writeValueAsString(songs);
        return "你是音乐标签标注专家。请为下面 " + songs.size() + " 首歌曲输出结构化标签。\n" +
                "这是借鉴网易云音乐歌单“语种/风格/场景/情感/主题”五类导航体系的歌曲级标签试行版。theme 是内容来源/文化主题（如影视原声、动漫/二次元、游戏、校园、经典老歌、现场Live、翻唱），不是曲风；风格用 style。\n" +
                "维度与词表:\n" + schema + "\n" +
                "规则:\n" +
                "1. vocal_type=纯音乐 时 language_group/language 必须为空；纯音乐仍需 style、emotion、instrument；scene/theme 可空。\n" +
                "2. style 1~2；instrument 0~2；emotion 1~3；scene 0~3；theme 0~2。没有把握就省略；不能造词。\n" +
                "3. theme 仅在确实属于该主题时选择，不要为了填满而贴“其他”。特别注意：校园属于 theme（主题），不属于 scene（场景）；游戏只有在真的指游戏/游戏音乐时才填。\n" +
                "4. 只输出 JSON 对象：{\"songs\":[{\"id\":123,\"vocal_type\":\"歌曲\",\"language_group\":\"欧美\",\"language\":\"英语\",\"style\":[\"摇滚\"],\"instrument\":[\"吉他\"],\"emotion\":[\"热血\"],\"scene\":[\"运动\"],\"theme\":[\"游戏\"],\"confidence\":{\"vocal_type\":0.9,\"language\":0.8,\"style\":0.8,\"instrument\":0.6,\"emotion\":0.7,\"scene\":0.5,\"theme\":0.5}}]}\n" +
                "language/instrument/scene/theme 允许 null 或空数组；confidence 0~1。只输出 JSON，不要 markdown。\n" +
                "歌曲数据:\n" + songJson;
    }

    private JsonNode callDeepSeek(String prompt) throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", llmModel);
        ArrayNode messages = body.putArray("messages");
        ObjectNode sys = messages.addObject();
        sys.put("role", "system");
        sys.put("content", "你是严谨的音乐标签标注器，只输出符合要求的 JSON。");
        ObjectNode user = messages.addObject();
        user.put("role", "user");
        user.put("content", prompt);
        body.put("temperature", 0.1);
        body.put("max_tokens", 4000);
        body.put("stream", false);
        body.putObject("response_format").put("type", "json_object");

        String endpoint = llmBaseUrl.endsWith("/") ? llmBaseUrl + "chat/completions" : llmBaseUrl + "/chat/completions";
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(180))
                .header("Authorization", "Bearer " + llmApiKey)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            String text = resp.body() == null ? "" : resp.body().replaceAll("\\s+", " ");
            throw new IllegalStateException("DeepSeek HTTP " + resp.statusCode() + ": " +
                    text.substring(0, Math.min(300, text.length())));
        }
        JsonNode root = objectMapper.readTree(resp.body());
        String content = root.path("choices").path(0).path("message").path("content").asText("");
        if (content.isBlank()) throw new IllegalStateException("DeepSeek 返回空 content");
        return objectMapper.readTree(content);
    }

    private List<SongTag> buildRows(long songId, JsonNode x, JsonNode dimensions, List<String> errors) {
        List<SongTag> rows = new ArrayList<>();
        boolean instrumental = "纯音乐".equals(x.path("vocal_type").asText());
        for (var it = dimensions.fields(); it.hasNext(); ) {
            var e = it.next();
            String dim = e.getKey();
            JsonNode def = e.getValue();
            List<String> allowed = new ArrayList<>();
            for (JsonNode v : def.path("values")) allowed.add(v.asText());
            List<String> values = new ArrayList<>();
            JsonNode raw = x.get(dim);
            if (raw != null && !raw.isNull()) {
                if (raw.isArray()) {
                    for (JsonNode v : raw) if (!v.isNull()) values.add(v.asText());
                } else if (!raw.asText().isBlank()) {
                    values.add(raw.asText());
                }
            }
            if (instrumental && ("language_group".equals(dim) || "language".equals(dim))) {
                values.clear();
            }
            for (String v : values) if (!allowed.contains(v)) errors.add(dim + " 非法值 " + v);
            if (values.size() > def.path("max").asInt(1)) errors.add(dim + " 超过上限");
            if (def.path("required").asBoolean() && values.isEmpty()) errors.add(dim + " 缺失");
            if (!errors.isEmpty()) continue;
            double conf = x.path("confidence").path(dim).asDouble(0.8);
            if (!Double.isFinite(conf)) conf = 0.8;
            conf = Math.max(0.0, Math.min(1.0, conf));
            for (String v : values) {
                SongTag row = new SongTag();
                row.setSongId(songId);
                row.setDimension(dim);
                row.setTag(v);
                row.setWeight(BigDecimal.valueOf(conf));
                row.setSource("llm");
                row.setModel(llmModel);
                rows.add(row);
            }
        }
        return rows;
    }

    private String lyricSnippet(String path) {
        if (!StringUtils.hasText(path)) return "";
        try (InputStream in = fileStorageService.loadAsResource(path).getInputStream()) {
            byte[] buf = in.readNBytes(3000);
            String raw = new String(buf, StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder();
            for (String ln : raw.split("\\R")) {
                String s = TIMESTAMP_PREFIX.matcher(ln).replaceFirst("").trim();
                if (s.isEmpty() || s.startsWith("作词") || s.startsWith("作曲") || s.startsWith("编曲")
                        || s.startsWith("词：") || s.startsWith("曲：")) continue;
                if (!s.matches(".*[A-Za-z\\u4e00-\\u9fff\\u3040-\\u30ff].*")) continue;
                if (!sb.isEmpty()) sb.append(" / ");
                sb.append(s);
                if (sb.length() >= MAX_PROMPT_LYRICS) break;
            }
            return sb.length() > MAX_PROMPT_LYRICS ? sb.substring(0, MAX_PROMPT_LYRICS) : sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private static String shortMsg(Exception e) {
        String s = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return s.length() > 250 ? s.substring(0, 250) : s;
    }
}
