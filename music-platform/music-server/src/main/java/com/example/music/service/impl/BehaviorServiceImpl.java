package com.example.music.service.impl;

import com.example.music.common.exception.BusinessException;
import com.example.music.dto.BehaviorEventDTO;
import com.example.music.entity.BehaviorLog;
import com.example.music.entity.Song;
import com.example.music.event.UserActivityEvent;
import com.example.music.mapper.BehaviorLogMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.service.BehaviorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 行为上报：白名单动作、歌曲存在性校验、服务端计算播放完成比例、eventId 幂等。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BehaviorServiceImpl implements BehaviorService {

    private static final int MAX_BATCH = 50;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> ACTIONS = Set.of(
            "play", "progress", "complete", "skip", "favorite", "unfavorite", "download"
    );

    private final BehaviorLogMapper behaviorLogMapper;
    private final SongMapper songMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public Map<String, Integer> report(List<BehaviorEventDTO> events, Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "请先登录后再上报行为");
        }
        if (events == null || events.isEmpty()) {
            throw new BusinessException(400, "events 不能为空");
        }
        if (events.size() > MAX_BATCH) {
            throw new BusinessException(400, "一次最多上报 " + MAX_BATCH + " 条行为");
        }

        int accepted = 0;
        int duplicates = 0;
        int ignored = 0;
        LocalDateTime now = LocalDateTime.now(ZONE);
        for (BehaviorEventDTO dto : events) {
            try {
                String action = normalizeAction(dto.getAction());
                if (!ACTIONS.contains(action)) {
                    ignored++;
                    continue;
                }
                Song song = dto.getSongId() == null ? null : songMapper.selectById(dto.getSongId());
                if (song == null) {
                    ignored++;
                    continue;
                }

                double total = dto.getTotalSeconds() != null && dto.getTotalSeconds() > 0
                        ? dto.getTotalSeconds()
                        : (song.getDuration() != null ? song.getDuration().doubleValue() : 0.0);
                double played = dto.getPlaySeconds() == null ? 0.0 : Math.max(0.0, dto.getPlaySeconds());
                if (total > 0) {
                    played = Math.min(played, total);
                }
                double ratio = total > 0 ? clamp(played / total) : 0.0;

                BehaviorLog log = new BehaviorLog();
                log.setEventId(dto.getEventId());
                log.setUserId(userId);
                log.setSongId(song.getId());
                log.setSessionId(trimToNull(dto.getSessionId(), 64));
                log.setScene(trimToNull(dto.getScene(), 32));
                log.setAction(action);
                log.setPlaySeconds(round3(played));
                log.setTotalSeconds(round3(total));
                log.setPlayedRatio(ratio);
                log.setAnchorSongId(dto.getAnchorSongId());
                log.setRequestId(trimToNull(dto.getRequestId(), 64));
                log.setClientTime(toClientTime(dto.getClientTime(), now));

                if (behaviorLogMapper.insertIgnore(log) > 0) {
                    accepted++;
                } else {
                    duplicates++;
                }
            } catch (RuntimeException ex) {
                // 单条异常不拖垮整批（例如歌曲在写入瞬间被删除），只计入 ignored。
                ignored++;
                log.warn("behavior event ignored: eventId={}, songId={}, err={}",
                        safe(dto.getEventId()), dto.getSongId(), ex.getMessage());
            }
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("received", events.size());
        result.put("accepted", accepted);
        result.put("duplicates", duplicates);
        result.put("ignored", ignored);
        if (accepted > 0) {
            // 行为入库后自动刷新用户画像；当前无外层事务时事件会立即触发，失败不影响上报结果。
            eventPublisher.publishEvent(new UserActivityEvent(userId));
        }
        return result;
    }

    private static String normalizeAction(String action) {
        if (action == null) {
            return "";
        }
        String a = action.trim().toLowerCase(Locale.ROOT);
        if ("fav".equals(a)) {
            return "favorite";
        }
        if ("unfav".equals(a)) {
            return "unfavorite";
        }
        return a;
    }

    private static double clamp(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    private static String trimToNull(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        String s = value.trim();
        if (s.isEmpty()) {
            return null;
        }
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private static LocalDateTime toClientTime(Long epochMs, LocalDateTime now) {
        if (epochMs == null || epochMs <= 0) {
            return null;
        }
        try {
            LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZONE);
            // 不信任未来时间；最多允许比服务端快 10 分钟
            return t.isAfter(now.plusMinutes(10)) ? now : t;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String safe(String s) {
        if (s == null) {
            return null;
        }
        String cleaned = s.replaceAll("[\\r\\n]", "_");
        return cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
    }
}
