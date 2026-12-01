package com.vgc.controller;

import com.vgc.entity.AdminAuditLog;
import com.vgc.service.AdminAuditService;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 관리자 감사 로그 조회. /api/admin/** 는 SecurityConfig 에서 ADMIN 전용. */
@RestController
@RequestMapping("/api/admin/audit-logs")
public class AdminAuditController {

    private final AdminAuditService auditService;

    public AdminAuditController(AdminAuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * actorType: USER | AGENT (생략 가능). actor: 관리자 이메일 정확히 일치 (생략 가능).
     * from/to: UTC 벽시계 ISO date-time (예: 2026-12-01T00:00:00). from 포함, to 제외.
     */
    @GetMapping
    public AuditLogPageResponse search(@RequestParam(required = false) String actorType,
                                       @RequestParam(required = false) String actor,
                                       @RequestParam(required = false)
                                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
                                       @RequestParam(required = false)
                                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "50") int size) {
        if (actorType != null && !actorType.isBlank()
                && !AdminAuditService.ACTOR_USER.equals(actorType)
                && !AdminAuditService.ACTOR_AGENT.equals(actorType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "actorType 은 USER 또는 AGENT 여야 합니다.");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from 은 to 보다 앞이어야 합니다.");
        }
        var result = auditService.search(actorType, actor, from, to, page, size);
        return new AuditLogPageResponse(
                result.getContent().stream().map(AuditLogResponse::from).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages());
    }

    public record AuditLogResponse(Long id, LocalDateTime createdAt, String actorEmail, String actorType,
                                   Long agentKeyId, String agentKeyName, String method, String path,
                                   String query, int status, int durationMs, String ip) {
        static AuditLogResponse from(AdminAuditLog a) {
            return new AuditLogResponse(a.getId(), a.getCreatedAt(), a.getActorEmail(), a.getActorType(),
                    a.getAgentKeyId(), a.getAgentKeyName(), a.getMethod(), a.getPath(),
                    a.getQuery(), a.getStatus(), a.getDurationMs(), a.getIp());
        }
    }

    public record AuditLogPageResponse(List<AuditLogResponse> content, int page, int size,
                                       long totalElements, int totalPages) {}
}
