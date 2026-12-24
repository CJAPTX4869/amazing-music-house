package com.example.music.event;

import java.util.List;

/**
 * 推荐标签已变化（人工保存或 LLM 批量重打标）。
 * 监听器在事务提交后重算向量与用户画像；回滚时不会触发。
 */
public record RecommendTagsChangedEvent(List<Long> songIds) {
}
