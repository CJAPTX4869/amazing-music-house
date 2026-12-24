package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.entity.Playlist;
import com.example.music.entity.PlaylistSong;
import com.example.music.entity.Song;
import com.example.music.entity.User;
import com.example.music.entity.UserTag;
import com.example.music.mapper.UserMapper;
import com.example.music.mapper.PlaylistMapper;
import com.example.music.mapper.PlaylistSongMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.UserTagMapper;
import com.example.music.vo.SongVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 推荐歌单（不调用 LLM）：
 * - 9 个主题歌单：真实写入 playlist / playlist_song，归属专用普通账号 official_playlists（歌单编辑部，role=0），
 *   绝不归属系统管理员 admin(id=1)；type=0/status=1，可被播放/收藏。
 * - 今日为你定制：每次按用户 daily 召回动态返回，不写 playlist 表（不骚扰用户歌单）。
 * 专利边界：只用 song_tag + user_tag + 规则召回；不用图片偏好预测/多模态神经网络/自动封面。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendPlaylistService {

    /** 专用客户端内容运营账号（role=0），不是系统管理员。 */
    private static final String SYSTEM_OWNER_USERNAME = "official_playlists";
    private static final int THEME_SONG_LIMIT = 20;
    private static final int TODAY_LIMIT = 30;

    private record ThemeDef(String key, String title, String subtitle, Map<String, List<String>> filters) {}

    private static final List<ThemeDef> THEMES = List.of(
            new ThemeDef("ri-anime-pop", "日系动漫流行", "日语 · 动漫二次元 · 流行 / ACG",
                    Map.of("style", List.of("流行", "ACG/动漫"), "language_group", List.of("日语"), "theme", List.of("动漫/二次元"))),
            new ThemeDef("night-healing", "深夜治愈", "夜晚 · 睡前 · 治愈 / 安静",
                    Map.of("emotion", List.of("治愈", "安静"), "scene", List.of("夜晚", "睡前"))),
            new ThemeDef("instrumental-focus", "纯音乐专注时刻", "纯音乐 · 轻音乐 / 环境音乐 · 安静 / 治愈 / 放松",
                    Map.of("vocal_type", List.of("纯音乐"), "style", List.of("轻音乐", "环境音乐"), "emotion", List.of("安静", "治愈", "放松"))),
            new ThemeDef("epic-symphonic", "史诗交响·燃向", "纯音乐 · 弦乐 / 管乐 · 史诗 / 激昂 / 热血",
                    Map.of("vocal_type", List.of("纯音乐"), "instrument", List.of("弦乐", "管乐"), "emotion", List.of("史诗", "激昂", "热血"))),
            new ThemeDef("folk-instrumental", "民族器乐", "纯音乐 · 民族乐器 · 东方器乐",
                    Map.of("vocal_type", List.of("纯音乐"), "instrument", List.of("民族乐器"))),
            new ThemeDef("chinese-nostalgia", "华语怀旧经典", "华语 · 怀旧",
                    Map.of("language_group", List.of("华语"), "emotion", List.of("怀旧"))),
            new ThemeDef("western-pop", "欧美流行精选", "欧美 · 流行 / 摇滚 / 民谣 / 电子",
                    Map.of("language_group", List.of("欧美"), "style", List.of("流行", "摇滚", "民谣", "电子", "舞曲", "R&B", "乡村"))),
            new ThemeDef("sports-game", "热血运动电竞", "运动 / 游戏 · 电子 / 摇滚 / 舞曲 · 热血 / 激昂",
                    Map.of("style", List.of("电子", "舞曲", "摇滚", "ACG/动漫"), "scene", List.of("运动", "游戏"), "emotion", List.of("热血", "激昂"))),
            new ThemeDef("rainy-folk", "雨天独处民谣", "雨天 / 独处 · 民谣 · 安静 / 伤感 / 思念",
                    Map.of("style", List.of("民谣"), "emotion", List.of("安静", "伤感", "思念"), "scene", List.of("雨天", "独处"))),
            new ThemeDef("bedtime-ost", "睡前安静原声", "睡前 / 夜晚 · 原声配乐 / 轻音乐 · 放松 / 安静",
                    Map.of("style", List.of("原声配乐", "轻音乐"), "scene", List.of("睡前", "夜晚"), "emotion", List.of("放松", "安静"))),
            new ThemeDef("guofeng", "古风国风", "古风 / 国风 · 民族乐器 / 传统意境",
                    Map.of("style", List.of("古风/国风")))
    );

    private final RecommendRecallService recallService;
    private final SongService songService;
    private final SongMapper songMapper;
    private final PlaylistMapper playlistMapper;
    private final PlaylistSongMapper playlistSongMapper;
    private final UserTagMapper userTagMapper;
    private final UserMapper userMapper;

    /** 管理员手动重建或每日定时重建；幂等，不删除用户自己的歌单。 */
    @Transactional(rollbackFor = Exception.class)
    public synchronized Map<String, Object> rebuildThemes() {
        Long ownerId = systemOwnerId();
        int created = 0, updated = 0, skipped = 0, totalSongs = 0;
        List<Map<String, Object>> summary = new ArrayList<>();
        for (ThemeDef def : THEMES) {
            List<Map<String, Object>> recall = recallService.style(null, def.filters(), THEME_SONG_LIMIT);
            List<Long> ids = new ArrayList<>();
            Map<Long, Integer> artistCount = new HashMap<>();
            Map<Long, Integer> albumCount = new HashMap<>();
            for (Map<String, Object> r : recall) {
                Object o = r.get("songId");
                if (!(o instanceof Number n)) continue;
                Long artistId = r.get("primaryArtistId") instanceof Number an ? an.longValue() : null;
                Long albumId = r.get("albumId") instanceof Number ln ? ln.longValue() : null;
                // 主题歌单也严格执行：同主歌手最多 2 首、同专辑最多 1 首（不够就少收，不破例）
                if (artistId != null && artistCount.getOrDefault(artistId, 0) >= 2) continue;
                if (albumId != null && albumCount.getOrDefault(albumId, 0) >= 1) continue;
                ids.add(n.longValue());
                if (artistId != null) artistCount.merge(artistId, 1, Integer::sum);
                if (albumId != null) albumCount.merge(albumId, 1, Integer::sum);
                if (ids.size() >= THEME_SONG_LIMIT) break;
            }
            if (ids.size() < 5) {
                skipped++;
                log.warn("主题歌单跳过（歌曲不足）：{} ids={}", def.title(), ids.size());
                continue;
            }
            List<Song> songs = songMapper.selectBatchIds(ids);
            Map<Long, Song> byId = new HashMap<>();
            for (Song s : songs) byId.put(s.getId(), s);
            List<Song> ordered = new ArrayList<>();
            for (Long id : ids) if (byId.containsKey(id)) ordered.add(byId.get(id));
            if (ordered.size() < 5) {
                skipped++;
                continue;
            }
            Playlist existing = playlistMapper.selectOne(new LambdaQueryWrapper<Playlist>()
                    .eq(Playlist::getUserId, ownerId).eq(Playlist::getType, 0)
                    .eq(Playlist::getName, def.title()).last("LIMIT 1"));
            String coverPath = ordered.stream().map(Song::getCoverPath)
                    .filter(StringUtils::hasText).findFirst().orElse(null);
            Playlist playlist = existing == null ? new Playlist() : existing;
            playlist.setName(def.title());
            playlist.setDescription("推荐歌单 · " + def.subtitle());
            playlist.setCoverPath(coverPath);
            playlist.setUserId(ownerId);
            playlist.setType(0);
            playlist.setStatus(1);
            playlist.setSongCount(ordered.size());
            if (existing == null) {
                playlist.setCollectCount(0);
                playlist.setPlayCount(0);
                playlistMapper.insert(playlist);
                created++;
            } else {
                playlistMapper.updateById(playlist);
                updated++;
            }
            playlistSongMapper.delete(new LambdaQueryWrapper<PlaylistSong>()
                    .eq(PlaylistSong::getPlaylistId, playlist.getId()));
            int pos = 0;
            for (Song s : ordered) {
                PlaylistSong link = new PlaylistSong();
                link.setPlaylistId(playlist.getId());
                link.setSongId(s.getId());
                link.setSortOrder(pos++);
                playlistSongMapper.insert(link);
            }
            totalSongs += ordered.size();
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("key", def.key());
            one.put("id", playlist.getId());
            one.put("name", def.title());
            one.put("songCount", ordered.size());
            one.put("created", existing == null);
            summary.add(one);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("themes", summary);
        out.put("created", created);
        out.put("updated", updated);
        out.put("skipped", skipped);
        out.put("totalSongs", totalSongs);
        log.info("推荐主题歌单重建完成：themes={} created={} updated={} skipped={} totalSongs={}",
                summary.size(), created, updated, skipped, totalSongs);
        return out;
    }

    /** 每日 06:15 自动刷新主题歌单（6:00 日推边界之后）。 */
    @Scheduled(cron = "0 15 6 * * *", zone = "Asia/Shanghai")
    @Transactional(rollbackFor = Exception.class)
    public void scheduledRebuild() {
        try {
            rebuildThemes();
        } catch (Exception e) {
            log.warn("定时重建推荐主题歌单失败（保留旧歌单）：{}", e.toString());
        }
    }

    /** 返回今日为你定制 + 推荐主题歌单卡片。只读；不改变用户歌单。 */
    public Map<String, Object> forUser(Long userId) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", buildToday(userId));
        out.put("themes", listThemeCards());
        return out;
    }

    private Map<String, Object> buildToday(Long userId) {
        List<String> tags = topTags(userId);
        List<Map<String, Object>> recall = recallService.daily(userId, TODAY_LIMIT);
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> r : recall) {
            Object o = r.get("songId");
            if (o instanceof Number n) ids.add(n.longValue());
        }
        List<Song> songs = ids.isEmpty() ? List.of() : songMapper.selectBatchIds(ids);
        Map<Long, Song> byId = new HashMap<>();
        for (Song s : songs) byId.put(s.getId(), s);
        List<Song> ordered = new ArrayList<>();
        for (Long id : ids) if (byId.containsKey(id)) ordered.add(byId.get(id));
        List<SongVO> vos = ordered.isEmpty() ? List.of() : songService.convertToVO(ordered);
        Map<Long, SongVO> voById = new HashMap<>();
        for (SongVO vo : vos) voById.put(vo.getId(), vo);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> r : recall) {
            Object o = r.get("songId");
            if (!(o instanceof Number n)) continue;
            SongVO vo = voById.get(n.longValue());
            if (vo == null) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("song", vo);
            item.put("score", r.get("score"));
            item.put("reason", r.get("reason"));
            items.add(item);
        }
        Map<String, Object> today = new LinkedHashMap<>();
        today.put("title", "今日为你定制");
        today.put("subtitle", tags.isEmpty() ? "根据你的听歌口味，为你准备 30 首" : "今天偏向 · " + String.join(" / ", tags));
        today.put("description", tags.isEmpty() ? "每天 6:00 更新" : "根据你的常听 " + String.join(" / ", tags) + " 生成 · 每天 6:00 更新");
        today.put("tags", tags);
        today.put("songCount", items.size());
        today.put("coverUrl", (!vos.isEmpty() && StringUtils.hasText(vos.get(0).getCoverUrl())) ? vos.get(0).getCoverUrl() : null);
        today.put("items", items);
        return today;
    }

    private List<Map<String, Object>> listThemeCards() {
        Long ownerId = systemOwnerId();
        List<Playlist> rows = playlistMapper.selectList(new LambdaQueryWrapper<Playlist>()
                .eq(Playlist::getUserId, ownerId).eq(Playlist::getType, 0).eq(Playlist::getStatus, 1));
        Map<String, Playlist> byName = new HashMap<>();
        for (Playlist p : rows) byName.put(p.getName(), p);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ThemeDef def : THEMES) {
            Playlist p = byName.get(def.title());
            if (p == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("key", def.key());
            m.put("name", p.getName());
            m.put("description", p.getDescription());
            m.put("coverUrl", StringUtils.hasText(p.getCoverPath()) ? "/playlists/" + p.getId() + "/cover" : null);
            m.put("songCount", p.getSongCount() == null ? 0 : p.getSongCount());
            m.put("playCount", p.getPlayCount() == null ? 0 : p.getPlayCount());
            m.put("collectCount", p.getCollectCount() == null ? 0 : p.getCollectCount());
            m.put("tags", flattenTags(def.filters()));
            out.add(m);
        }
        return out;
    }

    private static List<String> flattenTags(Map<String, List<String>> filters) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String dim : List.of("language_group", "style", "emotion", "scene", "theme", "vocal_type")) {
            List<String> dims = filters.get(dim);
            if (dims != null) values.addAll(dims);
        }
        return new ArrayList<>(values);
    }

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

    private Long systemOwnerId() {
        User owner = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, SYSTEM_OWNER_USERNAME).last("LIMIT 1"));
        if (owner == null) {
            throw new IllegalStateException("推荐歌单专用普通账号不存在：" + SYSTEM_OWNER_USERNAME);
        }
        if (Integer.valueOf(1).equals(owner.getRole())) {
            throw new IllegalStateException("推荐歌单专用账号不能是系统管理员：" + SYSTEM_OWNER_USERNAME);
        }
        return owner.getId();
    }
}
