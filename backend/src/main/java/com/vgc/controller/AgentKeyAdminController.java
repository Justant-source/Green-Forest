package com.vgc.controller;

import com.vgc.dto.agent.AgentKeyCreateRequest;
import com.vgc.dto.agent.AgentKeyCreatedResponse;
import com.vgc.dto.agent.AgentKeyResponse;
import com.vgc.entity.AgentApiKey;
import com.vgc.security.AgentKeyFilter;
import com.vgc.service.AgentKeyService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * 에이전트 API 키 관리. 사람(ADMIN JWT)만 호출할 수 있다.
 * 에이전트 키로 들어온 요청은 허용 목록에서도 막히지만, 여기서도 한 번 더 거부한다(이중 방어).
 */
@RestController
@RequestMapping("/api/admin/agent-keys")
public class AgentKeyAdminController {

    static final String DEFAULT_AGENT_EMAIL = "pickle-agent";

    private final AgentKeyService agentKeyService;

    public AgentKeyAdminController(AgentKeyService agentKeyService) {
        this.agentKeyService = agentKeyService;
    }

    @PostMapping
    public ResponseEntity<AgentKeyCreatedResponse> create(@RequestBody AgentKeyCreateRequest body,
                                                          HttpServletRequest request) {
        rejectAgentCaller(request);
        String email = (body.userEmail() == null || body.userEmail().isBlank())
                ? DEFAULT_AGENT_EMAIL
                : body.userEmail().trim();
        AgentKeyService.Issued issued = agentKeyService.issue(body.name(), email, body.expiresInDays());
        AgentApiKey k = issued.key();
        return ResponseEntity.ok(new AgentKeyCreatedResponse(
                k.getId(), k.getName(), k.getKeyPrefix(), issued.plaintextKey(), k.getExpiresAt()));
    }

    @GetMapping
    public List<AgentKeyResponse> list(HttpServletRequest request) {
        rejectAgentCaller(request);
        return agentKeyService.list().stream().map(AgentKeyResponse::from).toList();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@PathVariable Long id, HttpServletRequest request) {
        rejectAgentCaller(request);
        agentKeyService.revoke(id);
        return ResponseEntity.noContent().build();
    }

    private static void rejectAgentCaller(HttpServletRequest request) {
        if (request.getAttribute(AgentKeyFilter.ATTR_KEY_ID) != null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "에이전트 키로는 에이전트 키를 관리할 수 없습니다");
        }
    }
}
