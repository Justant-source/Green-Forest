package com.vgc.entity.timeroom;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * 부정 의심 검토로 제외된 기록. attemptId가 있으면 시도 단위, 없으면 사용자 단위(TERRITORY).
 * revoked_at 이 null 인 행만 활성. 삭제하지 않고 취소 이력을 남긴다.
 */
@Entity
@Table(name = "time_room_exclusions", indexes = {
    @Index(name = "idx_tre_event_quest", columnList = "event_id, quest_key")
})
public class TimeRoomExclusion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "quest_key", nullable = false, length = 50)
    private String questKey;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** NULL = 사용자 단위 제외 (TERRITORY). */
    @Column(name = "attempt_id")
    private Long attemptId;

    @Column(nullable = false, length = 300)
    private String reason;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "revoked_by")
    private Long revokedBy;

    public TimeRoomExclusion() {}

    public TimeRoomExclusion(Long eventId, String questKey, Long userId, Long attemptId,
                             String reason, Long createdBy, LocalDateTime createdAt) {
        this.eventId = eventId;
        this.questKey = questKey;
        this.userId = userId;
        this.attemptId = attemptId;
        this.reason = reason;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }

    public String getQuestKey() { return questKey; }
    public void setQuestKey(String questKey) { this.questKey = questKey; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getAttemptId() { return attemptId; }
    public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getRevokedAt() { return revokedAt; }
    public void setRevokedAt(LocalDateTime revokedAt) { this.revokedAt = revokedAt; }

    public Long getRevokedBy() { return revokedBy; }
    public void setRevokedBy(Long revokedBy) { this.revokedBy = revokedBy; }

    public boolean isActive() { return revokedAt == null; }
}
