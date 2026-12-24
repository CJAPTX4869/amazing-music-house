package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("song_embedding")
public class SongEmbedding {

    @TableId(type = IdType.INPUT)
    private Long songId;

    private String model;

    private Integer dim;

    /** JSON array（BGE-M3 1024 维 float） */
    private String vector;

    private String contentHash;

    private LocalDateTime updatedAt;
}
