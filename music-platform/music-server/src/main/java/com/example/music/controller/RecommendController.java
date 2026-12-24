package com.example.music.controller;

import com.example.music.common.response.Result;
import com.example.music.common.exception.BusinessException;
import com.example.music.dto.RecommendTempPlaylistDTO;
import com.example.music.entity.Song;
import com.example.music.entity.UserTag;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.mapper.UserTagMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.security.RequireLogin;
import com.example.music.security.UserContext;
import com.example.music.service.RecommendRecallService;
import com.example.music.service.RecommendTimeUtils;
import com.example.music.service.RecommendTagService;
import com.example.music.service.RecommendDecisionClient;
import com.example.music.service.RecommendDecisionClient.DecisionResult;
import com.example.music.service.RecommendCacheService;
import com.example.music.service.RecommendCacheService.CacheEntry;
import com.example.music.service.SongService;
import com.example.music.vo.SongVO;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.LinkedHashSet;

/**
 * 正式推荐接口（当前阶段：Spring 召回初排直接作为推荐结果，FastAPI/LangGraph 尚未接入）。
 * - userId 从登录上下文取，不接受前端传入；
 * - 返回可直接播放的完整 SongVO + reason/score；debug 分项仍只在管理员调试接口暴露；
 * - 不写库。后续 LangGraph /decide 接入后，这里将接收其重排结果并保留降级 fallback。
 */
@RestController
@RequestMapping("/recommend")
@RequireLogin
@RequiredArgsConstructor
@Slf4j
public class RecommendController {

    private static final String ENGINE = "spring-recall";
    private static final String DECISION_LAYER = "not_connected";

    private final RecommendRecallService recallService;
    private final SongService songService;
    private final SongMapper songMapper;
    private final RecommendDecisionClient decisionClient;
    private final RecommendCacheService cacheService;
    private final UserTagMapper userTagMapper;
    private final RecommendTagService recommendTagService;

    @GetMapping("/guess")
    public Result<Map<String, Object>> guess(@RequestParam(defaultValue = "20") int limit) {
        int n = normLimit(limit);
        Long userId = UserContext.getUserId();
        Map<String, Object> out = applyDecision(recallService.guess(userId, poolSize(n)), "GUESS", userId, null, n);
        out.put("topTags", topTags(userId));
        return Result.success(out);
    }

    @GetMapping("/daily")
    public Result<Map<String, Object>> daily(@RequestParam(defaultValue = "20") int limit) {
        int n = normLimit(limit);
        Long userId = UserContext.getUserId();
        Map<String, Object> out = applyDecision(recallService.daily(userId, poolSize(n)), "DAILY", userId, null, n);
        out.put("date", RecommendTimeUtils.dailyDate().toString());
        out.put("topTags", topTags(userId));
        return Result.success(out);
    }

    @GetMapping("/similar/{songId}")
    public Result<Map<String, Object>> similar(@PathVariable Long songId,
                                               @RequestParam(defaultValue = "10") int limit) {
        int n = normLimit(limit);
        Long userId = UserContext.getUserId();
        Map<String, Object> out = applyDecision(recallService.similar(songId, poolSize(n)), "SIMILAR", userId, songId, n);
        out.put("anchor", songService.detail(songId));
        out.put("topTags", topTags(userId));
        return Result.success(out);
    }

    /**
     * 风格推荐（五类标签面板）：style / emotion / scene / languageGroup / theme。
     * 同维度多选 OR、跨维度 AND；不调用 LLM，规则排序结果稳定可解释。
     * 无任何筛选时从五类词表中取用户正向画像权重最高的一个作为默认选中；无画像则展示全部按热度/新鲜排。
     */
    @GetMapping("/style")
    public Result<Map<String, Object>> style(@RequestParam(required = false) String style,
                                             @RequestParam(required = false) String emotion,
                                             @RequestParam(required = false) String scene,
                                             @RequestParam(required = false) String languageGroup,
                                             @RequestParam(required = false) String theme,
                                             @RequestParam(defaultValue = "30") int limit) {
        int n = normLimit(limit);
        Long userId = UserContext.getUserId();
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("style", splitFilter(style));
        filters.put("emotion", splitFilter(emotion));
        filters.put("scene", splitFilter(scene));
        filters.put("language_group", splitFilter(languageGroup));
        filters.put("theme", splitFilter(theme));
        Map<String, List<String>> options = styleOptions();
        for (Map.Entry<String, List<String>> entry : filters.entrySet()) {
            for (String value : entry.getValue()) {
                if (!options.get(entry.getKey()).contains(value)) {
                    throw new BusinessException(400, "无效的风格筛选值: " + value);
                }
            }
        }
        boolean empty = filters.values().stream().allMatch(List::isEmpty);
        if (empty) {
            UserTag best = null;
            for (String dim : List.of("style", "emotion", "scene", "language_group", "theme")) {
                UserTag row = topUserTagFor(userId, dim);
                if (row != null && (best == null || row.getWeight() > best.getWeight())) best = row;
            }
            if (best != null && options.get(best.getDimension()).contains(best.getTag())) {
                filters.get(best.getDimension()).add(best.getTag());
            }
        }
        Map<String, Object> out = wrap(recallService.style(userId, filters, n));
        out.put("engine", "style-rules");
        out.put("decisionLayer", "none");
        out.put("fallback", false);
        out.put("fromCache", false);
        out.put("filters", filters);
        out.put("options", options);
        out.put("topTags", topTags(userId));
        return Result.success(out);
    }

