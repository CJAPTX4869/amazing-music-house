package com.example.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.music.entity.AgentConversation;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface AgentConversationMapper extends BaseMapper<AgentConversation> {
    /** 自定义软删：全局 logic-delete-field 会让通用 updateById 忽略 deleted 赋值，必须走显式 UPDATE。 */
    @Update("UPDATE agent_conversation SET deleted = 1, updated_at = NOW() "
            + "WHERE id = #{id} AND user_id = #{userId} AND deleted = 0")
    int softDeleteOwned(@Param("id") Long id, @Param("userId") Long userId);
}
