package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.Song;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 歌曲 Mapper
 */
@Mapper
public interface SongMapper extends BaseMapper<Song> {

    /**
     * 按 MD5 查找歌曲（**含软删除行**）：上传撞 uk_md5 唯一约束时用于定位历史残骸
     */
    @Select("SELECT * FROM song WHERE file_md5 = #{md5} ORDER BY id DESC LIMIT 1")
    Song findByMd5IncludingDeleted(@Param("md5") String md5);

    /**
     * 物理删除（绕过 @TableLogic 软删除）：清理软删除的历史残骸行用
     */
    @Delete("DELETE FROM song WHERE id = #{id}")
    int hardDeleteById(@Param("id") Long id);

    /**
     * 下载计数 +1（原子更新，避免"读-改-写"并发丢失）
     */
    @Update("UPDATE song SET download_count = download_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementDownloadCount(@Param("id") Long id);

    /**
     * 播放计数 +1（原子更新）
     */
    @Update("UPDATE song SET play_count = play_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementPlayCount(@Param("id") Long id);

    /**
     * 累计下载量（管理端统计用）
     */
    @Select("SELECT IFNULL(SUM(download_count), 0) FROM song WHERE deleted = 0")
    Long sumDownloadCount();

    /**
     * 累计播放量（管理端统计用）
     */
    @Select("SELECT IFNULL(SUM(play_count), 0) FROM song WHERE deleted = 0")
    Long sumPlayCount();

    /** 按仍存活的评论行重算某首歌的评论数（管理员删用户等批量级联后使用）。 */
    @Update("UPDATE song SET comment_count = (SELECT COUNT(*) FROM song_comment c "
            + "WHERE c.song_id = #{songId} AND c.deleted = 0) WHERE id = #{songId}")
    int recountCommentCount(@Param("songId") Long songId);

    /** 按用户「我喜欢的音乐」歌单内仍存活的关联重算歌曲喜欢数。 */
    @Update("UPDATE song SET like_count = (SELECT COUNT(*) FROM playlist_song ps "
            + "JOIN playlist p ON p.id = ps.playlist_id "
            + "WHERE ps.song_id = #{songId} AND p.type = 1 AND p.deleted = 0) WHERE id = #{songId}")
    int recountLikeCount(@Param("songId") Long songId);

    /** 物理删除歌曲行（级联删除用；绕过 @TableLogic 逻辑删除） */
    @Delete("DELETE FROM song WHERE id = #{id}")
    int physicalDeleteById(@Param("id") Long id);

    /** 最火歌曲·播放量 TOP N（同播放量看评论数，再同看先创建的） */
    @Select("SELECT * FROM song WHERE deleted = 0 AND status = 1 " +
            "ORDER BY play_count DESC, comment_count DESC, id ASC LIMIT #{limit}")
    List<Song> selectTopByPlays(@Param("limit") int limit);

    /** 最火歌曲·评论数 TOP N（同评论数看播放量，再同看先创建的） */
    @Select("SELECT * FROM song WHERE deleted = 0 AND status = 1 " +
            "ORDER BY comment_count DESC, play_count DESC, id ASC LIMIT #{limit}")
    List<Song> selectTopByComments(@Param("limit") int limit);
}
