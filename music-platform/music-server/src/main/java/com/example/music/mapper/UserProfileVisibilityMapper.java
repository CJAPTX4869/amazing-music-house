package com.example.music.mapper;

import com.example.music.entity.UserProfileVisibility;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface UserProfileVisibilityMapper {

    @Select("SELECT user_id AS userId, field_code AS fieldCode, visibility, updated_at AS updatedAt "
            + "FROM user_profile_visibility WHERE user_id = #{userId}")
    List<UserProfileVisibility> selectByUserId(@Param("userId") Long userId);

    @Insert("INSERT INTO user_profile_visibility(user_id, field_code, visibility) "
            + "VALUES(#{userId}, #{fieldCode}, #{visibility}) "
            + "ON DUPLICATE KEY UPDATE visibility = VALUES(visibility)")
    int upsert(@Param("userId") Long userId,
               @Param("fieldCode") String fieldCode,
               @Param("visibility") Integer visibility);
}
