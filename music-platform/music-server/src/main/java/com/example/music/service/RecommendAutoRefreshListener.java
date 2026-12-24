package com.example.music.service;

import com.example.music.dto.RecommendEmbeddingBatchDTO;
import com.example.music.event.RecommendTagsChangedEvent;
import com.example.music.event.UserActivityEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

/**
 * “尽量自动”链接：业务事务提交后再做派生数据刷新，失败只记录不回滚主业务。
 * 自动流程不调用 LLM 打标；song_tag 始终由用户手工维护（或管理端显式批量重标）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecommendAutoRefreshListener {

    private final RecommendEmbeddingService embeddingService;
    private final RecommendUserProfileService userProfileService;
    private final RecommendCacheService cacheService;

    /** 人工标签保存（事务）或批量打标完成后：自动重算受影响歌曲向量，再刷新用户画像。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onTagsChanged(RecommendTagsChangedEvent event) {
        if (event == null || event.songIds() == null || event.songIds().isEmpty()) return;
        // 标签/向量/画像变化后先让所有推荐缓存失效，避免旧缓存挡住新的派生数据。
        cacheService.invalidateAll();
        try {
            RecommendEmbeddingBatchDTO dto = new RecommendEmbeddingBatchDTO();
            dto.setSongIds(event.songIds());
            Map<String, Object> result = embeddingService.run(dto);
            log.info("标签变更自动刷新向量：songs={} result={}", event.songIds(), result);
        } catch (Exception e) {
            // 旧向量已在写标签事务中删除；这里失败不会有陈旧向量。下次自动补算/embed-batch 可重试。
            log.warn("标签变更自动刷新向量失败，songs={}，待重试：{}", event.songIds(), e.toString());
        }
        try {
            Map<String, Object> result = userProfileService.rebuild(null);
            log.info("标签变更自动刷新用户画像：{}", result.get("usersWritten"));
        } catch (Exception e) {
            log.warn("标签变更自动刷新用户画像失败，待 profile-batch 重试：{}", e.toString());
        }
    }

    /** 行为上报/收藏/取消收藏之后：自动更新该用户的 user_tag。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onUserActivity(UserActivityEvent event) {
        if (event == null || event.userId() == null) return;
        cacheService.invalidateUser(event.userId());
        try {
            Map<String, Object> result = userProfileService.rebuild(event.userId());
            log.debug("用户行为自动刷新画像：userId={} result={}", event.userId(), result.get("rowsWritten"));
        } catch (Exception e) {
            log.warn("用户行为自动刷新画像失败，userId={}，待重试：{}", event.userId(), e.toString());
        }
    }
}
