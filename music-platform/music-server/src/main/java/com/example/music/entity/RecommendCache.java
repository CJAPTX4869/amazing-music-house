package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("recommend_cache")
public class RecommendCache {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String scene;
    private String contextHash;
    private Long anchorSongId;
    private String songIds;
    private String scores;
    private String decisionPath;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
}
