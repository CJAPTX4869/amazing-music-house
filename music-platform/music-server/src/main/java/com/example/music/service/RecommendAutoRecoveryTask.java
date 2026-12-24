package com.example.music.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 派生数据自动恢复：不替代正常的事件触发，只兜底“自动刷新失败/漏触发”。
 * - 每分钟：embed-batch 增量扫描；只对缺失或 hash 变化的歌调用 BGE，不会重复计费未变歌。
 * - 每5分钟：重算 user_tag；数据量小且幂等。
 * 标签仍不会自动生成；这里只维护由标签/行为派生的向量与画像。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecommendAutoRecoveryTask {

    private final RecommendEmbeddingService embeddingService;
    private final RecommendUserProfileService userProfileService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void recoverEmbeddings() {
        try {
            Map<String, Object> r = embeddingService.run(null);
            if (r.get("processed") instanceof Number n && n.intValue() > 0) {
                log.info("向量自动恢复：processed={} skipped={} failed={}",
                        r.get("processed"), r.get("skippedExisting"), r.get("failed"));
            }
        } catch (Exception e) {
            // 典型情况是人工保存正在同时计算同一个任务（409 锁）；下一分钟会再次尝试。
            log.debug("向量自动恢复跳过：{}", e.toString());
        }
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 30_000)
    public void recoverProfiles() {
        try {
            Map<String, Object> r = userProfileService.rebuild(null);
            if (!Boolean.TRUE.equals(r.get("busy"))) {
                log.debug("画像自动恢复：users={} rows={}", r.get("usersWritten"), r.get("rowsWritten"));
            }
        } catch (Exception e) {
            log.warn("画像自动恢复失败，下个周期重试：{}", e.toString());
        }
    }
}
