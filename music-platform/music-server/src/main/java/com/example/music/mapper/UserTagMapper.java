package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.UserTag;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface UserTagMapper extends BaseMapper<UserTag> {

    /** 当前有效的“我喜欢的音乐”关系（type=1）；权重最终来自行为日志的收集，不接受客户端传权重。 */
    @Select("SELECT p.user_id AS userId, ps.song_id AS songId " +
            "FROM playlist p JOIN playlist_song ps ON ps.playlist_id = p.id " +
            "WHERE p.type = 1 AND p.deleted = 0")
    List<Map<String, Object>> selectFavoritePairs();
}
