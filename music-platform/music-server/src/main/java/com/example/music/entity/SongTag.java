package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 推荐标签（受控词表；维度 + 标签一行）。
 */
@Data
@TableName("song_tag")
public class SongTag {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long songId;

    private String dimension;

    private String tag;

    private BigDecimal weight;

    /** rule / llm / manual */
    private String source;

    private String model;

    private LocalDateTime updatedAt;
}
