package com.example.music.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.util.List;

@Data
public class RecommendEmbeddingBatchDTO {

    private List<Long> songIds;

    @Min(1)
    @Max(500)
    private Integer limit;

    /** true = 忽略已有向量，全部重算 */
    private Boolean force;
}
