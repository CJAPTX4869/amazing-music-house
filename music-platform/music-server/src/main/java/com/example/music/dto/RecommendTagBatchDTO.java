package com.example.music.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.util.List;

/**
 * 批量 LLM 打标请求。songIds 为空时取全部未打标歌曲（默认最多 500）。
 */
@Data
public class RecommendTagBatchDTO {

    /** 为空 = 自动选歌；传入则只处理这些歌 */
    private List<Long> songIds;

    /** 自动选歌时最多处理多少首（1~500），默认 500 */
    @Min(1)
    @Max(500)
    private Integer limit;

    /** true = 重跑已有 llm 标签的歌曲；manual 人工标签始终跳过 */
    private Boolean force;
}
