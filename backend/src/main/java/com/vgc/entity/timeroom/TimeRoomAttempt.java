package com.vgc.entity.timeroom;

import com.vgc.entity.User;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "time_room_attempts", indexes = {
    @Index(name = "idx_time_room_attempts_event_user", columnList = "event_id, user_id"),
    @Index(name = "idx_time_room_attempts_quest", columnList = "quest_key"),
    @Index(name = "idx_time_room_attempts_started_at", columnList = "started_at")
})
public class TimeRoomAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "quest_key", nullable = false, length = 50)
    private String questKey;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;

    @Column(name = "cost_drops", nullable = false)
    private int costDrops;

    @Column(name = "start_payload", columnDefinition = "TEXT")
    private String startPayload;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    @Column(name = "score")
    private Integer score;

    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    // 부정 사용 사후 조사용 요청 출처 (2026-12-01, 모두 nullable)
    @Column(name = "start_ip", length = 64)
    private String startIp;

    @Column(name = "start_user_agent", length = 300)
    private String startUserAgent;

    @Column(name = "submit_ip", length = 64)
    private String submitIp;

    @Column(name = "submit_user_agent", length = 300)
    private String submitUserAgent;

    public TimeRoomAttempt() {}

    public TimeRoomAttempt(Long eventId, User user, String questKey, int attemptNo,
                          int costDrops, String startPayload, LocalDateTime startedAt) {
        this.eventId = eventId;
        this.user = user;
        this.questKey = questKey;
        this.attemptNo = attemptNo;
        this.costDrops = costDrops;
        this.startPayload = startPayload;
        this.startedAt = startedAt;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getQuestKey() { return questKey; }
    public void setQuestKey(String questKey) { this.questKey = questKey; }
    public int getAttemptNo() { return attemptNo; }
    public void setAttemptNo(int attemptNo) { this.attemptNo = attemptNo; }
    public int getCostDrops() { return costDrops; }
    public void setCostDrops(int costDrops) { this.costDrops = costDrops; }
    public String getStartPayload() { return startPayload; }
    public void setStartPayload(String startPayload) { this.startPayload = startPayload; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public Integer getScore() { return score; }
    public void setScore(Integer score) { this.score = score; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getStartIp() { return startIp; }
    public void setStartIp(String startIp) { this.startIp = startIp; }
    public String getStartUserAgent() { return startUserAgent; }
    public void setStartUserAgent(String startUserAgent) { this.startUserAgent = startUserAgent; }
    public String getSubmitIp() { return submitIp; }
    public void setSubmitIp(String submitIp) { this.submitIp = submitIp; }
    public String getSubmitUserAgent() { return submitUserAgent; }
    public void setSubmitUserAgent(String submitUserAgent) { this.submitUserAgent = submitUserAgent; }
}
