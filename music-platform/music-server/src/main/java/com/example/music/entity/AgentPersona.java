package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** AI 伴听角色设定（per-user；默认小奇由 service 自动建）。 */
@Data
@TableName("agent_persona")
public class AgentPersona {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String name;
    private String avatarPath;
    private String personality;
    private String speakingStyle;
    private String background;
    private String examplePhrases;
    private String voiceProvider;
    private String voiceId;
    private BigDecimal voiceSpeed;
    private BigDecimal voicePitch;
    private Integer isActive;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
