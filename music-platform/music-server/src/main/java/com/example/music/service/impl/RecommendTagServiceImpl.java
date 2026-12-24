package com.example.music.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.dto.RecommendTagItemDTO;
import com.example.music.dto.RecommendTagSaveDTO;
import com.example.music.entity.Song;
import com.example.music.entity.SongTag;
import com.example.music.event.RecommendTagsChangedEvent;
import com.example.music.mapper.SongMapper;
import com.example.music.mapper.SongTagMapper;
import com.example.music.mapper.SongEmbeddingMapper;
import com.example.music.service.RecommendTagService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 推荐标签受控词表 + 管理端人工保存。
 * 词表是 Java / Python / 前端共享的唯一来源（music-platform/config/recommend-tag-vocab.json）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendTagServiceImpl implements RecommendTagService {

    private final SongTagMapper songTagMapper;
    private final SongMapper songMapper;
    private final SongEmbeddingMapper songEmbeddingMapper;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${app.recommend.tag-vocab-path:../config/recommend-tag-vocab.json}")
    private String vocabPath;

    private volatile JsonNode cachedVocab;

    @Override
    public JsonNode vocab() {
        JsonNode current = cachedVocab;
        if (current != null) return current;
        synchronized (this) {
            if (cachedVocab != null) return cachedVocab;
            try {
                Path path = Path.of(vocabPath);
                if (!Files.exists(path)) {
                    Path fallback = Path.of("config", "recommend-tag-vocab.json");
                    if (Files.exists(fallback)) path = fallback;
                }
                JsonNode root = objectMapper.readTree(Files.readString(path));
                if (root == null || !root.path("dimensions").isObject()) {
                    throw new IllegalStateException("词表缺少 dimensions: " + path);
                }
                cachedVocab = root;
                log.info("推荐标签词表已加载: {}", path.toAbsolutePath());
                return root;
            } catch (Exception e) {
                throw new BusinessException(500, "推荐标签词表加载失败: " + e.getMessage());
            }
        }
    }

    @Override
    public List<SongTag> songTags(Long songId) {
        ensureSong(songId);
        return songTagMapper.selectList(new LambdaQueryWrapper<SongTag>()
                .eq(SongTag::getSongId, songId)
                .orderByAsc(SongTag::getDimension, SongTag::getTag));
    }

    @Override
    @Transactional
    public List<SongTag> saveManualTags(Long songId, RecommendTagSaveDTO dto) {
        ensureSong(songId);
        JsonNode dimensions = vocab().path("dimensions");
        List<RecommendTagItemDTO> incoming = dto.getTags() == null ? List.of() : dto.getTags();

        Map<String, List<String>> grouped = new LinkedHashMap<>();
        Set<String> dedup = new HashSet<>();
        for (RecommendTagItemDTO item : incoming) {
            String dim = item.getDimension() == null ? "" : item.getDimension().trim();
            String tag = item.getTag() == null ? "" : item.getTag().trim();
            JsonNode def = dimensions.get(dim);
            if (def == null) throw new BusinessException(400, "未知标签维度: " + dim);
            Set<String> allowed = new HashSet<>();
            for (JsonNode v : def.path("values")) allowed.add(v.asText());
            if (!allowed.contains(tag)) throw new BusinessException(400, "标签不在词表中: " + dim + "=" + tag);
            if (!dedup.add(dim + "\u0000" + tag)) continue;
            List<String> list = grouped.computeIfAbsent(dim, k -> new ArrayList<>());
            if (list.size() >= def.path("max").asInt(1)) {
                throw new BusinessException(400, "标签数量超过上限: " + dim);
            }
            list.add(tag);
        }
        // 人工保存是整份替换：当前尚无 LLM 标签批量写入；后续跑完 LLM 后
        // 人工编辑会以 manual 行覆盖该歌曲，保证推荐侧读取到人工修正结果。
        songTagMapper.delete(new LambdaQueryWrapper<SongTag>().eq(SongTag::getSongId, songId));

        List<SongTag> saved = new ArrayList<>();
        for (Map.Entry<String, List<String>> en : grouped.entrySet()) {
            for (String tag : en.getValue()) {
                SongTag row = new SongTag();
                row.setSongId(songId);
                row.setDimension(en.getKey());
                row.setTag(tag);
                row.setWeight(BigDecimal.ONE);
                row.setSource("manual");
                row.setModel(null);
                songTagMapper.insert(row);
                saved.add(row);
            }
        }
        // 标签变化 → 旧向量已过期；删除后由 embed-batch 增量重算，绝不继续拿旧标签的向量。
        songEmbeddingMapper.deleteById(songId);
        // 事务提交成功后自动重算该歌曲向量并刷新用户画像；若事务回滚不会触发。
        eventPublisher.publishEvent(new RecommendTagsChangedEvent(List.of(songId)));
        return songTagMapper.selectList(new LambdaQueryWrapper<SongTag>()
                .eq(SongTag::getSongId, songId)
                .orderByAsc(SongTag::getDimension, SongTag::getTag));
    }

    private void ensureSong(Long songId) {
        Song song = songId == null ? null : songMapper.selectById(songId);
        if (song == null) throw new BusinessException(404, "歌曲不存在");
    }
}
