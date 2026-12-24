package com.example.music.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** 每日推荐的刷新边界：Asia/Shanghai 每天 06:00 开始新的一天。 */
public final class RecommendTimeUtils {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int DAILY_REFRESH_HOUR = 6;

    private RecommendTimeUtils() {}

    public static LocalDate dailyDate() {
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDate today = now.toLocalDate();
        return now.getHour() < DAILY_REFRESH_HOUR ? today.minusDays(1) : today;
    }

    public static LocalDateTime nextDailyRefresh() {
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDateTime six = now.toLocalDate().atTime(DAILY_REFRESH_HOUR, 0);
        return now.isBefore(six) ? six : six.plusDays(1);
    }
}
