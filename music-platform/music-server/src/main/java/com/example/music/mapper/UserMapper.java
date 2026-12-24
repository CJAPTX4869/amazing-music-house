package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 用户 Mapper
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
    /** 显式清空生日；MyBatis-Plus updateById 默认忽略 null 字段 */
    @Update("UPDATE sys_user SET birthday = NULL WHERE id = #{userId} AND deleted = 0")
    int clearBirthday(@Param("userId") Long userId);
}
