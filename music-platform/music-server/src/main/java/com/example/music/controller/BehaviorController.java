package com.example.music.controller;

import com.example.music.common.response.Result;
import com.example.music.dto.BehaviorReportDTO;
import com.example.music.security.RequireLogin;
import com.example.music.security.UserContext;
import com.example.music.service.BehaviorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 推荐行为上报。只接受登录用户，userId 取自 JWT 登录上下文，不信任请求体。
 */
@RestController
@RequiredArgsConstructor
@RequireLogin
public class BehaviorController {

    private final BehaviorService behaviorService;

    @PostMapping("/behavior/report")
    public Result<Map<String, Integer>> report(@Valid @RequestBody BehaviorReportDTO dto) {
        return Result.success(behaviorService.report(dto.getEvents(), UserContext.getUserId()));
    }
}
