package com.example.music.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.entity.Song;
import com.example.music.entity.SongTag;
import com.example.music.entity.UserTag;
import com.example.music.entity.AgentConversation;
import com.example.music.entity.AgentMessage;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.SongTagMapper;
import com.example.music.mapper.UserTagMapper;
import com.example.music.service.RecommendRecallService;
import com.example.music.service.SongService;
import com.example.music.vo.SongVO;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * 阶段 A 文本版 AI 伴听：Spring 负责构造真实候选与上下文，FastAPI 负责对话和候选内选歌。
 *
 * <p>边界：候选只来自本地上架歌曲；关键词命中、当前歌曲相似、场景预设、用户画像召回都只是
 * 给 FastAPI 的候选；FastAPI 不访问数据库，返回的 song_id 必须属于候选；任何失败都回退
 * 到 Spring 规则候选与模板回复，绝不影响已稳定的 /recommend/* 接口。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentCompanionService {

    private static final int MAX_CANDIDATES = 28;
    private static final int RECOMMEND_LIMIT = 6;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final SongMapper songMapper;
    private final SongTagMapper songTagMapper;
    private final UserTagMapper userTagMapper;
    private final RecommendRecallService recallService;
    private final SongService songService;
    private final AgentChatClient chatClient;
    private final AgentSessionService sessionService;
    private final AgentMemoryService agentMemoryService;
    private final AgentPersonaService agentPersonaService;

    public Map<String, Object> chat(Long userId, AgentChatDTO dto) {
        String message = dto.getMessage() == null ? "" : dto.getMessage().trim();
        String sceneMode = normalizeScene(dto.getSceneMode());
        String sceneLabel = sceneLabel(sceneMode);
        AgentConversation conversation = sessionService.ensureConversation(userId, dto);
        List<Map<String, Object>> dbRecent = sessionService.recentMessagesForLlm(conversation.getId(), userId, 6);

        // 只加载当前上架、未逻辑删除的歌曲；与推荐 Corpus 的候选边界一致。
        List<Song> songs = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .eq(Song::getDeleted, 0).eq(Song::getStatus, 1).orderByAsc(Song::getId));
        Map<Long, Song> songById = new HashMap<>();
        for (Song s : songs) songById.put(s.getId(), s);
        Map<Long, List<SongTag>> tagsBySong = songTagMapper.selectList(null).stream()
                .collect(Collectors.groupingBy(SongTag::getSongId));

        Map<Long, Map<String, Object>> candidates = new LinkedHashMap<>();

        // 1) 消息里直接出现歌手/歌名/专辑/标签时，优先走明确的本地关键词命中。
        List<KeywordHit> keywordHits = keywordHits(message, songs, tagsBySong);
        for (int i = 0; i < Math.min(21, keywordHits.size()); i++) {
            KeywordHit hit = keywordHits.get(i);
            List<String> hitNames = hit.matched().size() > 3 ? hit.matched().subList(0, 3) : hit.matched();
            Map<String, Object> c = candidateFromSong(hit.song(), tagsBySong.getOrDefault(hit.song().getId(), List.of()),
                    Math.min(1.0, 0.62 + 0.04 * hit.matched().size()),
                    "关键词命中：" + String.join(" / ", hitNames));
            candidates.putIfAbsent(hit.song().getId(), c);
        }

        // 2) 当前歌曲和“类似/像这首”等语义时，加入相似候选。
        Long currentId = dto.getCurrentSongId();
        Song currentSong = currentId == null ? null : songById.get(currentId);
        if (currentSong != null && wantsSimilar(message)) {
            addRecall(candidates, recallService.similar(currentId, 20), 16);
        }

        // 3) 场景预设：专注 / 活力 / 放松；默认场景不加硬过滤。
        Map<String, List<String>> filters = sceneFilters(sceneMode);
        List<Map<String, Object>> sceneRecall = filters.isEmpty()
                ? recallService.guess(userId, 20)
                : recallService.style(userId, filters, 20);
        if (sceneRecall.size() < 6) sceneRecall = recallService.guess(userId, 20);
        addRecall(candidates, sceneRecall, 20);

        // 4) 画像/热度兜底填充；至少给 FastAPI 一批稳定的候选。
        if (candidates.size() < 18) addRecall(candidates, recallService.guess(userId, 20), 20);
        List<Map<String, Object>> candidateList = new ArrayList<>(candidates.values());
        if (candidateList.size() > MAX_CANDIDATES) candidateList = new ArrayList<>(candidateList.subList(0, MAX_CANDIDATES));

        Map<String, Object> currentMap = currentSong == null ? null
                : candidateFromSong(currentSong, tagsBySong.getOrDefault(currentId, List.of()), 1.0, "当前播放");
        // 优先用服务端持久化的历史；旧客户端/新会话仍兼容请求里的 history。
        List<Map<String, Object>> recentMessages = dbRecent.isEmpty()
                ? sessionService.historyFromDto(dto.getHistory()) : dbRecent;
        sessionService.saveUserMessage(conversation.getId(), userId, message);
        List<Map<String, Object>> profile = profile(userId);
        List<String> longTermMemory = agentMemoryService.promptMemories(userId, 8);
        Map<String, Object> persona = agentPersonaService.activePersonaForPrompt(userId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("user_id", userId);
        body.put("message", message);
        body.put("scene_mode", sceneMode);
        body.put("scene_label", sceneLabel);
        body.put("current_song", currentMap);
        body.put("profile", profile);
        body.put("long_term_memory", longTermMemory);
        body.put("persona", persona);
        body.put("recent_messages", recentMessages);
        body.put("candidates", candidateList);
        body.put("limit", RECOMMEND_LIMIT);
        body.put("date", LocalDate.now(ZONE).toString());

        JsonNode root = null;
        String callError = null;
        if (chatClient.isEnabled()) {
            try {
                root = chatClient.chat(body);
            } catch (Exception e) {
                callError = shortText(e.toString(), 300);
                log.warn("AI伴听调用失败，将回退 Spring 规则候选：{}", callError);
            }
        } else {
            callError = "AI service disabled";
        }

        Set<Long> allowedIds = new HashSet<>();
        for (Map<String, Object> c : candidateList) allowedIds.add(lng(c.get("song_id")));
        boolean fallback = true;
        String engine = "spring-fallback";
        String model = "spring-rules";
        int latencyMs = 0;
        String reply = "";
        List<Map<String, Object>> picks = new ArrayList<>();
        List<String> quickReplies = new ArrayList<>();
        Map<String, Object> usage = new LinkedHashMap<>();
        String error = callError;

        if (root != null) {
            fallback = root.path("fallback").asBoolean(true);
            engine = root.path("engine").asText("langgraph");
            model = root.path("model").asText("unknown");
            latencyMs = root.path("latency_ms").asInt(0);
            if (root.path("usage").isObject()) {
                root.path("usage").fields().forEachRemaining(e -> usage.put(e.getKey(), e.getValue().isNumber() ? e.getValue().asLong() : e.getValue().asText()));
            }
            String r = root.path("reply").asText("").trim();
            if (!r.isEmpty()) reply = r;
            Set<Long> seenPicks = new HashSet<>();
            for (JsonNode p : root.path("picks")) {
                if (!p.path("song_id").isNumber() && !p.path("song_id").isTextual()) continue;
                Long sid;
                try {
                    sid = Long.parseLong(p.path("song_id").asText());
                } catch (Exception ex) {
                    continue;
                }
                if (!allowedIds.contains(sid) || !seenPicks.add(sid)) continue;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("song_id", sid);
                item.put("reason", shortText(p.path("reason").asText(""), 80));
                picks.add(item);
                if (picks.size() >= RECOMMEND_LIMIT) break;
            }
            if (root.path("quick_replies").isArray()) {
                for (JsonNode q : root.path("quick_replies")) {
                    String qs = q.asText("").trim();
                    if (!qs.isEmpty() && !quickReplies.contains(qs)) quickReplies.add(shortText(qs, 32));
                    if (quickReplies.size() >= 3) break;
                }
            }
            if (root.path("error").isTextual() && !root.path("error").asText().isBlank()) error = root.path("error").asText();
        }

        // LLM 失败、超时、非法输出、无回复或空候选：全部回退到 Spring 规则，不把失败暴露成 500。
        if (root == null || reply.isBlank() || fallback) {
            fallback = true;
            engine = "spring-fallback";
            model = "spring-rules";
            if (reply.isBlank()) reply = fallbackReply(sceneLabel, currentMap, candidateList);
            if (picks.isEmpty()) picks = fallbackPicks(candidateList);
        }
        if (quickReplies.size() < 2) quickReplies = defaultQuickReplies(sceneMode, currentMap != null);

        // 只返回真实存在且上架的 SongVO；LLM 返回了已下架/不存在的 ID 也不可能被展示/播放。
        List<Map<String, Object>> items = new ArrayList<>();
        if (!picks.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            Map<Long, String> reasonById = new HashMap<>();
            for (Map<String, Object> p : picks) {
                Long sid = lng(p.get("song_id"));
                if (sid != null && allowedIds.contains(sid) && songById.containsKey(sid) && !reasonById.containsKey(sid)) {
                    ids.add(sid);
                    reasonById.put(sid, String.valueOf(p.getOrDefault("reason", "")));
                }
            }
            if (!ids.isEmpty()) {
                List<Song> ordered = new ArrayList<>();
                for (Long id : ids) ordered.add(songById.get(id));
                List<SongVO> vos = songService.convertToVO(ordered);
                Map<Long, SongVO> voById = new HashMap<>();
                for (SongVO vo : vos) voById.put(vo.getId(), vo);
                for (Long id : ids) {
                    SongVO vo = voById.get(id);
                    if (vo == null) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("song", vo);
                    item.put("reason", reasonById.getOrDefault(id, ""));
                    items.add(item);
                }
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reply", reply);
        out.put("quickReplies", quickReplies);
        out.put("items", items);
        out.put("sceneMode", sceneMode);
        out.put("sceneLabel", sceneLabel);
        out.put("engine", engine);
        out.put("model", model);
        out.put("fallback", fallback);
        out.put("latencyMs", latencyMs);
        out.put("usage", usage);
        if (error != null && !error.isBlank()) out.put("error", shortText(error, 500));
        AgentMessage saved = sessionService.saveAssistantMessage(conversation, userId, out);
        out.put("conversationId", conversation.getId());
        out.put("messageId", saved.getId());
        out.put("conversationTitle", conversation.getTitle());
        if (looksLikeMemoryCue(message)) {
            triggerMemoryExtraction(userId, saved.getId(), message, String.valueOf(out.getOrDefault("reply", "")));
        }
        return out;
    }

    private boolean looksLikeMemoryCue(String message) {
        for (String cue : List.of("喜欢", "不喜欢", "讨厌", "爱听", "常听", "经常", "平时", "晚上", "睡前",
                "学习时", "记住", "习惯", "总是")) {
            if (message.contains(cue)) return true;
        }
        return false;
    }

    /** 异步抽取长期音乐记忆；不阻塞主回复，任何异常都不影响会话。 */
    private void triggerMemoryExtraction(Long userId, Long sourceMessageId, String userMessage, String assistantReply) {
        CompletableFuture.runAsync(() -> {
            try {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("user_message", userMessage);
                body.put("assistant_reply", assistantReply);
                body.put("existing", agentMemoryService.promptMemories(userId, 20));
                body.put("date", LocalDate.now(ZONE).toString());
                JsonNode root = chatClient.extractMemories(body);
                int added = 0;
                for (JsonNode m : root.path("memories")) {
                    if (added >= 2) break;
                    if (agentMemoryService.addExtracted(userId, sourceMessageId,
                            m.path("kind").asText("preference"), m.path("content").asText(""),
                            m.path("importance").asDouble(0.6), 80)) {
                        added++;
                    }
                }
                if (added > 0) log.info("AI伴听长期记忆自动抽取 added={} sourceMessageId={}", added, sourceMessageId);
            } catch (Exception e) {
                log.debug("AI伴听长期记忆抽取失败（不影响回复）：{}", e.toString());
            }
        });
    }

    private List<Map<String, Object>> fallbackPicks(List<Map<String, Object>> candidateList) {
        List<Map<String, Object>> picks = new ArrayList<>();
        int n = Math.min(4, candidateList.size());
        for (int i = 0; i < n; i++) {
            Map<String, Object> c = candidateList.get(i);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("song_id", c.get("song_id"));
            p.put("reason", "按当前场景与画像挑选");
            picks.add(p);
        }
        return picks;
    }

    private String fallbackReply(String sceneLabel, Map<String, Object> currentMap, List<Map<String, Object>> candidates) {
        if (candidates.isEmpty()) {
            if (currentMap != null) {
                List<String> bits = new ArrayList<>();
                for (String key : List.of("style", "emotion", "scene")) {
                    Object v = currentMap.get(key);
                    if (v instanceof List<?> list) for (Object x : list) if (bits.size() < 4 && x != null) bits.add(String.valueOf(x));
                }
                String suffix = bits.isEmpty() ? "" : "从标签看，它偏向" + String.join("、", bits) + "。";
                return "当前在听《" + currentMap.getOrDefault("title", "这首歌") + "》。" + suffix + "想找类似的可以告诉我，我会从曲库里挑。";
            }
            return "我暂时没有在曲库里找到合适的歌。可以换个关键词，或者告诉我你想听的语言、风格或场景。";
        }
        List<String> titles = new ArrayList<>();
        for (int i = 0; i < Math.min(4, candidates.size()); i++) titles.add("《" + candidates.get(i).get("title") + "》");
        return "我按“" + sceneLabel + "”场景和你的听歌画像，从曲库里挑了几首：" + String.join("、", titles) + "。可以点歌曲直接播放，也可以继续告诉我你想换什么感觉。";
    }

    private List<String> defaultQuickReplies(String sceneMode, boolean hasCurrent) {
        List<String> base;
        switch (sceneMode) {
            case "focus" -> base = new ArrayList<>(List.of("换一批", "再安静一点", "推荐适合学习的"));
            case "energy" -> base = new ArrayList<>(List.of("换一批", "再来点热烈的", "推荐运动时听的"));
            case "relax" -> base = new ArrayList<>(List.of("换一批", "再轻柔一点", "推荐睡前听的"));
            default -> base = new ArrayList<>(List.of("换一批", "来点安静的", "推荐像当前这首的"));
        }
        if (hasCurrent) base.set(2, "聊聊当前这首歌");
        return base;
    }

    private Map<String, List<String>> sceneFilters(String sceneMode) {
        Map<String, List<String>> f = new LinkedHashMap<>();
        switch (sceneMode) {
            case "focus" -> f.put("scene", List.of("学习", "下午茶", "休息放松", "夜晚"));
            case "energy" -> f.put("emotion", List.of("激昂", "热血", "兴奋", "快乐"));
            case "relax" -> f.put("emotion", List.of("安静", "治愈", "放松", "温暖"));
            default -> { }
        }
        return f;
    }

    private String normalizeScene(String raw) {
        if (raw == null) return "general";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        return (s.equals("focus") || s.equals("energy") || s.equals("relax")) ? s : "general";
    }

    private String sceneLabel(String mode) {
        return switch (mode) {
            case "focus" -> "专注";
            case "energy" -> "活力";
            case "relax" -> "放松";
            default -> "默认";
        };
    }

    private boolean wantsSimilar(String message) {
        for (String k : List.of("像", "类似", "相似", "这首", "当前", "正在听", "刚刚", "同风格", "它")) {
            if (message.contains(k)) return true;
        }
        return false;
    }

    private List<Map<String, Object>> recentMessages(List<AgentChatDTO.Message> history) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (history == null) return out;
        int from = Math.max(0, history.size() - 6);
        for (int i = from; i < history.size(); i++) {
            AgentChatDTO.Message m = history.get(i);
            if (m == null || m.getRole() == null || m.getContent() == null || m.getContent().isBlank()) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("role", m.getRole());
            x.put("content", shortText(m.getContent().trim(), 500));
            out.add(x);
        }
        return out;
    }

    private List<Map<String, Object>> profile(Long userId) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (userId == null) return out;
        List<UserTag> rows = userTagMapper.selectList(new LambdaQueryWrapper<UserTag>().eq(UserTag::getUserId, userId));
        rows.sort(Comparator.comparingDouble((UserTag t) -> -Math.abs(t.getWeight() == null ? 0.0 : t.getWeight())));
        for (UserTag t : rows) {
            if (out.size() >= 16) break;
            if (t.getTag() == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("dimension", t.getDimension());
            m.put("tag", t.getTag());
            m.put("weight", t.getWeight());
            out.add(m);
        }
        return out;
    }

    private void addRecall(Map<Long, Map<String, Object>> candidates, List<Map<String, Object>> recall, int maxAdd) {
        if (recall == null) return;
        int added = 0;
        for (Map<String, Object> r : recall) {
            if (added >= maxAdd) break;
            Long id = lng(r.get("songId"));
            if (id == null || candidates.containsKey(id)) continue;
            candidates.put(id, fromRecall(r));
            added++;
        }
    }

    /** Spring 召回 map -> FastAPI Candidate 的 snake_case 契约（只发送候选信号，不含密钥）。 */
    private Map<String, Object> fromRecall(Map<String, Object> r) {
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
        m.put("style", r.get("style") == null ? List.of() : r.get("style"));
        m.put("instrument", r.get("instrument") == null ? List.of() : r.get("instrument"));
        m.put("emotion", r.get("emotion") == null ? List.of() : r.get("emotion"));
        m.put("scene", r.get("scene") == null ? List.of() : r.get("scene"));
        m.put("theme", r.get("theme") == null ? List.of() : r.get("theme"));
        return m;
    }

    private Map<String, Object> candidateFromSong(Song s, List<SongTag> tags, double score, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("song_id", s.getId());
        m.put("title", s.getTitle());
        m.put("artist", s.getArtist());
        m.put("album", s.getAlbum());
        m.put("score", Math.round(score * 10000.0) / 10000.0);
        m.put("reason", reason);
        String vocal = oneTag(tags, "vocal_type");
        if (vocal != null) m.put("vocal_type", vocal);
        String lang = oneTag(tags, "language");
        if (lang != null) m.put("language", lang);
        String lg = oneTag(tags, "language_group");
        if (lg != null) m.put("language_group", lg);
        for (String dim : List.of("style", "instrument", "emotion", "scene", "theme")) {
            List<String> vals = tagsOf(tags, dim);
            if (!vals.isEmpty()) m.put(dim, vals);
        }
        return m;
    }

    private List<KeywordHit> keywordHits(String message, List<Song> songs, Map<Long, List<SongTag>> tagsBySong) {
        String msg = message.toLowerCase(Locale.ROOT);
        List<KeywordHit> out = new ArrayList<>();
        for (Song s : songs) {
            LinkedHashSet<String> matched = new LinkedHashSet<>();
            for (String part : splitNames(s.getArtist())) {
                if (part.length() >= 2 && msg.contains(part.toLowerCase(Locale.ROOT))) matched.add(part);
            }
            for (String part : textVariants(s.getTitle())) {
                if (part.length() >= 2 && msg.contains(part.toLowerCase(Locale.ROOT))) matched.add(part);
            }
            for (String part : textVariants(s.getAlbum())) {
                if (part.length() >= 2 && msg.contains(part.toLowerCase(Locale.ROOT))) matched.add(part);
            }
            for (SongTag t : tagsBySong.getOrDefault(s.getId(), List.of())) {
                if ("vocal_type".equals(t.getDimension()) || t.getTag() == null) continue;
                String tag = t.getTag();
                if (tag.length() >= 2 && msg.contains(tag.toLowerCase(Locale.ROOT))) matched.add(tag);
            }
            if (!matched.isEmpty()) {
                long hot = (s.getLikeCount() == null ? 0 : s.getLikeCount()) + (s.getPlayCount() == null ? 0 : s.getPlayCount());
                out.add(new KeywordHit(s, new ArrayList<>(matched), hot));
            }
        }
        out.sort(Comparator.comparingInt((KeywordHit h) -> h.matched().size()).reversed()
                .thenComparing(Comparator.comparingLong(KeywordHit::hot).reversed())
                .thenComparing(h -> h.song().getId()));
        return out;
    }

    private List<String> splitNames(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<String> out = new ArrayList<>();
        for (String part : raw.split("[、,，/&]")) {
            String p = part.trim();
            if (!p.isEmpty()) out.add(p);
        }
        return out;
    }

    private List<String> textVariants(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<String> out = new ArrayList<>();
        String full = raw.trim();
        out.add(full);
        String stripped = full.replaceAll("[（(\\[【].*?[）)\\]】]", " ").replaceAll("\\s+", " ").trim();
        if (!stripped.isEmpty() && !stripped.equals(full)) out.add(stripped);
        return out;
    }

    private String oneTag(List<SongTag> tags, String dim) {
        for (SongTag t : tags) if (dim.equals(t.getDimension()) && t.getTag() != null) return t.getTag();
        return null;
    }

    private List<String> tagsOf(List<SongTag> tags, String dim) {
        return tags.stream().filter(t -> dim.equals(t.getDimension()) && t.getTag() != null)
                .map(SongTag::getTag).distinct().sorted().toList();
    }

    private static Long lng(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value instanceof String s) {
            try { return Long.parseLong(s); } catch (Exception ignored) { return null; }
        }
        return null;
    }

    private static String shortText(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private record KeywordHit(Song song, List<String> matched, long hot) { }
}
