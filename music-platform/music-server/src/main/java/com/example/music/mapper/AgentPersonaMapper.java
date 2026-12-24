package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.AgentPersona;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface AgentPersonaMapper extends BaseMapper<AgentPersona> {
    @Update("UPDATE agent_persona SET is_active = 0, updated_at = NOW() WHERE user_id = #{userId} AND deleted = 0")
    int deactivateAllOwned(@Param("userId") Long userId);

    @Update("UPDATE agent_persona SET deleted = 1, is_active = 0, updated_at = NOW() "
            + "WHERE id = #{id} AND user_id = #{userId} AND deleted = 0")
    int softDeleteOwned(@Param("id") Long id, @Param("userId") Long userId);
}
