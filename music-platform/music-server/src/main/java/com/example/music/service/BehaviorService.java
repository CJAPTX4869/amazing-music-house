package com.example.music.service;

import com.example.music.dto.BehaviorEventDTO;

import java.util.List;
import java.util.Map;

/**
 * 推荐行为上报服务。
 */
public interface BehaviorService {

    /**
     * 批量写入行为事件。只返回处理统计，不回显任何客户端传入的用户身份。
     * data = {received, accepted, duplicates, ignored}
     */
    Map<String, Integer> report(List<BehaviorEventDTO> events, Long userId);
}
