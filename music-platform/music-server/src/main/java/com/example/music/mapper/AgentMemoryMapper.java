package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.AgentMemory;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface AgentMemoryMapper extends BaseMapper<AgentMemory> {
    @Update("UPDATE agent_memory SET deleted = 1, updated_at = NOW() "
            + "WHERE id = #{id} AND user_id = #{userId} AND deleted = 0")
    int softDeleteOwned(@Param("id") Long id, @Param("userId") Long userId);

    @Update("UPDATE agent_memory SET deleted = 1, updated_at = NOW() WHERE user_id = #{userId} AND deleted = 0")
    int softDeleteAllOwned(@Param("userId") Long userId);
}
