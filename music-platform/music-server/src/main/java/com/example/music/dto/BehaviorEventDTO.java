package com.example.music.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 一条行为事件。action/时长允许留空：时长为空时服务端用 song.duration 兜底。
 */
@Data
public class BehaviorEventDTO {

    @NotBlank(message = "eventId 不能为空")
    @Size(max = 64, message = "eventId 过长")
    @Pattern(regexp = "[A-Za-z0-9_-]+", message = "eventId 只允许字母、数字、下划线、连字符")
    private String eventId;

    @NotNull(message = "songId 不能为空")
    private Long songId;

    @NotBlank(message = "action 不能为空")
    @Size(max = 24, message = "action 过长")
    private String action;

    @Size(max = 64, message = "sessionId 过长")
    private String sessionId;

    @Size(max = 32, message = "scene 过长")
    private String scene;

    @DecimalMin(value = "0.0", message = "playSeconds 不能为负")
    @DecimalMax(value = "86400.0", message = "playSeconds 过大")
    private Double playSeconds;

    @DecimalMin(value = "0.0", message = "totalSeconds 不能为负")
    @DecimalMax(value = "86400.0", message = "totalSeconds 过大")
    private Double totalSeconds;

    private Long anchorSongId;

    @Size(max = 64, message = "requestId 过长")
    private String requestId;

    /** 客户端事件时间（epoch millis），仅作参考；推荐默认按服务端 created_at。 */
    private Long clientTime;
}
