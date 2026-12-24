package com.example.music.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RecommendTagItemDTO {

    @NotBlank(message = "标签维度不能为空")
    @Size(max = 32, message = "标签维度过长")
    private String dimension;

    @NotBlank(message = "标签值不能为空")
    @Size(max = 64, message = "标签值过长")
    private String tag;
}
