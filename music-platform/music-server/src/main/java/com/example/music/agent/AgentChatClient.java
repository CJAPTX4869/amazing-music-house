package com.example.music.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** AI 伴听 FastAPI /agent/chat 客户端。超时/非法 JSON 由调用方统一降级，不影响已有推荐接口。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentChatClient {

    private final ObjectMapper objectMapper;

    @Value("${RECOMMEND_AI_ENABLED:true}")
    private boolean enabled;

    @Value("${RECOMMEND_AI_URL:http://127.0.0.1:8090}")
    private String baseUrl;

    @Value("${AGENT_TIMEOUT_SECONDS:45}")
    private int timeoutSec;

    public boolean isEnabled() {
        return enabled;
    }

    public JsonNode chat(Map<String, Object> payload) throws Exception {
        return call("agent/chat", payload);
    }

    /** 异步长期记忆抽取；只返回候选记忆，最终校验/落库由 AgentMemoryService 负责。 */
    public JsonNode extractMemories(Map<String, Object> payload) throws Exception {
        return call("agent/memory/extract", payload);
    }

    private JsonNode call(String path, Map<String, Object> payload) throws Exception {
        if (!enabled) throw new IllegalStateException("recommend-ai disabled");
        String endpoint = baseUrl.endsWith("/") ? baseUrl + path : baseUrl + "/" + path;
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(timeoutSec))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("agent chat HTTP " + resp.statusCode() + ": " + shortText(resp.body(), 300));
        }
        JsonNode root = objectMapper.readTree(resp.body());
        log.info("AI伴听调用完成 path={} fallback={} model={} latencyMs={}", path,
                root.path("fallback").asBoolean(true), root.path("model").asText("unknown"), root.path("latency_ms").asInt(0));
        return root;
    }

    private static String shortText(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }
}
