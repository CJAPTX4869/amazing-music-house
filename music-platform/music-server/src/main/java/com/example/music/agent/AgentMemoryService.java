package com.example.music.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.entity.AgentMemory;
import com.example.music.mapper.AgentMemoryMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 音乐长期记忆 CRUD + prompt 召回。无写库的自动抽取尚未接入；先让用户手动可管理。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentMemoryService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> KINDS = Set.of("preference", "scene", "artist", "dislike", "routine");

    private final AgentMemoryMapper memoryMapper;

    public Map<String, Object> list(Long userId) {
        List<AgentMemory> rows = memoryMapper.selectList(new LambdaQueryWrapper<AgentMemory>()
                .eq(AgentMemory::getUserId, userId).eq(AgentMemory::getDeleted, 0)
                .orderByDesc(AgentMemory::getImportance).orderByDesc(AgentMemory::getUpdatedAt));
        List<Map<String, Object>> out = new ArrayList<>();
        for (AgentMemory m : rows) out.add(view(m));
        return Map.of("memories", out);
    }

    public Map<String, Object> create(Long userId, AgentMemoryDTO dto) {
        AgentMemory m = new AgentMemory();
        m.setUserId(userId);
        m.setKind(normalizeKind(dto.getKind()));
        m.setContent(dto.getContent().trim());
        m.setImportance(normalizeImportance(dto.getImportance()));
        m.setDeleted(0);
        m.setCreatedAt(LocalDateTime.now(ZONE));
        m.setUpdatedAt(LocalDateTime.now(ZONE));
        memoryMapper.insert(m);
        return view(m);
    }

    public Map<String, Object> update(Long userId, Long id, AgentMemoryDTO dto) {
        AgentMemory old = getOwned(userId, id);
        old.setKind(normalizeKind(dto.getKind()));
        old.setContent(dto.getContent().trim());
        old.setImportance(normalizeImportance(dto.getImportance()));
        old.setUpdatedAt(LocalDateTime.now(ZONE));
        memoryMapper.updateById(old);
        return view(old);
    }

    public void delete(Long userId, Long id) {
        getOwned(userId, id);
        memoryMapper.softDeleteOwned(id, userId);
    }

    public void clear(Long userId) {
        memoryMapper.softDeleteAllOwned(userId);
    }

    /** 后台抽取结果落库：去重、限长、限制总条数；不信任模型输出，不自动记敏感内容。 */
    public boolean addExtracted(Long userId, Long sourceMessageId, String kind, String content,
                                double importance, int maxMemories) {
        if (content == null) return false;
        String text = content.trim();
        if (text.length() < 2 || text.length() > 180) return false;
        String k;
        try { k = normalizeKind(kind); } catch (Exception e) { return false; }
        Long count = memoryMapper.selectCount(new LambdaQueryWrapper<AgentMemory>()
                .eq(AgentMemory::getUserId, userId).eq(AgentMemory::getDeleted, 0));
        if (count != null && count >= Math.max(1, maxMemories)) return false;
        Long dup = memoryMapper.selectCount(new LambdaQueryWrapper<AgentMemory>()
                .eq(AgentMemory::getUserId, userId).eq(AgentMemory::getDeleted, 0)
                .eq(AgentMemory::getContent, text));
        if (dup != null && dup > 0) return false;
        AgentMemory m = new AgentMemory();
        m.setUserId(userId);
        m.setKind(k);
        m.setContent(text);
        m.setImportance(normalizeImportance(BigDecimal.valueOf(importance)));
        m.setSourceMessageId(sourceMessageId);
        m.setDeleted(0);
        m.setCreatedAt(LocalDateTime.now(ZONE));
        m.setUpdatedAt(LocalDateTime.now(ZONE));
        memoryMapper.insert(m);
        return true;
    }

    /** 用于给 Agent 的长期记忆：取少量高重要度/最近更新的，不让 prompt 无限增长。 */
    public List<String> promptMemories(Long userId, int limit) {
        List<AgentMemory> rows = memoryMapper.selectList(new LambdaQueryWrapper<AgentMemory>()
                .eq(AgentMemory::getUserId, userId).eq(AgentMemory::getDeleted, 0)
                .orderByDesc(AgentMemory::getImportance).orderByDesc(AgentMemory::getUpdatedAt)
                .last("LIMIT " + Math.max(0, Math.min(limit, 20))));
        List<String> out = new ArrayList<>();
        for (AgentMemory m : rows) {
            if (m.getContent() != null && !m.getContent().isBlank()) out.add(m.getKind() + ": " + m.getContent());
        }
        return out;
    }

    private AgentMemory getOwned(Long userId, Long id) {
        AgentMemory m = memoryMapper.selectById(id);
        if (m == null || m.getDeleted() != null && m.getDeleted() != 0 || !userId.equals(m.getUserId())) {
            throw new BusinessException(404, "记忆不存在");
        }
        return m;
    }

    private Map<String, Object> view(AgentMemory m) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", m.getId());
        x.put("kind", m.getKind());
        x.put("content", m.getContent());
        x.put("importance", m.getImportance());
        x.put("sourceMessageId", m.getSourceMessageId());
        x.put("createdAt", m.getCreatedAt());
        x.put("updatedAt", m.getUpdatedAt());
        return x;
    }

    private String normalizeKind(String kind) {
        if (kind == null || kind.isBlank()) return "preference";
        String k = kind.trim().toLowerCase();
        if (!KINDS.contains(k)) throw new BusinessException(400, "不支持的记忆类型");
        return k;
    }

    private BigDecimal normalizeImportance(BigDecimal value) {
        BigDecimal v = value == null ? new BigDecimal("0.50") : value;
        if (v.compareTo(BigDecimal.ZERO) < 0) v = BigDecimal.ZERO;
        if (v.compareTo(BigDecimal.ONE) > 0) v = BigDecimal.ONE;
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
