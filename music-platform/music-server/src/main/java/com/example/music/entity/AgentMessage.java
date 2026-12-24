package com.example.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** AI 伴侣消息（保存展示所需的本地候选/外部提及/引用/快捷追问/元信息）。 */
@Data
@TableName("agent_message")
public class AgentMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long conversationId;
    private Long userId;
    private String role;
    private String content;
    private String itemsJson;
    private String externalJson;
    private String citationsJson;
    private String quickRepliesJson;
    private String stateJson;
    private String metaJson;
    private LocalDateTime createdAt;
}
