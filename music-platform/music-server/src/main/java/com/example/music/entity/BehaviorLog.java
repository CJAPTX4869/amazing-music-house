package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 推荐行为日志（推荐闭环的原始反馈）。
 * 客户端只上报事件；userId 永远从登录态取，play_seconds/played_ratio 由服务端校验计算。
 */
@Data
@TableName("behavior_log")
public class BehaviorLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 客户端幂等键 */
    private String eventId;

    private Long userId;

    private Long songId;

    private String sessionId;

    /** 来源推荐场景 */
    private String scene;

    /** play/progress/complete/skip/favorite/unfavorite/download */
    private String action;

    private Double playSeconds;

    private Double totalSeconds;

    private Double playedRatio;

    private Long anchorSongId;

    private String requestId;

    private LocalDateTime clientTime;

    private LocalDateTime createdAt;
}
