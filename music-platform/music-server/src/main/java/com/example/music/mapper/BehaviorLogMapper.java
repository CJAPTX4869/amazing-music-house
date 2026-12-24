package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.BehaviorLog;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/**
 * 推荐行为日志 Mapper。
 */
@Mapper
public interface BehaviorLogMapper extends BaseMapper<BehaviorLog> {

    /**
     * 用唯一键 event_id 做幂等插入：重复事件返回 0，不抛异常、不中断批量。
     * 返回 1 表示本次真正写入。
     */
    @Insert("INSERT IGNORE INTO behavior_log " +
            "(event_id, user_id, song_id, session_id, scene, action, play_seconds, total_seconds, " +
            " played_ratio, anchor_song_id, request_id, client_time) " +
            "VALUES (#{eventId}, #{userId}, #{songId}, #{sessionId}, #{scene}, #{action}, " +
            " #{playSeconds}, #{totalSeconds}, #{playedRatio}, #{anchorSongId}, #{requestId}, #{clientTime})")
    int insertIgnore(BehaviorLog log);
}
