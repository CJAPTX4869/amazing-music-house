package com.example.music.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.entity.AgentConversation;
import com.example.music.entity.AgentMessage;
import com.example.music.mapper.AgentConversationMapper;
import com.example.music.mapper.AgentMessageMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 伴侣会话/消息持久化。只按 userId 隔离；所有接口都先验证会话归属。
 * 未来 agent_memory / feedback 也按同一 user-owned 规则。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentSessionService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String DEFAULT_TITLE = "新的对话";

    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final ObjectMapper objectMapper;

    public AgentConversation ensureConversation(Long userId, AgentChatDTO dto) {
        if (dto.getConversationId() != null) {
            AgentConversation existing = getOwned(userId, dto.getConversationId());
            return existing;
        }
        AgentConversation conv = new AgentConversation();
        conv.setUserId(userId);
        conv.setTitle(autoTitle(dto.getMessage()));
        conv.setSceneMode(normalizeScene(dto.getSceneMode()));
        conv.setDeleted(0);
        conv.setCreatedAt(LocalDateTime.now(ZONE));
        conv.setUpdatedAt(LocalDateTime.now(ZONE));
        conversationMapper.insert(conv);
        return conv;
    }

    public AgentConversation getOwned(Long userId, Long conversationId) {
        if (conversationId == null) throw new BusinessException(400, "缺少会话ID");
        AgentConversation c = conversationMapper.selectById(conversationId);
        if (c == null || c.getDeleted() != null && c.getDeleted() != 0 || !userId.equals(c.getUserId())) {
            // 不区分“不存在”和“不属于你”，避免探测他人会话
            throw new BusinessException(404, "会话不存在");
        }
        return c;
    }

    /** 给 FastAPI 的最近上下文：只取该会话该用户最近几条（按时间正序返回）。 */
    public List<Map<String, Object>> recentMessagesForLlm(Long conversationId, Long userId, int limit) {
        List<AgentMessage> rows = messageMapper.selectList(new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, conversationId)
                .eq(AgentMessage::getUserId, userId)
                .orderByDesc(AgentMessage::getId)
                .last("LIMIT " + Math.max(0, Math.min(limit, 20))));
        List<AgentMessage> ordered = new ArrayList<>(rows);
        Collections.reverse(ordered);
        List<Map<String, Object>> out = new ArrayList<>();
        for (AgentMessage m : ordered) {
            if (m.getRole() == null || m.getContent() == null) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("role", m.getRole());
            x.put("content", m.getContent());
            out.add(x);
        }
        return out;
    }

    /** 兼容旧客户端：如果 DB 还没有该会话历史，用请求里带来的 history（只作为本次上下文，不落库）。 */
    public List<Map<String, Object>> historyFromDto(List<AgentChatDTO.Message> history) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (history == null) return out;
        for (AgentChatDTO.Message m : history) {
            if (m == null || m.getRole() == null || m.getContent() == null || m.getContent().isBlank()) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("role", m.getRole());
            x.put("content", m.getContent().trim());
            out.add(x);
        }
        return out;
    }

    @Transactional
    public AgentMessage saveUserMessage(Long conversationId, Long userId, String content) {
        AgentMessage m = new AgentMessage();
        m.setConversationId(conversationId);
        m.setUserId(userId);
        m.setRole("user");
        m.setContent(content);
        m.setCreatedAt(LocalDateTime.now(ZONE));
        messageMapper.insert(m);
        return m;
    }

    @Transactional
    public AgentMessage saveAssistantMessage(AgentConversation conv, Long userId, Map<String, Object> out) {
        AgentMessage m = new AgentMessage();
        m.setConversationId(conv.getId());
        m.setUserId(userId);
        m.setRole("assistant");
        m.setContent(String.valueOf(out.getOrDefault("reply", "")));
        m.setItemsJson(writeJson(out.get("items"), "[]"));
        m.setExternalJson(writeJson(out.get("externalMentions"), "[]"));
        m.setCitationsJson(writeJson(out.get("citations"), "[]"));
        m.setQuickRepliesJson(writeJson(out.get("quickReplies"), "[]"));
        m.setStateJson(writeJson(out.get("state"), null));
        Map<String, Object> meta = new LinkedHashMap<>();
        for (String key : List.of("engine", "model", "fallback", "latencyMs", "usage", "sceneMode", "sceneLabel")) {
            if (out.containsKey(key)) meta.put(key, out.get(key));
        }
        m.setMetaJson(writeJson(meta, "{}"));
        m.setCreatedAt(LocalDateTime.now(ZONE));
        messageMapper.insert(m);

        AgentConversation update = new AgentConversation();
        update.setId(conv.getId());
        update.setSceneMode(normalizeScene(String.valueOf(out.get("sceneMode"))));
        update.setLastMessageAt(LocalDateTime.now(ZONE));
        update.setUpdatedAt(LocalDateTime.now(ZONE));
        conversationMapper.updateById(update);
        conv.setLastMessageAt(update.getLastMessageAt());
        conv.setSceneMode(update.getSceneMode());
        return m;
    }

    public Map<String, Object> listConversations(Long userId) {
        List<AgentConversation> rows = conversationMapper.selectList(new LambdaQueryWrapper<AgentConversation>()
                .eq(AgentConversation::getUserId, userId).eq(AgentConversation::getDeleted, 0)
                .orderByDesc(AgentConversation::getLastMessageAt).orderByDesc(AgentConversation::getUpdatedAt));
        List<Map<String, Object>> out = new ArrayList<>();
        for (AgentConversation c : rows) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", c.getId());
            x.put("title", c.getTitle() == null ? DEFAULT_TITLE : c.getTitle());
            x.put("sceneMode", c.getSceneMode());
            x.put("lastMessageAt", c.getLastMessageAt());
            x.put("updatedAt", c.getUpdatedAt());
            x.put("createdAt", c.getCreatedAt());
            x.put("messageCount", messageMapper.selectCount(new LambdaQueryWrapper<AgentMessage>()
                    .eq(AgentMessage::getConversationId, c.getId()).eq(AgentMessage::getUserId, userId)));
            out.add(x);
        }
        return Map.of("conversations", out);
    }

    public Map<String, Object> history(Long userId, Long conversationId) {
        AgentConversation c = getOwned(userId, conversationId);
        List<AgentMessage> rows = messageMapper.selectList(new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, conversationId).eq(AgentMessage::getUserId, userId)
                .orderByAsc(AgentMessage::getId));
        List<Map<String, Object>> messages = new ArrayList<>();
        for (AgentMessage m : rows) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", m.getId());
            x.put("role", m.getRole());
            x.put("content", m.getContent());
            x.put("items", readJson(m.getItemsJson(), List.of()));
            x.put("quickReplies", readJson(m.getQuickRepliesJson(), List.of()));
            x.put("createdAt", m.getCreatedAt());
            Object meta = readJson(m.getMetaJson(), Map.of());
            if (meta instanceof Map<?, ?> mm) {
                x.put("fallback", mm.get("fallback"));
                x.put("engine", mm.get("engine"));
                x.put("model", mm.get("model"));
            }
            messages.add(x);
        }
        Map<String, Object> conv = new LinkedHashMap<>();
        conv.put("id", c.getId());
        conv.put("title", c.getTitle());
        conv.put("sceneMode", c.getSceneMode());
        conv.put("createdAt", c.getCreatedAt());
        conv.put("lastMessageAt", c.getLastMessageAt());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("conversation", conv);
        out.put("messages", messages);
        return out;
    }

    @Transactional
    public void deleteConversation(Long userId, Long conversationId) {
        getOwned(userId, conversationId);
        conversationMapper.softDeleteOwned(conversationId, userId);
    }

    private String autoTitle(String message) {
        if (message == null) return DEFAULT_TITLE;
        String text = message.strip();
        if (text.isEmpty()) return DEFAULT_TITLE;
        String first = text.split("\\R", 2)[0].trim();
        if (first.length() > 40) first = first.substring(0, 40);
        return first.isEmpty() ? DEFAULT_TITLE : first;
    }

    private String normalizeScene(String s) {
        if (s == null) return "general";
        s = s.trim().toLowerCase();
        return (s.equals("focus") || s.equals("energy") || s.equals("relax")) ? s : "general";
    }

    private String writeJson(Object value, String fallback) {
        if (value == null) return fallback;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("agent message json serialize failed: {}", e.toString());
            return fallback;
        }
    }

    private Object readJson(String text, Object fallback) {
        if (text == null || text.isBlank()) return fallback;
        try {
            return objectMapper.readValue(text, Object.class);
        } catch (Exception e) {
            log.debug("agent message json parse failed: {}", e.toString());
            return fallback;
        }
    }
}
