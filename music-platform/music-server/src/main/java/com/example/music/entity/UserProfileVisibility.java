package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户资料字段可见性：每个 (userId, fieldCode) 一行，0=仅自己 1=公开。
 */
@Data
@TableName("user_profile_visibility")
public class UserProfileVisibility {
    private Long userId;
    private String fieldCode;
    private Integer visibility;
    private LocalDateTime updatedAt;
}
