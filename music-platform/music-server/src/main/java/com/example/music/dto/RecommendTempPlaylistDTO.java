package com.example.music.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class RecommendTempPlaylistDTO {

    @NotNull(message = "anchorSongId 不能为空")
    private Long anchorSongId;

    @Min(1)
    @Max(50)
    private Integer limit;
}
