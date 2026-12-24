package com.example.music.agent;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** 长期记忆手动添加/编辑。只允许音乐相关；敏感/非音乐信息不应写入。 */
@Data
public class AgentMemoryDTO {
    @Pattern(regexp = "preference|scene|artist|dislike|routine", message = "不支持的记忆类型")
    private String kind = "preference";

    @NotBlank(message = "记忆内容不能为空")
    @Size(max = 500, message = "记忆内容不能超过500字")
    private String content;

    @DecimalMin(value = "0.0", message = "importance 必须在 0~1")
    @DecimalMax(value = "1.0", message = "importance 必须在 0~1")
    private BigDecimal importance = new BigDecimal("0.50");
}
