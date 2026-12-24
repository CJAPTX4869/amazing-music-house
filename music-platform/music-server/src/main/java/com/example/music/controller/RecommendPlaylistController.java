package com.example.music.controller;

import com.example.music.common.response.Result;
import com.example.music.security.RequireLogin;
import com.example.music.security.UserContext;
import com.example.music.service.RecommendPlaylistService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 推荐歌单页：今日为你定制 + 系统主题歌单卡片。只读、不写播放器/用户歌单。 */
@RestController
@RequiredArgsConstructor
@RequireLogin
public class RecommendPlaylistController {

    private final RecommendPlaylistService recommendPlaylistService;

    @GetMapping("/recommend/playlists")
    public Result<Map<String, Object>> playlists() {
        return Result.success(recommendPlaylistService.forUser(UserContext.getUserId()));
    }
}
