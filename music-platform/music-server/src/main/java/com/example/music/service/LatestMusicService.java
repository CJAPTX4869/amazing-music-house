package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.entity.Song;
import com.example.music.entity.SongTag;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.SongTagMapper;
import com.example.music.vo.SongVO;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 最新音乐筛选（新 song_tag 体系）。
 * 只按人工/LLM维护的推荐标签 vocal_type / language_group 过滤，不再读取旧 song.tags。
 * 数据量小：全量在架歌曲（创建时间倒序）在内存中过滤后取 limit —— 即时反映标签修改。
 */
@Service
@RequiredArgsConstructor
public class LatestMusicService {

    private final SongMapper songMapper;
    private final SongTagMapper songTagMapper;
    private final SongService songService;
    private final RecommendTagService recommendTagService;

    public List<SongVO> latest(String vocalType, String languageGroup, int limit) {
        int size = Math.max(1, Math.min(100, limit));
        String vt = StringUtils.hasText(vocalType) ? vocalType.trim() : null;
        String lg = StringUtils.hasText(languageGroup) ? languageGroup.trim() : null;
        if (vt != null) validate("vocal_type", vt);
        if (lg != null) validate("language_group", lg);

        List<Song> songs = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .eq(Song::getDeleted, 0).eq(Song::getStatus, 1)
                .orderByDesc(Song::getCreateTime).orderByDesc(Song::getId));
        List<Song> picked;
        if (vt == null && lg == null) {
            picked = songs.subList(0, Math.min(size, songs.size()));
        } else {
            Map<Long, Set<String>> vtBySong = new HashMap<>();
            Map<Long, Set<String>> lgBySong = new HashMap<>();
            List<SongTag> tags = songTagMapper.selectList(new LambdaQueryWrapper<SongTag>()
                    .in(SongTag::getDimension, "vocal_type", "language_group"));
            for (SongTag t : tags) {
                Map<Long, Set<String>> target = "vocal_type".equals(t.getDimension()) ? vtBySong : lgBySong;
                target.computeIfAbsent(t.getSongId(), k -> new HashSet<>()).add(t.getTag());
            }
            List<Song> filtered = new ArrayList<>();
            for (Song s : songs) {
                if (vt != null && !vtBySong.getOrDefault(s.getId(), Set.of()).contains(vt)) continue;
                if (lg != null && !lgBySong.getOrDefault(s.getId(), Set.of()).contains(lg)) continue;
                filtered.add(s);
                if (filtered.size() >= size) break;
            }
            picked = filtered;
        }
        return picked.isEmpty() ? List.of() : songService.convertToVO(picked);
    }

    private void validate(String dimension, String value) {
        JsonNode def = recommendTagService.vocab().path("dimensions").path(dimension);
        if (!def.isObject()) throw new BusinessException(500, "推荐标签词表未配置: " + dimension);
        for (JsonNode v : def.path("values")) {
            if (value.equals(v.asText())) return;
        }
        throw new BusinessException(400, "无效的" + (("vocal_type".equals(dimension)) ? "歌曲类型" : "语种")
                + "筛选值: " + value);
    }
}
