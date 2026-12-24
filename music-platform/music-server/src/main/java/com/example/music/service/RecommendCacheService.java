package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.entity.RecommendCache;
import com.example.music.mapper.RecommendCacheMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 应用层推荐结果缓存。只有 LangGraph 成功输出才写；失败/回退结果不缓存，下次继续重试。
 * context_hash 包含场景、用户、limit、锚点、日期、召回候选（含标签与各分项）；任何变化自然 miss。
 * 显式失效：标签变更清全部；用户行为/收藏变更清该用户。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendCacheService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final RecommendCacheMapper cacheMapper;
    private final ObjectMapper objectMapper;

    public String contextHash(String scenario, Long userId, int limit, Long anchorSongId, String date,
                              List<Map<String, Object>> recall) {
        try {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("scenario", scenario);
            root.put("user_id", userId);
            root.put("limit", limit);
            root.put("anchor_song_id", anchorSongId);
            root.put("date", date);
            List<Map<String, Object>> cand = new ArrayList<>();
            for (Map<String, Object> r : recall) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("songId", r.get("songId"));
                for (String k : List.of("score", "vectorScore", "tagSimilarity", "userTagScore",
                        "hotScore", "freshScore", "vocalType", "languageGroup", "style", "instrument",
                        "emotion", "scene", "theme")) {
                    if (r.containsKey(k)) m.put(k, r.get(k));
                }
                cand.add(m);
            }
            root.put("candidates", cand);
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writeValueAsString(root).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("recommend cache hash failed", e);
        }
    }

    public CacheEntry get(String scenario, Long userId, String contextHash) {
        try {
            RecommendCache row = cacheMapper.selectOne(new LambdaQueryWrapper<RecommendCache>()
                    .eq(RecommendCache::getUserId, userId)
                    .eq(RecommendCache::getScene, scenario)
                    .eq(RecommendCache::getContextHash, contextHash)
                    .last("LIMIT 1"));
            if (row == null) return null;
            if (row.getExpiresAt() != null && row.getExpiresAt().isBefore(LocalDateTime.now(ZONE))) {
                cacheMapper.deleteById(row.getId());
                return null;
            }
            List<Long> ids = objectMapper.readValue(row.getSongIds(), new TypeReference<List<Long>>() {});
            List<Double> scores = row.getScores() == null || row.getScores().isBlank()
                    ? List.of() : objectMapper.readValue(row.getScores(), new TypeReference<List<Double>>() {});
            JsonNode path = row.getDecisionPath() == null ? objectMapper.createObjectNode()
                    : objectMapper.readTree(row.getDecisionPath());
            Map<Long, String> reasons = new LinkedHashMap<>();
            JsonNode reasonsNode = path.path("reasons");
            for (var it = reasonsNode.fields(); it.hasNext(); ) {
                var e = it.next();
                try { reasons.put(Long.parseLong(e.getKey()), e.getValue().asText("")); } catch (Exception ignored) {}
            }
            Map<String, Object> usage = new LinkedHashMap<>();
            JsonNode usageNode = path.path("usage");
            for (var it = usageNode.fields(); it.hasNext(); ) {
                var e = it.next();
                usage.put(e.getKey(), e.getValue().isNumber() ? e.getValue().asLong() : e.getValue().asText());
            }
            return new CacheEntry(ids, scores, reasons, path.path("engine").asText("langgraph-deepseek"),
                    path.path("model").asText("deepseek-flash"), usage,
                    path.path("decisionLatencyMs").asInt(0), row.getCreatedAt());
        } catch (Exception e) {
            log.warn("推荐缓存读取失败，将重新召回/决策：{}", e.toString());
            return null;
        }
    }

    @Transactional
    public void put(String scenario, Long userId, String contextHash, Long anchorSongId,
                    List<Long> ids, List<Double> scores, String engine, String model,
                    Map<Long, String> reasons, Map<String, Object> usage, int decisionLatencyMs) {
        try {
            String idsJson = objectMapper.writeValueAsString(ids);
            String scoresJson = objectMapper.writeValueAsString(scores);
            Map<String, Object> path = new LinkedHashMap<>();
            path.put("engine", engine);
            path.put("model", model);
            path.put("reasons", reasons);
            path.put("usage", usage == null ? Map.of() : usage);
            path.put("decisionLatencyMs", decisionLatencyMs);
            RecommendCache old = cacheMapper.selectOne(new LambdaQueryWrapper<RecommendCache>()
                    .eq(RecommendCache::getUserId, userId).eq(RecommendCache::getScene, scenario)
                    .eq(RecommendCache::getContextHash, contextHash).last("LIMIT 1"));
            if (old != null) cacheMapper.deleteById(old.getId());
            RecommendCache row = new RecommendCache();
            row.setUserId(userId); row.setScene(scenario); row.setContextHash(contextHash);
            row.setAnchorSongId(anchorSongId); row.setSongIds(idsJson); row.setScores(scoresJson);
            row.setDecisionPath(objectMapper.writeValueAsString(path));
            row.setExpiresAt(expiryFor(scenario));
            cacheMapper.insert(row);
            log.info("推荐结果写入缓存 scene={} userId={} cachedSongs={} expiresAt={}", scenario, userId, ids.size(), row.getExpiresAt());
        } catch (Exception e) {
            // 缓存只是加速层：写失败不影响本次推荐返回。
            log.warn("推荐缓存写入失败（不影响本次返回）：{}", e.toString());
        }
    }

    public void invalidateAll() {
        try { cacheMapper.delete(new LambdaQueryWrapper<>()); log.info("推荐缓存全部失效"); }
        catch (Exception e) { log.warn("推荐缓存全部失效失败：{}", e.toString()); }
    }

    public void invalidateUser(Long userId) {
        if (userId == null) return;
        try {
            cacheMapper.delete(new LambdaQueryWrapper<RecommendCache>().eq(RecommendCache::getUserId, userId));
            log.info("推荐缓存失效 userId={}", userId);
        } catch (Exception e) { log.warn("推荐缓存用户失效失败 uid={}：{}", userId, e.toString()); }
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    public void cleanupExpired() {
        try {
            int n = cacheMapper.delete(new LambdaQueryWrapper<RecommendCache>()
                    .lt(RecommendCache::getExpiresAt, LocalDateTime.now(ZONE)));
            if (n > 0) log.info("清理过期推荐缓存 {} 条", n);
        } catch (Exception e) { log.debug("清理过期推荐缓存失败：{}", e.toString()); }
    }

    private static LocalDateTime expiryFor(String scenario) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        return switch (scenario) {
            case "DAILY" -> RecommendTimeUtils.nextDailyRefresh();
            case "GUESS" -> now.plusMinutes(30);
            case "SIMILAR" -> now.plusHours(6);
            case "TEMP_PLAYLIST" -> now.plusMinutes(15);
            default -> now.plusMinutes(15);
        };
    }

    public record CacheEntry(List<Long> songIds, List<Double> scores, Map<Long, String> reasons,
                             String engine, String model, Map<String, Object> usage,
                             int decisionLatencyMs, LocalDateTime createdAt) {
    }
}
