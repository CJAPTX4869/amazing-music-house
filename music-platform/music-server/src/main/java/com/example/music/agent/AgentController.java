package com.example.music.agent;

import com.example.music.common.response.Result;
import com.example.music.security.RequireLogin;
import com.example.music.security.UserContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** AI 伴听文本会话接口：登录用户可用；userId 只从 JWT 上下文取。 */
@RestController
@RequestMapping("/agent")
@RequireLogin
@RequiredArgsConstructor
public class AgentController {

    private final AgentCompanionService agentCompanionService;
    private final AgentSessionService agentSessionService;
    private final AgentMemoryService agentMemoryService;
    private final AgentPersonaService agentPersonaService;

    @PostMapping("/chat")
    public Result<Map<String, Object>> chat(@Valid @RequestBody AgentChatDTO dto) {
        return Result.success(agentCompanionService.chat(UserContext.getUserId(), dto));
    }

    @GetMapping("/conversations")
    public Result<Map<String, Object>> conversations() {
        return Result.success(agentSessionService.listConversations(UserContext.getUserId()));
    }

    @GetMapping("/conversations/{id}/messages")
    public Result<Map<String, Object>> messages(@PathVariable Long id) {
        return Result.success(agentSessionService.history(UserContext.getUserId(), id));
    }

    @DeleteMapping("/conversations/{id}")
    public Result<Map<String, Object>> deleteConversation(@PathVariable Long id) {
        agentSessionService.deleteConversation(UserContext.getUserId(), id);
        return Result.success(Map.of("deleted", true));
    }

    @GetMapping("/memories")
    public Result<Map<String, Object>> memories() {
        return Result.success(agentMemoryService.list(UserContext.getUserId()));
    }

    @PostMapping("/memories")
    public Result<Map<String, Object>> addMemory(@Valid @RequestBody AgentMemoryDTO dto) {
        return Result.success(agentMemoryService.create(UserContext.getUserId(), dto));
    }

    @PutMapping("/memories/{id}")
    public Result<Map<String, Object>> updateMemory(@PathVariable Long id, @Valid @RequestBody AgentMemoryDTO dto) {
        return Result.success(agentMemoryService.update(UserContext.getUserId(), id, dto));
    }

    @DeleteMapping("/memories/{id}")
    public Result<Map<String, Object>> deleteMemory(@PathVariable Long id) {
        agentMemoryService.delete(UserContext.getUserId(), id);
        return Result.success(Map.of("deleted", true));
    }

    @DeleteMapping("/memories")
    public Result<Map<String, Object>> clearMemories() {
        agentMemoryService.clear(UserContext.getUserId());
        return Result.success(Map.of("cleared", true));
    }

    @GetMapping("/personas")
    public Result<Map<String, Object>> personas() {
        return Result.success(agentPersonaService.list(UserContext.getUserId()));
    }

    @PostMapping("/personas")
    public Result<Map<String, Object>> addPersona(@Valid @RequestBody AgentPersonaDTO dto) {
        return Result.success(agentPersonaService.create(UserContext.getUserId(), dto));
    }

    @PutMapping("/personas/{id}")
    public Result<Map<String, Object>> updatePersona(@PathVariable Long id, @Valid @RequestBody AgentPersonaDTO dto) {
        return Result.success(agentPersonaService.update(UserContext.getUserId(), id, dto));
    }

    @PostMapping("/personas/{id}/activate")
    public Result<Map<String, Object>> activatePersona(@PathVariable Long id) {
        return Result.success(agentPersonaService.activate(UserContext.getUserId(), id));
    }

    @DeleteMapping("/personas/{id}")
    public Result<Map<String, Object>> deletePersona(@PathVariable Long id) {
        agentPersonaService.delete(UserContext.getUserId(), id);
        return Result.success(Map.of("deleted", true));
    }
}
