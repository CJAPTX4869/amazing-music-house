package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 歌曲 ↔ 歌手 多对多（一首歌可多人合唱）。 */
@Data
@TableName("song_artist")
public class SongArtist {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long songId;
    private Long artistId;
    private String role;
    private Integer position;
}
