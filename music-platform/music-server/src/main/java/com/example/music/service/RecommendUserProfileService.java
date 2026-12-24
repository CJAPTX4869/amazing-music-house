package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.entity.BehaviorLog;
import com.example.music.entity.SongTag;
import com.example.music.entity.UserTag;
import com.example.music.mapper.BehaviorLogMapper;
import com.example.music.mapper.SongTagMapper;
import com.example.music.mapper.UserTagMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 阶段2 用户画像汇总：收藏（当前状态）+ behavior_log（行为）→ user_tag。
 *
 * 规则（初版可调）：
 * - 收藏一首歌好感度 +1.0；
 * - 每个完整播放/下载/取消收藏分别加/减行为分；同一 session 的 progress 只取 max ratio；
 *   progress >=0.7 +0.4，>=0.15 +0.15，<0.15 -0.15；play 一次 +0.05；complete +0.6；download +0.5；unfavorite -0.3；
 * - 每首歌的好感度乘 song_tag.weight 后按 dimension+tag 累加，再按用户内 maxAbs 归一到 [-1,1]。
 * - 不在此处决定推荐权重；这只是可解释的弱画像。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendUserProfileService {

    private final BehaviorLogMapper behaviorLogMapper;
    private final SongTagMapper songTagMapper;
    private final UserTagMapper userTagMapper;
    private final PlatformTransactionManager transactionManager;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public Map<String, Object> rebuild(Long onlyUserId) {
        if (!running.compareAndSet(false, true)) {
            return Map.of("busy", true, "message", "已有用户画像汇总任务运行中");
        }
        try {
            return rebuildInternal(onlyUserId);
        } finally {
            running.set(false);
        }
    }

    private Map<String, Object> rebuildInternal(Long onlyUserId) {
        // favorites: userId|songId -> 1.0
        Map<String, Double> affinity = new HashMap<>();
        Set<Long> users = new LinkedHashSet<>();
        for (Map<String, Object> pair : userTagMapper.selectFavoritePairs()) {
            Long uid = longVal(pair, "userId", "user_id");
            Long sid = longVal(pair, "songId", "song_id");
            if (uid == null || sid == null) continue;
            if (onlyUserId != null && !onlyUserId.equals(uid)) continue;
            users.add(uid);
            affinity.merge(uid + "|" + sid, 1.0, Double::sum);
        }

        // behavior_log：先用 session 聚合 progress，避免同一段播放的 cumulative progress 累加多次
        List<BehaviorLog> logs = behaviorLogMapper.selectList(new LambdaQueryWrapper<BehaviorLog>()
                .orderByAsc(BehaviorLog::getId));
        Map<String, Double> maxProgressBySession = new HashMap<>();
        for (BehaviorLog b : logs) {
            if (onlyUserId != null && !onlyUserId.equals(b.getUserId())) continue;
            if (b.getUserId() == null || b.getSongId() == null) continue;
            users.add(b.getUserId());
            String action = b.getAction() == null ? "" : b.getAction();
            if ("progress".equals(action)) {
                String sess = b.getSessionId() == null ? "event-" + b.getId() : b.getSessionId();
                String key = b.getUserId() + "|" + b.getSongId() + "|" + sess;
                maxProgressBySession.merge(key, b.getPlayedRatio() == null ? 0.0 : b.getPlayedRatio(), Math::max);
            }
        }
        for (Map.Entry<String, Double> en : maxProgressBySession.entrySet()) {
            double r = en.getValue();
            double w = r >= 0.7 ? 0.4 : r >= 0.15 ? 0.15 : -0.15;
            String us = en.getKey();
            affinity.merge(us, w, Double::sum);
        }
        for (BehaviorLog b : logs) {
            if (onlyUserId != null && !onlyUserId.equals(b.getUserId())) continue;
            if (b.getUserId() == null || b.getSongId() == null) continue;
            String action = b.getAction() == null ? "" : b.getAction();
            String key = b.getUserId() + "|" + b.getSongId();
            double w = switch (action) {
                case "play" -> 0.05;
                case "complete" -> 0.6;
                case "download" -> 0.5;
                case "unfavorite" -> -0.3;
                case "skip" -> -0.15;
                default -> 0.0; // favorite 通过 playlist 当前状态计，避免重复；progress 已按 session 计
            };
            if (w != 0.0) affinity.merge(key, w, Double::sum);
        }

        // song -> tags（一次读全量，后续小数据量足够）
        Map<Long, List<SongTag>> tagsBySong = new HashMap<>();
        for (SongTag t : songTagMapper.selectList(null)) {
            tagsBySong.computeIfAbsent(t.getSongId(), k -> new ArrayList<>()).add(t);
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        int usersWritten = 0, rowsWritten = 0;
        Map<String, Object> preview = new LinkedHashMap<>();
        for (Long uid : users) {
            Map<String, Double> sums = new HashMap<>();
            for (Map.Entry<String, Double> en : affinity.entrySet()) {
                String[] parts = en.getKey().split("\\|");
                if (parts.length != 2 || !String.valueOf(uid).equals(parts[0])) continue;
                long sid = Long.parseLong(parts[1]);
                double a = en.getValue();
                if (Math.abs(a) < 1e-9) continue;
                List<SongTag> sts = tagsBySong.get(sid);
                if (sts == null) continue;
                for (SongTag t : sts) {
                    if (t.getWeight() == null || t.getTag() == null || t.getDimension() == null) continue;
                    double contribution = a * t.getWeight().doubleValue();
                    sums.merge(t.getDimension() + "\u0000" + t.getTag(), contribution, Double::sum);
                }
            }
            double maxAbs = 0;
            for (double v : sums.values()) maxAbs = Math.max(maxAbs, Math.abs(v));
            List<UserTag> rows = new ArrayList<>();
            for (Map.Entry<String, Double> en : sums.entrySet()) {
                if (maxAbs <= 0 || Math.abs(en.getValue()) < 1e-9) continue;
                String[] p = en.getKey().split("\u0000", 2);
                UserTag row = new UserTag();
                row.setUserId(uid);
                row.setDimension(p[0]);
                row.setTag(p[1]);
                row.setWeight(Math.round((en.getValue() / maxAbs) * 10000.0) / 10000.0);
                rows.add(row);
            }
            rows.sort((a, b) -> Double.compare(Math.abs(b.getWeight()), Math.abs(a.getWeight())));
            tx.executeWithoutResult(status -> {
                userTagMapper.delete(new LambdaQueryWrapper<UserTag>().eq(UserTag::getUserId, uid));
                for (UserTag r : rows) userTagMapper.insert(r);
            });
            usersWritten++;
            rowsWritten += rows.size();
            if (preview.size() < 8 && !rows.isEmpty()) {
                preview.put(String.valueOf(uid), rows.subList(0, Math.min(10, rows.size())).stream()
                        .map(r -> r.getDimension() + "=" + r.getTag() + ":" + r.getWeight()).toList());
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("usersWritten", usersWritten);
        out.put("rowsWritten", rowsWritten);
        out.put("onlyUserId", onlyUserId);
        out.put("preview", preview);
        return out;
    }

    private static Long longVal(Map<String, Object> m, String... keys) {
        for (String k : keys) {
            Object v = m.get(k);
            if (v instanceof Number n) return n.longValue();
            if (v != null) {
                try { return Long.parseLong(v.toString()); } catch (Exception ignored) {}
            }
        }
        return null;
    }
}
