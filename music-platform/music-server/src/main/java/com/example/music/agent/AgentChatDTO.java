package com.example.music.agent;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 听歌端 AI 伴听文本会话请求。只带会话所需上下文，不信任客户端传入 userId。 */
@Data
public class AgentChatDTO {

    @NotBlank(message = "消息不能为空")
    @Size(max = 500, message = "消息不能超过500字")
    private String message;

    /** 会话ID；为空则新建会话。后端校验必须属于当前登录用户。 */
    private Long conversationId;
    private Long currentSongId;
    private String sceneMode;
    private List<@Valid Message> history;

    @Data
    public static class Message {
        @Pattern(regexp = "user|assistant", message = "role 必须是 user 或 assistant")
        private String role;
        @Size(max = 1000, message = "单条历史消息不能超过1000字")
        private String content;
    }
}
