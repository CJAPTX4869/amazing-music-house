package com.example.music.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 管理端保存一首歌的推荐标签（人工覆盖当前整份标签）。
 */
@Data
public class RecommendTagSaveDTO {

    @NotNull(message = "tags 不能为空数组")
    @Valid
    private List<RecommendTagItemDTO> tags;
}
