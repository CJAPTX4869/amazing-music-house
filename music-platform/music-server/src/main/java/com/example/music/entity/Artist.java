package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 歌手实体（显示文本仍保留在 song.artist；这里用于规范化页面/推荐关系）。 */
@Data
@TableName("artist")
public class Artist {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String normalizedName;
    private String avatarPath;
    private String bio;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
