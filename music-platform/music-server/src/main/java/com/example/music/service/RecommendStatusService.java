package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.entity.Song;
import com.example.music.entity.SongEmbedding;
import com.example.music.entity.SongTag;
import com.example.music.mapper.SongEmbeddingMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.SongTagMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 管理端推荐素材状态：哪些歌待人工打标、哪些歌没有向量。
 * 不触发任何写入，只读统计；给歌曲管理页显示“待人工打标 / 缺向量”。
 */
@Service
@RequiredArgsConstructor
public class RecommendStatusService {

    private final SongMapper songMapper;
    private final SongTagMapper songTagMapper;
    private final SongEmbeddingMapper songEmbeddingMapper;

    public Map<String, Object> status() {
        List<Song> songs = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .eq(Song::getDeleted, 0).orderByAsc(Song::getId));
        List<SongTag> allTags = songTagMapper.selectList(null);
        Map<Long, Set<String>> dimsBySong = new LinkedHashMap<>();
        Set<Long> manual = new HashSet<>();
        Set<Long> llm = new HashSet<>();
        for (SongTag t : allTags) {
            dimsBySong.computeIfAbsent(t.getSongId(), k -> new HashSet<>()).add(t.getDimension());
            if ("manual".equals(t.getSource())) manual.add(t.getSongId());
            if ("llm".equals(t.getSource())) llm.add(t.getSongId());
        }
        Set<Long> withEmbedding = new HashSet<>();
        for (SongEmbedding e : songEmbeddingMapper.selectList(new LambdaQueryWrapper<SongEmbedding>()
                .select(SongEmbedding::getSongId))) {
            withEmbedding.add(e.getSongId());
        }

        List<Long> pendingTagIds = new ArrayList<>();
        List<Long> missingEmbeddingIds = new ArrayList<>();
        List<Map<String, Object>> pendingTagList = new ArrayList<>();
        List<Map<String, Object>> missingEmbeddingList = new ArrayList<>();
        int tagged = 0, manualCount = 0, llmCount = 0;
        for (Song s : songs) {
            Set<String> dims = dimsBySong.getOrDefault(s.getId(), Set.of());
            boolean taggedSong = dims.contains("vocal_type");
            if (taggedSong) tagged++;
            if (manual.contains(s.getId())) manualCount++;
            if (llm.contains(s.getId())) llmCount++;
            if (!taggedSong) {
                pendingTagIds.add(s.getId());
                if (pendingTagList.size() < 200) pendingTagList.add(brief(s));
            }
            if (!withEmbedding.contains(s.getId())) {
                missingEmbeddingIds.add(s.getId());
                if (missingEmbeddingList.size() < 200) missingEmbeddingList.add(brief(s));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalSongs", songs.size());
        out.put("taggedSongs", tagged);
        out.put("pendingTagSongs", songs.size() - tagged);
        out.put("manualSongs", manualCount);
        out.put("llmSongs", llmCount);
        out.put("embeddingSongs", songs.size() - missingEmbeddingIds.size());
        out.put("missingEmbeddingSongs", missingEmbeddingIds.size());
        out.put("pendingTagIds", pendingTagIds);
        out.put("pendingTagList", pendingTagList);
        out.put("missingEmbeddingIds", missingEmbeddingIds);
        out.put("missingEmbeddingList", missingEmbeddingList);
        return out;
    }

    private static Map<String, Object> brief(Song s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("title", s.getTitle());
        m.put("artist", s.getArtist());
        m.put("status", s.getStatus());
        return m;
    }
}
