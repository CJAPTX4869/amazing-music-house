package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.entity.Song;
import com.example.music.entity.SongEmbedding;
import com.example.music.entity.SongArtist;
import com.example.music.entity.SongTag;
import com.example.music.entity.UserTag;
import com.example.music.entity.BehaviorLog;
import com.example.music.entity.Artist;
import com.example.music.mapper.BehaviorLogMapper;
import com.example.music.mapper.ArtistMapper;
import com.example.music.mapper.SongEmbeddingMapper;
import com.example.music.mapper.SongArtistMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.SongTagMapper;
import com.example.music.mapper.UserTagMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 阶段3 召回初排（Spring 内部）。FastAPI/LangGraph 的 /decide 以后会消费这里产出的候选。
 *
 * 说明：
 * - 只读 song / song_tag / song_embedding / user_tag / 收藏关系；不写库。
 * - 相似召回先按 vocal_type 硬过滤，避免“纯音乐 vs 人声歌曲”只靠向量串台。
 * - 分数是可解释的启发式初排，不是最终推荐；最终多样性/冷启动由决策层再处理。
 * - 样本很小（218 首），每次调用直接读全量并解析向量；后续数据大再换缓存/ANN。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendRecallService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final SongMapper songMapper;
    private final SongTagMapper songTagMapper;
    private final SongEmbeddingMapper songEmbeddingMapper;
    private final SongArtistMapper songArtistMapper;
    private final ArtistMapper artistMapper;
    private final BehaviorLogMapper behaviorLogMapper;
    private final UserTagMapper userTagMapper;
    private final ObjectMapper objectMapper;

    /** 相似歌曲：同 vocal_type 内，BGE 向量 + 标签 Jaccard。 */
    public List<Map<String, Object>> similar(Long songId, int limit) {
        int lim = clampLimit(limit);
        Corpus c = loadCorpus();
        Song anchor = c.byId.get(songId);
        if (anchor == null) throw new BusinessException(404, "歌曲不存在或未上架");
        String anchorVocal = c.vocalType.get(songId);
        double[] av = c.vectors.get(songId);
        Set<String> at = c.tagKeys.getOrDefault(songId, Set.of());
        List<Scored> out = new ArrayList<>();
        for (Song s : c.songs) {
            if (s.getId().equals(songId)) continue;
            String cv = c.vocalType.get(s.getId());
            if (anchorVocal != null && !anchorVocal.equals(cv)) continue;
            double[] v = c.vectors.get(s.getId());
            double vec = cosine(av, v);
            double tag = jaccard(at, c.tagKeys.getOrDefault(s.getId(), Set.of()));
            double score = 0.62 * vec + 0.38 * tag;
            Scored x = new Scored(s, score, vec, tag, 0, c.hot(s), c.fresh(s));
            x.reason = "同演唱类型；BGE=" + r4(vec) + "，标签Jaccard=" + r4(tag)
                    + "；" + c.styleText(s.getId());
            out.add(x);
        }
        out.sort(Comparator.comparingDouble((Scored x) -> x.score).reversed());
        return topMaps(out, lim, c);
    }

    /** 猜你喜欢：user_tag + 收藏的平均向量（兴趣向量）+ 热度 + 新鲜；排除已收藏。 */
    public List<Map<String, Object>> guess(Long userId, int limit) {
        int lim = clampLimit(limit);
        Corpus c = loadCorpus();
        UserProfile p = profile(userId, c);
        if (p.userTags.isEmpty()) {
            List<Scored> cold = c.songs.stream().map(s -> new Scored(s,
                    0.78 * c.hot(s) + 0.22 * c.fresh(s), 0, 0, 0, c.hot(s), c.fresh(s))).toList();
            List<Scored> picked = cold.stream().sorted(Comparator.comparingDouble((Scored x) -> x.score).reversed()).toList();
            for (Scored x : picked) x.reason = "冷启动：暂无用户画像，按热度/新鲜度兜底";
            return topMaps(picked, lim, c);
        }
        List<Scored> candidates = scoreUserSongs(c, p, true);
        List<Scored> diversified = diversify(candidates, lim, 2, c);
        return topMaps(diversified, lim, c);
    }

    /** 每日推荐：用户兴趣为底 + 日期稳定扰动 + 同歌手限流（最大 1 首/歌手优先）。 */
    public List<Map<String, Object>> daily(Long userId, int limit) {
        int lim = clampLimit(limit);
        Corpus c = loadCorpus();
        UserProfile p = profile(userId, c);
        long day = RecommendTimeUtils.dailyDate().toEpochDay();
        List<Scored> candidates = new ArrayList<>();
        if (p.userTags.isEmpty()) {
            for (Song s : c.songs) {
                double jitter = stableJitter(userId, day, s.getId(), 0.04);
                Scored x = new Scored(s, 0.78 * c.hot(s) + 0.22 * c.fresh(s) + jitter, 0, 0, 0, c.hot(s), c.fresh(s));
                x.reason = "每日冷启动：热门/新鲜 + 日期扰动";
                candidates.add(x);
            }
        } else {
            for (Song s : c.songs) {
                double jitter = stableJitter(userId, day, s.getId(), 0.035);
                Scored x = scoreOne(c, p, s, false);
                x.score = Math.max(0, x.score + jitter);
                x.reason = "每日推荐：画像/向量/热度 + 日期扰动；" + x.reason;
                candidates.add(x);
            }
        }
        candidates.sort(Comparator.comparingDouble((Scored x) -> x.score).reversed());
        // 先优先每个歌手最多 1 首，不够再补剩余高分
        List<Scored> diversified = diversify(candidates, lim, 1, c);
        return topMaps(diversified, lim, c);
    }

    /** 临时歌单：锚点歌曲相似度 + 用户画像 + 热度；anchor 可空（退回猜你喜欢）。 */
    public List<Map<String, Object>> tempPlaylist(Long userId, Long anchorSongId, int limit) {
        int lim = clampLimit(limit);
        if (anchorSongId == null) return guess(userId, lim);
        Corpus c = loadCorpus();
        Song anchor = c.byId.get(anchorSongId);
        if (anchor == null) throw new BusinessException(404, "anchorSongId 不存在或未上架");
        UserProfile p = profile(userId, c);
        String anchorVocal = c.vocalType.get(anchorSongId);
        double[] av = c.vectors.get(anchorSongId);
        Set<String> at = c.tagKeys.getOrDefault(anchorSongId, Set.of());
        List<Scored> out = new ArrayList<>();
        for (Song s : c.songs) {
            if (s.getId().equals(anchorSongId)) continue;
            if (p.excludeFavorites && p.favoriteIds.contains(s.getId())) continue;
            String cv = c.vocalType.get(s.getId());
            // 临时歌单从当前正在听的歌出发；纯音乐/歌曲不混播（若用户想混播由最终决策层放开）
            if (anchorVocal != null && !anchorVocal.equals(cv)) continue;
            double vec = cosine(av, c.vectors.get(s.getId()));
            double tag = jaccard(at, c.tagKeys.getOrDefault(s.getId(), Set.of()));
            Scored u = scoreOne(c, p, s, false);
            double score = 0.45 * (0.62 * vec + 0.38 * tag)
                    + 0.30 * u.score + 0.15 * c.hot(s) + 0.10 * c.fresh(s);
            Scored x = new Scored(s, score, vec, tag, u.userTagScore, c.hot(s), c.fresh(s));
            x.artistScore = u.artistScore;
            x.reason = "临时歌单：锚点向量/标签 + 用户画像 + 热度；" + c.styleText(s.getId());
            out.add(x);
        }
        out.sort(Comparator.comparingDouble((Scored x) -> x.score).reversed());
        return topMaps(diversify(out, lim, 2, c), lim, c);
    }

    /**
     * 风格推荐：按 song_tag 五类标签筛选后的个性化排序（不调用 LLM）。
     * filters 的 key 是 song_tag.dimension；同一维度多选是 OR，不同维度之间是 AND。
     * 排序：用户画像/向量基础分 0.72 + 选中标签覆盖度 0.18 + 热度 0.10；保留歌手多样性。
     */
    public List<Map<String, Object>> style(Long userId, Map<String, List<String>> filters, int limit) {
        int lim = clampLimit(limit);
        Corpus c = loadCorpus();
        UserProfile p = profile(userId, c);
        int selectedTotal = 0;
        for (List<String> v : filters.values()) selectedTotal += v == null ? 0 : v.size();
        List<Scored> out = new ArrayList<>();
        for (Song s : c.songs) {
            List<SongTag> ts = c.tagsBySong.getOrDefault(s.getId(), List.of());
            Set<String> matched = new LinkedHashSet<>();
            boolean matchedAllDimensions = true;
            for (Map.Entry<String, List<String>> entry : filters.entrySet()) {
                List<String> wanted = entry.getValue();
                if (wanted == null || wanted.isEmpty()) continue;
                boolean any = false;
                for (SongTag t : ts) {
                    if (entry.getKey().equals(t.getDimension()) && wanted.contains(t.getTag())) {
                        any = true;
                        matched.add(t.getTag());
                    }
                }
                if (!any) {
                    matchedAllDimensions = false;
                    break;
                }
            }
            if (!matchedAllDimensions) continue;
            Scored base = scoreOne(c, p, s, false);
            double coverage = selectedTotal == 0 ? 0 : Math.min(1, matched.size() / (double) selectedTotal);
            double score = 0.72 * base.score + 0.18 * coverage + 0.10 * c.hot(s);
            Scored x = new Scored(s, score, base.vectorScore, coverage, base.userTagScore, c.hot(s), c.fresh(s));
            x.artistScore = base.artistScore;
            String selected = matched.isEmpty() ? "" : "匹配：" + String.join(" / ", matched) + "；";
            x.reason = selected + (p.userTags.isEmpty()
                    ? "按热度和新鲜度排序"
                    : "结合你的听歌画像排序");
            out.add(x);
        }
        out.sort(Comparator.comparingDouble((Scored x) -> x.score).reversed());
        return topMaps(diversify(out, lim, 2, c), lim, c);
    }

    // ==================== scoring helpers ====================

    private List<Scored> scoreUserSongs(Corpus c, UserProfile p, boolean excludeFav) {
        List<Scored> out = new ArrayList<>();
        for (Song s : c.songs) {
            if (excludeFav && p.favoriteIds.contains(s.getId())) continue;
            out.add(scoreOne(c, p, s, false));
        }
        out.sort(Comparator.comparingDouble((Scored x) -> x.score).reversed());
        return out;
    }

    private Scored scoreOne(Corpus c, UserProfile p, Song s, boolean filterFav) {
        if (filterFav && p.favoriteIds.contains(s.getId())) return null;
        List<SongTag> ts = c.tagsBySong.getOrDefault(s.getId(), List.of());
        double sum = 0, matched = 0;
        List<String> topReasons = new ArrayList<>();
        for (SongTag t : ts) {
            Double ut = p.userTags.get(t.getDimension() + "\u0000" + t.getTag());
            if (ut == null) continue;
            double tw = t.getWeight() == null ? 1.0 : t.getWeight().doubleValue();
            sum += ut * tw;
            if (ut > 0.25) {
                matched++;
                if (topReasons.size() < 3) topReasons.add(t.getTag());
            }
        }
        double tagAff = ts.isEmpty() ? 0 : Math.max(0, sum) / ts.size();
        tagAff = Math.max(0, Math.min(1, tagAff));
        double vec = p.avgVector == null ? 0 : Math.max(0, cosine(p.avgVector, c.vectors.get(s.getId())));
        double hot = c.hot(s), fresh = c.fresh(s);
        Long artistId = c.primaryArtistId.get(s.getId());
        double artist = artistId == null ? 0 : Math.max(0, p.artistAffinity.getOrDefault(artistId, 0.0));
        double score = 0.50 * tagAff + 0.22 * vec + 0.13 * hot + 0.05 * fresh + 0.10 * artist;
        Scored x = new Scored(s, score, vec, 0, tagAff, hot, fresh);
        x.artistScore = artist;
        x.reason = "画像命中=" + String.join("/", topReasons) + "（归一化标签分" + r4(tagAff)
                + (artist > 0.25 ? "；常听歌手=" + c.artistName(artistId) : "") + "）";
        return x;
    }

    private UserProfile profile(Long userId, Corpus c) {
        UserProfile p = new UserProfile();
        p.userId = userId;
        if (userId == null) return p;
        for (UserTag ut : userTagMapper.selectList(new LambdaQueryWrapper<UserTag>().eq(UserTag::getUserId, userId))) {
            p.userTags.put(ut.getDimension() + "\u0000" + ut.getTag(), ut.getWeight() == null ? 0.0 : ut.getWeight());
        }
        for (Map<String, Object> pair : userTagMapper.selectFavoritePairs()) {
            Long uid = longVal(pair, "userId", "user_id");
            Long sid = longVal(pair, "songId", "song_id");
            if (uid != null && uid.equals(userId) && sid != null) p.favoriteIds.add(sid);
        }
        // 兴趣向量 = 收藏歌曲向量的平均（仅当收藏歌有向量时）；用于“猜你喜欢”的近邻分
        double[] sum = null; int n = 0;
        for (Long sid : p.favoriteIds) {
            double[] v = c.vectors.get(sid);
            if (v == null) continue;
            if (sum == null) sum = new double[v.length];
            for (int i = 0; i < v.length; i++) sum[i] += v[i];
            n++;
        }
        if (n > 0) {
            for (int i = 0; i < sum.length; i++) sum[i] /= n;
            p.avgVector = sum;
        }
        fillArtistAffinity(p, c);
        return p;
    }

    /** 复用 RecommendUserProfileService 的歌曲好感权重，再映射到歌曲的多个歌手。 */
    private void fillArtistAffinity(UserProfile p, Corpus c) {
        if (p.userId == null) return;
        Map<Long, Double> songAffinity = new HashMap<>();
        for (Long sid : p.favoriteIds) songAffinity.merge(sid, 1.0, Double::sum);
        List<BehaviorLog> logs = behaviorLogMapper.selectList(new LambdaQueryWrapper<BehaviorLog>()
                .eq(BehaviorLog::getUserId, p.userId).orderByAsc(BehaviorLog::getId));
        Map<String, Double> maxProgress = new HashMap<>();
        for (BehaviorLog b : logs) {
            if (b.getSongId() == null) continue;
            if ("progress".equals(b.getAction())) {
                String sess = b.getSessionId() == null ? "event-" + b.getId() : b.getSessionId();
                String key = b.getSongId() + "|" + sess;
                maxProgress.merge(key, b.getPlayedRatio() == null ? 0.0 : b.getPlayedRatio(), Math::max);
            }
        }
        for (Map.Entry<String, Double> e : maxProgress.entrySet()) {
            long sid = Long.parseLong(e.getKey().split("\\|", 2)[0]);
            double r = e.getValue();
            double w = r >= 0.7 ? 0.4 : r >= 0.15 ? 0.15 : -0.15;
            songAffinity.merge(sid, w, Double::sum);
        }
        for (BehaviorLog b : logs) {
            if (b.getSongId() == null) continue;
            String action = b.getAction() == null ? "" : b.getAction();
            double w = switch (action) {
                case "play" -> 0.05;
                case "complete" -> 0.6;
                case "download" -> 0.5;
                case "unfavorite" -> -0.3;
                case "skip" -> -0.15;
                default -> 0.0;
            };
            if (w != 0.0) songAffinity.merge(b.getSongId(), w, Double::sum);
        }
        Map<Long, Double> sums = new HashMap<>();
        for (Map.Entry<Long, Double> e : songAffinity.entrySet()) {
            if (Math.abs(e.getValue()) < 1e-9) continue;
            for (Long artistId : c.artistIdsBySong.getOrDefault(e.getKey(), List.of())) {
                sums.merge(artistId, e.getValue(), Double::sum);
            }
        }
        double maxAbs = 0;
        for (double v : sums.values()) maxAbs = Math.max(maxAbs, Math.abs(v));
        if (maxAbs > 0) {
            for (Map.Entry<Long, Double> e : sums.entrySet()) {
                p.artistAffinity.put(e.getKey(), Math.max(-1, Math.min(1, e.getValue() / maxAbs)));
            }
        }
    }

    private List<Scored> diversify(List<Scored> sorted, int limit, int maxPerArtist, Corpus c) {
        List<Scored> picked = new ArrayList<>();
        Map<String, Integer> artistCount = new HashMap<>();
        Map<String, Integer> albumCount = new HashMap<>();
        List<Scored> leftovers = new ArrayList<>();
        for (Scored s : sorted) {
            Long artistId = c.primaryArtistId.get(s.song.getId());
            String artistKey = artistId != null ? "id:" + artistId
                    : "name:" + (s.song.getArtist() == null ? "" : s.song.getArtist());
            Long albumId = s.song.getAlbumId();
            String albumKey = albumId != null ? "id:" + albumId : "noalbum:" + s.song.getId();
            int n = artistCount.getOrDefault(artistKey, 0);
            int a = albumCount.getOrDefault(albumKey, 0);
            // 同专辑最多 1 首（优先多样性；不足时下面 leftovers 仍会补足列表）
            if (n < maxPerArtist && a < 1 && picked.size() < limit) {
                picked.add(s); artistCount.put(artistKey, n + 1); albumCount.put(albumKey, a + 1);
            } else {
                leftovers.add(s);
            }
        }
        for (Scored s : leftovers) {
            if (picked.size() >= limit) break;
            picked.add(s);
        }
        return picked;
    }

    private List<Map<String, Object>> topMaps(List<Scored> list, int limit, Corpus c) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Scored x : list) {
            if (out.size() >= limit) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("songId", x.song.getId());
            m.put("title", x.song.getTitle());
            m.put("artist", x.song.getArtist());
            m.put("album", x.song.getAlbum());
            m.put("score", r4(x.score));
            m.put("vectorScore", r4(x.vectorScore));
            m.put("tagSimilarity", r4(x.tagSimilarity));
            m.put("userTagScore", r4(x.userTagScore));
            m.put("hotScore", r4(x.hotScore));
            m.put("freshScore", r4(x.freshScore));
            m.put("artistScore", r4(x.artistScore));
            m.put("reason", x.reason);
            // 给 LLM 决策层的标签/元数据；正式接口只挑需要的字段，不会把全部 debug 分项暴露给前端。
            m.put("vocalType", c.oneTag(x.song.getId(), "vocal_type"));
            m.put("languageGroup", c.oneTag(x.song.getId(), "language_group"));
            m.put("language", c.oneTag(x.song.getId(), "language"));
            m.put("style", c.tagsOf(x.song.getId(), "style"));
            m.put("instrument", c.tagsOf(x.song.getId(), "instrument"));
            m.put("emotion", c.tagsOf(x.song.getId(), "emotion"));
            m.put("scene", c.tagsOf(x.song.getId(), "scene"));
            m.put("theme", c.tagsOf(x.song.getId(), "theme"));
            m.put("primaryArtistId", c.primaryArtistId.get(x.song.getId()));
            m.put("albumId", x.song.getAlbumId());
            out.add(m);
        }
        return out;
    }

    private Corpus loadCorpus() {
        Corpus c = new Corpus();
        c.songs = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .eq(Song::getDeleted, 0).eq(Song::getStatus, 1).orderByAsc(Song::getId));
        for (Song s : c.songs) c.byId.put(s.getId(), s);
        Map<Long, List<SongTag>> tags = new HashMap<>();
        for (SongTag t : songTagMapper.selectList(null)) {
            tags.computeIfAbsent(t.getSongId(), k -> new ArrayList<>()).add(t);
            c.tagKeys.computeIfAbsent(t.getSongId(), k -> new LinkedHashSet<>())
                    .add(t.getDimension() + "\u0000" + t.getTag());
            if ("vocal_type".equals(t.getDimension())) c.vocalType.put(t.getSongId(), t.getTag());
        }
        c.tagsBySong = tags;
        for (SongArtist t : songArtistMapper.selectList(new LambdaQueryWrapper<SongArtist>()
                .orderByAsc(SongArtist::getSongId).orderByAsc(SongArtist::getPosition))) {
            c.artistIdsBySong.computeIfAbsent(t.getSongId(), k -> new ArrayList<>()).add(t.getArtistId());
            c.primaryArtistId.putIfAbsent(t.getSongId(), t.getArtistId());
        }
        for (Artist a : artistMapper.selectList(null)) c.artistNames.put(a.getId(), a.getName());
        c.maxHot = Math.log1p(c.songs.stream().mapToDouble(s -> rawHot(s)).max().orElse(1.0));
        for (SongEmbedding e : songEmbeddingMapper.selectList(null)) {
            try {
                JsonNode n = objectMapper.readTree(e.getVector());
                if (n == null || !n.isArray() || n.size() == 0) continue;
                double[] v = new double[n.size()];
                for (int i = 0; i < n.size(); i++) v[i] = n.get(i).asDouble();
                c.vectors.put(e.getSongId(), v);
            } catch (Exception ex) {
                log.debug("向量解析失败 song={}: {}", e.getSongId(), ex.getMessage());
            }
        }
        return c;
    }

    private static double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        int inter = 0;
        for (String x : a) if (b.contains(x)) inter++;
        int union = a.size() + b.size() - inter;
        return union == 0 ? 0 : (double) inter / union;
    }

    private static double cosine(double[] a, double[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return 0;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
        if (na <= 0 || nb <= 0) return 0;
        return dot / Math.sqrt(na * nb);
    }

    private static double rawHot(Song s) {
        long p = s.getPlayCount() == null ? 0 : s.getPlayCount();
        long l = s.getLikeCount() == null ? 0 : s.getLikeCount();
        long d = s.getDownloadCount() == null ? 0 : s.getDownloadCount();
        long c = s.getCommentCount() == null ? 0 : s.getCommentCount();
        return p + 0.5 * l + 0.2 * d + 0.5 * c;
    }

    private static double r4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private static int clampLimit(int limit) { return Math.max(1, Math.min(50, limit <= 0 ? 20 : limit)); }

    private static double stableJitter(Long userId, long day, Long songId, double amplitude) {
        long h = 1125899906842597L;
        String key = (userId == null ? 0 : userId) + ":" + day + ":" + songId;
        for (int i = 0; i < key.length(); i++) h = 31 * h + key.charAt(i);
        return (((h >>> 11) % 1000) / 1000.0 - 0.5) * 2 * amplitude;
    }

    private static Long longVal(Map<String, Object> m, String... keys) {
        for (String k : keys) {
            Object v = m.get(k);
            if (v instanceof Number n) return n.longValue();
            if (v != null) { try { return Long.parseLong(v.toString()); } catch (Exception ignored) {} }
        }
        return null;
    }

    private static class Corpus {
        List<Song> songs;
        Map<Long, Song> byId = new HashMap<>();
        Map<Long, List<SongTag>> tagsBySong = new HashMap<>();
        Map<Long, Set<String>> tagKeys = new HashMap<>();
        Map<Long, String> vocalType = new HashMap<>();
        Map<Long, double[]> vectors = new HashMap<>();
        Map<Long, List<Long>> artistIdsBySong = new HashMap<>();
        Map<Long, Long> primaryArtistId = new HashMap<>();
        Map<Long, String> artistNames = new HashMap<>();
        double maxHot = 1;

        double hot(Song s) {
            if (maxHot <= 0) return 0;
            return Math.max(0, Math.min(1, Math.log1p(rawHot(s)) / maxHot));
        }

        double fresh(Song s) {
            if (s.getCreateTime() == null) return 0;
            long days = Math.max(0, Duration.between(s.getCreateTime(), LocalDateTime.now(ZONE)).toDays());
            return Math.exp(-days / 30.0);
        }

        String artistName(Long artistId) {
            return artistId == null ? null : artistNames.get(artistId);
        }

        String styleText(Long sid) {
            List<String> st = new ArrayList<>();
            for (SongTag t : tagsBySong.getOrDefault(sid, List.of()))
                if ("style".equals(t.getDimension())) st.add(t.getTag());
            return st.isEmpty() ? "" : "风格=" + String.join("/", st);
        }

        String oneTag(Long sid, String dim) {
            for (SongTag t : tagsBySong.getOrDefault(sid, List.of()))
                if (dim.equals(t.getDimension())) return t.getTag();
            return null;
        }

        List<String> tagsOf(Long sid, String dim) {
            List<String> vals = new ArrayList<>();
            for (SongTag t : tagsBySong.getOrDefault(sid, List.of()))
                if (dim.equals(t.getDimension()) && t.getTag() != null) vals.add(t.getTag());
            return vals;
        }
    }

    private static class UserProfile {
        Long userId;
        Map<String, Double> userTags = new HashMap<>();
        Map<Long, Double> artistAffinity = new HashMap<>();
        Set<Long> favoriteIds = new HashSet<>();
        double[] avgVector;
        boolean excludeFavorites = true;
    }

    private static class Scored {
        Song song;
        double score, vectorScore, tagSimilarity, userTagScore, hotScore, freshScore;
        double artistScore;
        String reason = "";

        Scored(Song song, double score, double vectorScore, double tagSimilarity, double userTagScore,
               double hotScore, double freshScore) {
            this.song = song; this.score = score; this.vectorScore = vectorScore; this.tagSimilarity = tagSimilarity;
            this.userTagScore = userTagScore; this.hotScore = hotScore; this.freshScore = freshScore;
        }
    }
}
