package com.example.music.controller;

import com.example.music.common.response.Result;
import com.example.music.dto.RecommendTagSaveDTO;
import com.example.music.dto.RecommendTagBatchDTO;
import com.example.music.dto.RecommendEmbeddingBatchDTO;
import com.example.music.entity.SongTag;
import com.example.music.security.RequireAdmin;
import com.example.music.service.RecommendTagService;
import com.example.music.service.RecommendTagBatchService;
import com.example.music.service.RecommendEmbeddingService;
import com.example.music.service.RecommendUserProfileService;
import com.example.music.service.RecommendStatusService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 推荐标签管理：词表、读取/保存一首歌的人工推荐标签。
 * 在线推荐接口与离线打标后续接同一批表，前端只调 `/api/admin/recommend/*`。
 */
@RestController
@RequestMapping("/admin/recommend")
@RequireAdmin
@RequiredArgsConstructor
public class AdminRecommendController {

    private final RecommendTagService recommendTagService;
    private final RecommendTagBatchService recommendTagBatchService;
    private final RecommendEmbeddingService recommendEmbeddingService;
    private final RecommendUserProfileService recommendUserProfileService;
    private final RecommendStatusService recommendStatusService;

    @GetMapping("/tag-vocab")
    public Result<JsonNode> vocab() {
        return Result.success(recommendTagService.vocab());
    }

    @GetMapping("/songs/{songId}/tags")
    public Result<List<SongTag>> songTags(@PathVariable Long songId) {
        return Result.success(recommendTagService.songTags(songId));
    }

    @PutMapping("/songs/{songId}/tags")
    public Result<List<SongTag>> save(@PathVariable Long songId,
                                      @Valid @RequestBody RecommendTagSaveDTO dto) {
        return Result.success("推荐标签已保存", recommendTagService.saveManualTags(songId, dto));
    }

    /**
     * 批量调用 DeepSeek 打标并写入 song_tag（source=llm）。
     * 传 songIds 可只跑指定歌；不传则自动选未打标歌曲（默认最多 500）。
     * 人工标签(manual)始终跳过，不覆盖。同步执行，218 首约 1~2 分钟；建议先用少量 songIds 试点。
     */
    @PostMapping("/tag-batch")
    public Result<Map<String, Object>> tagBatch(@Valid @RequestBody(required = false) RecommendTagBatchDTO dto) {
        return Result.success(recommendTagBatchService.run(dto));
    }

    /**
     * 批量生成 BGE-M3 向量并写 song_embedding。传 songIds 可只跑指定歌；
     * 默认跳过 hash/model 未变化的歌曲，force=true 才全部重算。
     */
    @PostMapping("/embed-batch")
    public Result<Map<String, Object>> embedBatch(@Valid @RequestBody(required = false) RecommendEmbeddingBatchDTO dto) {
        return Result.success(recommendEmbeddingService.run(dto));
    }

    /**
     * 从“我喜欢的音乐”+ behavior_log 重新汇总用户画像 user_tag。
     * 可选 userId 只重建一个用户；默认全量。规则见 RecommendUserProfileService。
     */
    @PostMapping("/profile-batch")
    public Result<Map<String, Object>> profileBatch(@RequestParam(required = false) Long userId) {
        return Result.success(recommendUserProfileService.rebuild(userId));
    }

    /** 管理端只读状态：待人工打标歌曲、缺向量歌曲、manual/llm/vector 覆盖统计。 */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.success(recommendStatusService.status());
    }
}