    private Map<String, List<String>> styleOptions() {
        JsonNode dims = recommendTagService.vocab().path("dimensions");
        Map<String, List<String>> options = new LinkedHashMap<>();
        for (String key : List.of("style", "emotion", "scene", "language_group", "theme")) {
            List<String> values = new ArrayList<>();
            for (JsonNode v : dims.path(key).path("values")) values.add(v.asText());
            options.put(key, values);
        }
        return options;
    }

    private static List<String> splitFilter(String raw) {
        if (raw == null || raw.isBlank()) return new ArrayList<>();
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String part : raw.split("[,，]")) {
            String v = part.trim();
            if (!v.isEmpty()) values.add(v);
        }
        return new ArrayList<>(values);
    }

    private UserTag topUserTagFor(Long userId, String dimension) {
        if (userId == null) return null;
        List<UserTag> rows = userTagMapper.selectList(new LambdaQueryWrapper<UserTag>()
                .eq(UserTag::getUserId, userId).eq(UserTag::getDimension, dimension)
                .gt(UserTag::getWeight, 0.05));
        return rows.stream().filter(t -> t.getWeight() != null && t.getTag() != null)
                .max(Comparator.comparingDouble(UserTag::getWeight))
                .orElse(null);
    }

    @PostMapping("/temp-playlist")
    public Result<Map<String, Object>> tempPlaylist(@Valid @RequestBody RecommendTempPlaylistDTO dto) {
        int n = normLimit(dto.getLimit() == null ? 20 : dto.getLimit());
        Long userId = UserContext.getUserId();
        return Result.success(applyDecision(recallService.tempPlaylist(userId, dto.getAnchorSongId(), poolSize(n)),
                "TEMP_PLAYLIST", userId, dto.getAnchorSongId(), n));
    }

    private Map<String, Object> applyDecision(List<Map<String, Object>> recall, String scenario,
                                               Long userId, Long anchorSongId, int limit) {
        String date = RecommendTimeUtils.dailyDate().toString();
        String contextHash = null;
        CacheEntry cached = null;
        if (userId != null && decisionClient.isEnabled() && !recall.isEmpty()) {
            try {
                contextHash = cacheService.contextHash(scenario, userId, limit, anchorSongId, date, recall);
                cached = cacheService.get(scenario, userId, contextHash);
            } catch (Exception e) {
                log.warn("推荐缓存查询失败，继续实时决策：{}", e.toString());
            }
        }
        if (cached != null) {
            List<Map<String, Object>> cachedChosen = orderFromCache(cached, recall, limit);
            if (cachedChosen != null) {
                Map<String, Object> out = wrap(cachedChosen);
                out.put("engine", cached.engine());
                out.put("decisionLayer", "langgraph");
                out.put("fallback", false);
                out.put("model", cached.model());
                out.put("usage", cached.usage());
                out.put("decisionLatencyMs", cached.decisionLatencyMs());
                out.put("fromCache", true);
                long age = cached.createdAt() == null ? 0
                        : Math.max(0, Duration.between(cached.createdAt(), LocalDateTime.now(ZoneId.of("Asia/Shanghai"))).getSeconds());
                out.put("cacheAgeSeconds", age);
                return out;
            }
        }
        DecisionResult dr = decisionClient.isEnabled() && !recall.isEmpty()
                ? decisionClient.decide(scenario, userId, anchorSongId, limit, recall) : null;
        boolean llmOk = dr != null && !dr.fallback() && !dr.ids().isEmpty();
        List<Map<String, Object>> chosen = new ArrayList<>();
        if (llmOk) {
            Map<Long, Map<String, Object>> byId = new HashMap<>();
            for (Map<String, Object> r : recall) byId.put(((Number) r.get("songId")).longValue(), r);
            HashSet<Long> seen = new HashSet<>();
            for (Long id : dr.ids()) {
                Map<String, Object> r = byId.get(id);
                if (r != null && seen.add(id)) {
                    Map<String, Object> item = new LinkedHashMap<>(r);
                    String llmReason = dr.reasons().get(id);
                    if (llmReason != null && !llmReason.isBlank()) item.put("reason", llmReason);
                    chosen.add(item);
                }
                if (chosen.size() >= limit) break;
            }
            if (chosen.isEmpty()) llmOk = false;
        }
        if (!llmOk) chosen = new ArrayList<>(recall.subList(0, Math.min(limit, recall.size())));
        Map<String, Object> out = wrap(chosen);
        out.put("engine", llmOk ? dr.engine() : "spring-recall");
        out.put("decisionLayer", llmOk ? "langgraph" : "spring-fallback");
        out.put("fallback", !llmOk);
        out.put("fromCache", false);
        if (llmOk) {
            out.put("model", dr.model());
            out.put("usage", dr.usage());
            out.put("decisionLatencyMs", dr.latencyMs());
            if (contextHash != null && userId != null) {
                try {
                    List<Long> ids = new ArrayList<>();
                    List<Double> scores = new ArrayList<>();
                    Map<Long, String> reasons = new LinkedHashMap<>();
                    for (Map<String, Object> item : chosen) {
                        Long sid = ((Number) item.get("songId")).longValue();
                        ids.add(sid);
                        Object sc = item.get("score");
                        scores.add(sc instanceof Number ? ((Number) sc).doubleValue() : 0.0);
                        Object rs = item.get("reason");
                        if (rs != null) reasons.put(sid, rs.toString());
                    }
                    cacheService.put(scenario, userId, contextHash, anchorSongId, ids, scores,
                            dr.engine(), dr.model(), reasons, dr.usage(), dr.latencyMs());
                } catch (Exception e) {
                    log.warn("推荐缓存写入外层异常（不影响本次返回）：{}", e.toString());
                }
            }
        } else if (dr != null && dr.error() != null) {
            out.put("decisionError", dr.error());
        }
        return out;
    }

    /** 缓存结果只在它的全部 ID 仍存在于本次召回（即仍上架且未变化）时使用；否则放弃缓存重新决策。 */
    private List<Map<String, Object>> orderFromCache(CacheEntry cached, List<Map<String, Object>> recall, int limit) {
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        for (Map<String, Object> r : recall) byId.put(((Number) r.get("songId")).longValue(), r);
        List<Map<String, Object>> chosen = new ArrayList<>();
        HashSet<Long> seen = new HashSet<>();
        for (Long id : cached.songIds()) {
            Map<String, Object> r = byId.get(id);
            if (r == null || !seen.add(id)) return null;
            Map<String, Object> item = new LinkedHashMap<>(r);
            String reason = cached.reasons().get(id);
            if (reason != null && !reason.isBlank()) item.put("reason", reason);
            chosen.add(item);
            if (chosen.size() >= limit) break;
        }
        return chosen.isEmpty() ? null : chosen;
    }

    private static int normLimit(int limit) {
        return Math.max(1, Math.min(50, limit <= 0 ? 20 : limit));
    }

    private static int poolSize(int n) {
        return Math.min(50, Math.max(n * 2, n + 10));
    }

    /** 给听歌端显示“今天偏向：xx / xx / xx”；只取正向画像、跳过类型维度并去掉同名重复。 */
    private List<String> topTags(Long userId) {
        if (userId == null) return List.of();
        List<UserTag> rows = userTagMapper.selectList(new LambdaQueryWrapper<UserTag>()
                .eq(UserTag::getUserId, userId).gt(UserTag::getWeight, 0.05));
        rows.sort(Comparator.comparingDouble((UserTag t) -> -(t.getWeight() == null ? 0.0 : t.getWeight())));
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (UserTag t : rows) {
            if ("vocal_type".equals(t.getDimension()) || t.getTag() == null || t.getTag().isBlank()) continue;
            tags.add(t.getTag());
            if (tags.size() >= 3) break;
        }
        return new ArrayList<>(tags);
    }

    private Map<String, Object> wrap(List<Map<String, Object>> recall) {
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> r : recall) ids.add(((Number) r.get("songId")).longValue());
        List<Song> entities = ids.isEmpty() ? List.of() : songMapper.selectBatchIds(ids);
        Map<Long, Song> entityById = new HashMap<>();
        for (Song s : entities) entityById.put(s.getId(), s);
        List<Song> ordered = new ArrayList<>();
        for (Long id : ids) if (entityById.containsKey(id)) ordered.add(entityById.get(id));
        List<SongVO> vos = ordered.isEmpty() ? List.of() : songService.convertToVO(ordered);
        Map<Long, SongVO> voById = new HashMap<>();
        for (SongVO v : vos) voById.put(v.getId(), v);

        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> r : recall) {
            Long sid = ((Number) r.get("songId")).longValue();
            SongVO vo = voById.get(sid);
            if (vo == null) continue; // 召回后被下架/删除的竞态：不返回不可播歌曲
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("song", vo);
            item.put("score", r.get("score"));
            item.put("reason", r.get("reason"));
            items.add(item);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("engine", ENGINE);
        out.put("decisionLayer", DECISION_LAYER);
        out.put("count", items.size());
        out.put("items", items);
        return out;
    }
}
