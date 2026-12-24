package com.example.music.controller;

import com.example.music.common.response.Result;
import com.example.music.security.RequireLogin;
import com.example.music.service.SemanticSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * AI 能力端点（Spring AI 1.1.x GA + SiliconFlow）。
 * 全部需要登录（默认被 JWT 拦截器覆盖，无 @PublicApi）。
 */
@RestController
@RequestMapping("/ai")
@RequireLogin
@RequiredArgsConstructor
public class AiController {

    private final SemanticSearchService semanticSearchService;

    /** AI 状态：configured=是否配置了密钥，indexed/building=索引状态 */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.success(semanticSearchService.status());
    }

    /**
     * 语义搜歌：自然语言找歌。
     * 示例：/api/ai/semantic-search?q=深夜写代码听的日系纯音乐&limit=10
     * 索引首次构建约 1 分钟（后台进行，期间返回空列表 + /ai/status 里 building=true）。
     */
    @GetMapping("/semantic-search")
    public Result<List<Map<String, Object>>> semanticSearch(
            @RequestParam String q,
            @RequestParam(defaultValue = "10") int limit) {
        return Result.success(semanticSearchService.search(q, Math.min(Math.max(limit, 1), 50)));
    }
}
