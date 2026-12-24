package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户画像标签（同一 tag 在不同维度是不同兴趣，如“其他”不能串维度）。
 */
@Data
@TableName("user_tag")
public class UserTag {
    private Long userId;
    private String dimension;
    private String tag;
    private Double weight;
    private LocalDateTime updatedAt;
}
