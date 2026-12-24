package com.example.music.service;

import com.example.music.dto.RecommendTempPlaylistDTO;
import com.example.music.entity.UserTag;
import com.example.music.mapper.UserTagMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调 FastAPI + LangGraph /decide 的客户端。
 * 只能把 Spring 召回候选交出去，返回的 song_id 也只作为重排建议；非法/超时/失败全部交给调用方回退。
 * 不向日志输出任何 API key。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendDecisionClient {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final ObjectMapper objectMapper;
    private final UserTagMapper userTagMapper;

    @Value("${RECOMMEND_AI_ENABLED:true}")
    private boolean enabled;

    @Value("${RECOMMEND_AI_URL:http://127.0.0.1:8090}")
    private String baseUrl;

    @Value("${RECOMMEND_AI_TIMEOUT_SECONDS:20}")
    private int timeoutSec;

    public boolean isEnabled() {
        return enabled;
    }

    public DecisionResult decide(String scenario, Long userId, Long anchorSongId, int limit,
                                 List<Map<String, Object>> recall) {
        DecisionResult failed = new DecisionResult(List.of(), Map.of(), true, "spring-recall", "spring-recall",
                "decision client disabled or empty", Map.of(), 0);
        if (!enabled || recall == null || recall.isEmpty()) return failed;
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("scenario", scenario);
            body.put("user_id", userId);
            body.put("limit", limit);
            body.put("anchor_song_id", anchorSongId);
            body.put("date", LocalDate.now(ZONE).toString());
            body.put("profile", profileOf(userId));
            body.put("recent_song_ids", List.of());
            List<Map<String, Object>> candidates = new ArrayList<>();
            for (Map<String, Object> r : recall) candidates.add(agentCandidate(r));
            body.put("candidates", candidates);

            String endpoint = baseUrl.endsWith("/") ? baseUrl + "decide" : baseUrl + "/decide";
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSec))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("decision HTTP " + resp.statusCode() + ": " + shortText(resp.body(), 300));
            }
            JsonNode root = objectMapper.readTree(resp.body());
            List<Long> ids = new ArrayList<>();
            for (JsonNode n : root.path("ordered_song_ids")) ids.add(n.asLong());
            Map<Long, String> llmReasons = new LinkedHashMap<>();
            for (JsonNode item : root.path("items")) {
                long sid = item.path("song_id").asLong(-1);
                String reason = item.path("reason").asText("");
                if (sid >= 0 && !reason.isBlank()) llmReasons.put(sid, reason);
            }
            boolean fallback = root.path("fallback").asBoolean(true);
            JsonNode usage = root.path("usage");
            Map<String, Object> usageMap = new LinkedHashMap<>();
            if (usage.isObject()) {
                for (String k : List.of("prompt_tokens", "completion_tokens", "total_tokens",
                        "prompt_cache_hit_tokens", "prompt_cache_miss_tokens")) {
                    if (usage.has(k)) usageMap.put(k, usage.get(k).asLong());
                }
            }
            int latency = root.path("latency_ms").asInt(0);
            DecisionResult result = new DecisionResult(
                    ids,
                    llmReasons,
                    fallback,
                    root.path("engine").asText("langgraph"),
                    root.path("model").asText("unknown"),
                    root.path("error").isNull() ? null : root.path("error").asText(null),
                    usageMap,
                    latency);
            log.info("推荐决策调用 scenario={} candidates={} picked={} fallback={} model={} latencyMs={} usage={}",
                    scenario, recall.size(), ids.size(), fallback, result.model(), latency, usageMap);
            return result;
        } catch (Exception e) {
            log.warn("推荐决策服务调用失败，将回退 Spring 初排：scenario={} error={}", scenario, shortText(e.toString(), 300));
            return new DecisionResult(List.of(), Map.of(), true, "spring-recall", "spring-recall",
                    shortText(e.toString(), 300), Map.of(), 0);
        }
    }

    private List<Map<String, Object>> profileOf(Long userId) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (userId == null) return out;
        List<UserTag> rows = userTagMapper.selectList(new LambdaQueryWrapper<UserTag>()
                .eq(UserTag::getUserId, userId));
        rows.sort(Comparator.comparingDouble((UserTag t) -> -Math.abs(t.getWeight() == null ? 0.0 : t.getWeight())));
        for (UserTag t : rows) {
            if (out.size() >= 24) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("dimension", t.getDimension());
            m.put("tag", t.getTag());
            m.put("weight", t.getWeight());
            out.add(m);
        }
        return out;
    }

    /** 把 Spring 召回结果转成 Python 模型的 snake_case 契约；不发送 debug 的完整 reason 文本以外的数据。 */
    private Map<String, Object> agentCandidate(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("song_id", r.get("songId"));
        m.put("title", r.get("title"));
        m.put("artist", r.get("artist"));
        m.put("album", r.get("album"));
        m.put("score", r.get("score"));
        m.put("vector_score", r.get("vectorScore"));
        m.put("tag_similarity", r.get("tagSimilarity"));
        m.put("user_tag_score", r.get("userTagScore"));
        m.put("hot_score", r.get("hotScore"));
        m.put("fresh_score", r.get("freshScore"));
        m.put("reason", r.get("reason"));
        m.put("vocal_type", r.get("vocalType"));
        m.put("language_group", r.get("languageGroup"));
        m.put("language", r.get("language"));
        m.put("style", r.get("style"));
        m.put("instrument", r.get("instrument"));
        m.put("emotion", r.get("emotion"));
        m.put("scene", r.get("scene"));
        m.put("theme", r.get("theme"));
        return m;
    }

    private static String shortText(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    public record DecisionResult(List<Long> ids, Map<Long, String> reasons, boolean fallback, String engine, String model,
                                 String error, Map<String, Object> usage, int latencyMs) {
    }
}
