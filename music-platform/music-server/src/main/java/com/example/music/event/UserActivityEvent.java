package com.example.music.event;

/**
 * 用户收藏/取消收藏/行为上报后刷新其 user_tag 画像。
 */
public record UserActivityEvent(Long userId) {
}
