package com.example.music.agent;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** 角色/语气配置。只影响表达，不覆盖安全/候选/工具约束。 */
@Data
public class AgentPersonaDTO {
    @NotBlank(message = "角色名不能为空")
    @Size(max = 40, message = "角色名不能超过40字")
    private String name;

    @Size(max = 1000) private String personality;
    @Size(max = 1000) private String speakingStyle;
    @Size(max = 1000) private String background;
    @Size(max = 1000) private String examplePhrases;
    @Size(max = 30) private String voiceProvider;
    @Size(max = 80) private String voiceId;
    @DecimalMin("0.5") @DecimalMax("2.0") private BigDecimal voiceSpeed;
    @DecimalMin("-12.0") @DecimalMax("12.0") private BigDecimal voicePitch;
}
