package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 专辑实体。同名专辑按 (normalized_name, primary_artist_id) 区分；完整艺人列表在 album_artist。 */
@Data
@TableName("album")
public class Album {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String normalizedName;
    private Long primaryArtistId;
    private String coverPath;
    private Integer releaseYear;
    private String description;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
