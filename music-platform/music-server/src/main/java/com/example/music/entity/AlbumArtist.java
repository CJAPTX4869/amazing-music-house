package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 专辑 ↔ 歌手 多对多（一张专辑可多位艺人；album.primary_artist_id 只作主艺人/唯一键辅助）。 */
@Data
@TableName("album_artist")
public class AlbumArtist {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long albumId;
    private Long artistId;
    private String role;
    private Integer position;
}
