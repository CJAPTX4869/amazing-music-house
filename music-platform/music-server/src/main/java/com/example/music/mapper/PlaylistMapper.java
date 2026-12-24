package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.Playlist;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 歌单 Mapper
 */
public interface PlaylistMapper extends BaseMapper<Playlist> {

    /** 歌单播放一次（播放全部按钮，推荐歌单"高播放"排序用） */
    @Update("UPDATE playlist SET play_count = play_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementPlayCount(@Param("id") Long id);

    /** 按 playlist_collect 关系重算歌单被收藏数。 */
    @Update("UPDATE playlist SET collect_count = (SELECT COUNT(*) FROM playlist_collect "
            + "WHERE playlist_id = #{playlistId}) WHERE id = #{playlistId}")
    int recountCollectCount(@Param("playlistId") Long playlistId);
}
