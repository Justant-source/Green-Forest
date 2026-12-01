package com.vgc.entity;

import com.vgc.util.AppTime;
import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 관리자 쓰기 요청 및 AI 에이전트 요청 감사 로그.
 * 시각은 UTC 벽시계(DATETIME(6)). actorType 은 USER | AGENT 문자열로 저장한다 (ENUM 아님).
 */
@Entity
@Table(name = "admin_audit_log", indexes = {
    @Index(name = "idx_admin_audit_created", columnList = "created_at"),
    @Index(name = "idx_admin_audit_actor_type_created", columnList = "actor_type, created_at")
})
public class AdminAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false, columnDefinition = "DATETIME(6)")
    private LocalDateTime createdAt;

    @Column(name = "actor_email", length = 255)
    private String actorEmail;

    @Column(name = "actor_type", nullable = false, length = 10)
    private String actorType;

    @Column(name = "agent_key_id")
    private Long agentKeyId;

    @Column(name = "agent_key_name", length = 100)
    private String agentKeyName;

    @Column(name = "method", nullable = false, length = 10)
    private String method;

    @Column(name = "path", nullable = false, length = 500)
    private String path;

    @Column(name = "query", length = 1000)
    private String query;

    @Column(name = "status", nullable = false)
    private int status;

    @Column(name = "duration_ms", nullable = false)
    private int durationMs;

    @Column(name = "ip", length = 64)
    private String ip;

    protected AdminAuditLog() {}

    public AdminAuditLog(String actorEmail, String actorType, Long agentKeyId, String agentKeyName,
                         String method, String path, String query, int status, int durationMs, String ip) {
        this.actorEmail = actorEmail;
        this.actorType = actorType;
        this.agentKeyId = agentKeyId;
        this.agentKeyName = agentKeyName;
        this.method = method;
        this.path = path;
        this.query = query;
        this.status = status;
        this.durationMs = durationMs;
        this.ip = ip;
    }

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = AppTime.nowUtc();
    }

    public Long getId() { return id; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getActorEmail() { return actorEmail; }
    public String getActorType() { return actorType; }
    public Long getAgentKeyId() { return agentKeyId; }
    public String getAgentKeyName() { return agentKeyName; }
    public String getMethod() { return method; }
    public String getPath() { return path; }
    public String getQuery() { return query; }
    public int getStatus() { return status; }
    public int getDurationMs() { return durationMs; }
    public String getIp() { return ip; }
}
