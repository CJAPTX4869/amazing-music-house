package com.example.music.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.entity.AgentPersona;
import com.example.music.mapper.AgentPersonaMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 每个普通用户独立的 AI 伴听角色设定；默认小奇自动创建。 */
@Service
@RequiredArgsConstructor
public class AgentPersonaService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String DEFAULT_NAME = "小奇";

    private final AgentPersonaMapper personaMapper;

    @Transactional
    public AgentPersona ensureActive(Long userId) {
        AgentPersona active = personaMapper.selectOne(new LambdaQueryWrapper<AgentPersona>()
                .eq(AgentPersona::getUserId, userId).eq(AgentPersona::getDeleted, 0)
                .eq(AgentPersona::getIsActive, 1).last("LIMIT 1"));
        if (active != null) return active;
        AgentPersona first = personaMapper.selectOne(new LambdaQueryWrapper<AgentPersona>()
                .eq(AgentPersona::getUserId, userId).eq(AgentPersona::getDeleted, 0)
                .orderByAsc(AgentPersona::getId).last("LIMIT 1"));
        if (first != null) {
            personaMapper.deactivateAllOwned(userId);
            AgentPersona upd = new AgentPersona();
            upd.setId(first.getId());
            upd.setIsActive(1);
            upd.setUpdatedAt(LocalDateTime.now(ZONE));
            personaMapper.updateById(upd);
            first.setIsActive(1);
            return first;
        }
        AgentPersona p = new AgentPersona();
        p.setUserId(userId);
        p.setName(DEFAULT_NAME);
        p.setPersonality("温柔、耐心、懂音乐的陪伴者");
        p.setSpeakingStyle("自然口语化、简洁有陪伴感，不卖萌过度、不说教；推荐时说明基于真实标签或来源");
        p.setBackground("奇妙音乐屋的 AI 伴听小奇，陪用户找歌、听歌、聊音乐");
        p.setExamplePhrases("要不要先试试这几首？");
        p.setVoiceProvider("deepseek");
        p.setVoiceId("stella");
        p.setIsActive(1);
        p.setDeleted(0);
        p.setCreatedAt(LocalDateTime.now(ZONE));
        p.setUpdatedAt(LocalDateTime.now(ZONE));
        personaMapper.insert(p);
        return p;
    }

    public Map<String, Object> list(Long userId) {
        AgentPersona active = ensureActive(userId);
        List<AgentPersona> rows = personaMapper.selectList(new LambdaQueryWrapper<AgentPersona>()
                .eq(AgentPersona::getUserId, userId).eq(AgentPersona::getDeleted, 0).orderByAsc(AgentPersona::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (AgentPersona p : rows) out.add(view(p));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("activeId", active.getId());
        result.put("personas", out);
        return result;
    }

    public Map<String, Object> create(Long userId, AgentPersonaDTO dto) {
        ensureActive(userId);
        AgentPersona p = new AgentPersona();
        p.setUserId(userId);
        apply(p, dto);
        p.setIsActive(0);
        p.setDeleted(0);
        p.setCreatedAt(LocalDateTime.now(ZONE));
        p.setUpdatedAt(LocalDateTime.now(ZONE));
        personaMapper.insert(p);
        return view(p);
    }

    public Map<String, Object> update(Long userId, Long id, AgentPersonaDTO dto) {
        AgentPersona p = getOwned(userId, id);
        apply(p, dto);
        p.setUpdatedAt(LocalDateTime.now(ZONE));
        personaMapper.updateById(p);
        return view(p);
    }

    @Transactional
    public Map<String, Object> activate(Long userId, Long id) {
        AgentPersona p = getOwned(userId, id);
        personaMapper.deactivateAllOwned(userId);
        AgentPersona upd = new AgentPersona();
        upd.setId(p.getId());
        upd.setIsActive(1);
        upd.setUpdatedAt(LocalDateTime.now(ZONE));
        personaMapper.updateById(upd);
        p.setIsActive(1);
        return view(p);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        AgentPersona p = getOwned(userId, id);
        Long count = personaMapper.selectCount(new LambdaQueryWrapper<AgentPersona>()
                .eq(AgentPersona::getUserId, userId).eq(AgentPersona::getDeleted, 0));
        if (count != null && count <= 1) throw new BusinessException(400, "至少保留一个角色");
        personaMapper.softDeleteOwned(id, userId);
        if (Integer.valueOf(1).equals(p.getIsActive())) ensureActive(userId);
    }

    /** 传给 FastAPI 的角色描述（只影响表达；安全/候选规则仍在 system prompt 的不变部分）。 */
    public Map<String, Object> activePersonaForPrompt(Long userId) {
        AgentPersona p = ensureActive(userId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.getName());
        m.put("personality", p.getPersonality());
        m.put("speaking_style", p.getSpeakingStyle());
        m.put("background", p.getBackground());
        m.put("example_phrases", p.getExamplePhrases());
        return m;
    }

    private void apply(AgentPersona p, AgentPersonaDTO dto) {
        p.setName(dto.getName().trim());
        p.setPersonality(trimOrNull(dto.getPersonality()));
        p.setSpeakingStyle(trimOrNull(dto.getSpeakingStyle()));
        p.setBackground(trimOrNull(dto.getBackground()));
        p.setExamplePhrases(trimOrNull(dto.getExamplePhrases()));
        p.setVoiceProvider(trimOrNull(dto.getVoiceProvider()));
        p.setVoiceId(trimOrNull(dto.getVoiceId()));
        p.setVoiceSpeed(dto.getVoiceSpeed());
        p.setVoicePitch(dto.getVoicePitch());
    }

    private AgentPersona getOwned(Long userId, Long id) {
        AgentPersona p = personaMapper.selectById(id);
        if (p == null || p.getDeleted() != null && p.getDeleted() != 0 || !userId.equals(p.getUserId())) {
            throw new BusinessException(404, "角色不存在");
        }
        return p;
    }

    private Map<String, Object> view(AgentPersona p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("name", p.getName());
        m.put("personality", p.getPersonality());
        m.put("speakingStyle", p.getSpeakingStyle());
        m.put("background", p.getBackground());
        m.put("examplePhrases", p.getExamplePhrases());
        m.put("voiceProvider", p.getVoiceProvider());
        m.put("voiceId", p.getVoiceId());
        m.put("voiceSpeed", p.getVoiceSpeed());
        m.put("voicePitch", p.getVoicePitch());
        m.put("isActive", Integer.valueOf(1).equals(p.getIsActive()));
        m.put("avatarUrl", null);
        m.put("createdAt", p.getCreatedAt());
        m.put("updatedAt", p.getUpdatedAt());
        return m;
    }

    private static String trimOrNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
