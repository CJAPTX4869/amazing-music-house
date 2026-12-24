package com.example.music.controller;

import com.example.music.common.response.Result;
import com.example.music.security.RequireAdmin;
import com.example.music.service.RecommendRecallService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.time.LocalDateTime;

/**
 * 阶段3 召回调试（仅管理员）：不写库、不做最终决策。
 * 返回候选歌曲的初排分与各分项（向量、标签、用户画像、热度、新鲜度）。
 */
@RestController
@RequestMapping("/admin/recommend/debug")
@RequireAdmin
@RequiredArgsConstructor
public class RecommendDebugController {

    private final RecommendRecallService recallService;

    @GetMapping("/similar/{songId}")
    public Result<List<Map<String, Object>>> similar(@PathVariable Long songId,
                                                     @RequestParam(defaultValue = "10") int limit) {
        return Result.success(recallService.similar(songId, limit));
    }

    @GetMapping("/guess")
    public Result<List<Map<String, Object>>> guess(@RequestParam(required = false) Long userId,
                                                   @RequestParam(defaultValue = "20") int limit) {
        return Result.success(recallService.guess(userId, limit));
    }

    @GetMapping("/daily")
    public Result<List<Map<String, Object>>> daily(@RequestParam(required = false) Long userId,
                                                   @RequestParam(defaultValue = "20") int limit) {
        return Result.success(recallService.daily(userId, limit));
    }

    @GetMapping("/temp-playlist")
    public Result<List<Map<String, Object>>> tempPlaylist(@RequestParam(required = false) Long userId,
                                                          @RequestParam(required = false) Long anchorSongId,
                                                          @RequestParam(defaultValue = "20") int limit) {
        return Result.success(recallService.tempPlaylist(userId, anchorSongId, limit));
    }

    /**
     * 单用户离线启发式评估（非准确率）：用于看推荐是否过于集中、画像/歌手是否发挥作用。
     * 不等价于A/B或线上 CTR；样本只有 1 个真实用户 + 小曲库。
     */
    @GetMapping("/evaluate")
    public Result<Map<String, Object>> evaluate(@RequestParam Long userId,
                                                 @RequestParam(defaultValue = "30") int limit) {
        int n = Math.max(1, Math.min(limit, 50));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("limit", n);
        out.put("generatedAt", LocalDateTime.now().toString());
        out.put("guess", metrics(recallService.guess(userId, n)));
        out.put("daily", metrics(recallService.daily(userId, n)));
        out.put("caveat", "单用户离线启发式评估，不是准确率；无A/B/CTR，不代表线上效果");
        return Result.success(out);
    }

    private Map<String, Object> metrics(List<Map<String, Object>> items) {
        int count = items.size();
        Set<Long> songs = new LinkedHashSet<>();
        Set<Long> artists = new LinkedHashSet<>();
        Set<Long> albums = new LinkedHashSet<>();
        Map<Long, Integer> artistCount = new HashMap<>();
        Map<Long, Integer> albumCount = new HashMap<>();
        Map<String, Integer> styleCount = new HashMap<>();
        double sumScore = 0, sumTag = 0, sumArtist = 0;
        int artistPositive = 0;
        for (Map<String, Object> x : items) {
            if (x.get("songId") instanceof Number sn) songs.add(sn.longValue());
            if (x.get("primaryArtistId") instanceof Number an) {
                long id = an.longValue();
                artists.add(id);
                artistCount.merge(id, 1, Integer::sum);
            }
            if (x.get("albumId") instanceof Number ln) {
                long id = ln.longValue();
                albums.add(id);
                albumCount.merge(id, 1, Integer::sum);
            }
            sumScore += number(x.get("score"));
            sumTag += number(x.get("userTagScore"));
            double a = number(x.get("artistScore"));
            sumArtist += a;
            if (a > 0) artistPositive++;
            Object styles = x.get("style");
            if (styles instanceof List<?> list) {
                for (Object s : list) if (s != null) styleCount.merge(s.toString(), 1, Integer::sum);
            }
        }
        int maxArtist = artistCount.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        int maxAlbum = albumCount.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<Map.Entry<String, Integer>> topStyles = styleCount.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(5).toList();
        Map<String, Integer> styles = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : topStyles) styles.put(e.getKey(), e.getValue());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", count);
        out.put("distinctSongs", songs.size());
        out.put("distinctPrimaryArtists", artists.size());
        out.put("distinctAlbums", albums.size());
        out.put("maxPerPrimaryArtist", maxArtist);
        out.put("maxPerAlbum", maxAlbum);
        out.put("avgScore", round(count == 0 ? 0 : sumScore / count));
        out.put("avgUserTagScore", round(count == 0 ? 0 : sumTag / count));
        out.put("avgArtistScore", round(count == 0 ? 0 : sumArtist / count));
        out.put("artistPositiveRate", round(count == 0 ? 0 : (double) artistPositive / count));
        out.put("topStyles", styles);
        return out;
    }

    private static double number(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0.0;
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
