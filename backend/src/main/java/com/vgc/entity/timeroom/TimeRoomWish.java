package com.vgc.entity.timeroom;

import com.vgc.entity.User;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "time_room_wishes", indexes = {
    @Index(name = "idx_time_room_wishes_event_from", columnList = "event_id, from_user_id"),
    @Index(name = "idx_time_room_wishes_event_to", columnList = "event_id, to_user_id")
}, uniqueConstraints = {
    @UniqueConstraint(name = "uk_time_room_wishes_event_from_to", columnNames = {"event_id", "from_user_id", "to_user_id"})
})
public class TimeRoomWish {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "from_user_id", nullable = false)
    private User fromUser;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "to_user_id", nullable = false)
    private User toUser;

    @Column(name = "message", nullable = false, length = 200)
    private String message;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    /** AI 채점 상태 (NULL = 레거시, PENDING 과 동일 취급) */
    @Enumerated(EnumType.STRING)
    @Column(name = "ai_status", length = 20)
    private WishAiStatus aiStatus;

    /** LLM 판정 기반 가산점 (0~50) */
    @Column(name = "ai_bonus")
    private Integer aiBonus;

    /** 관리자 수동 가산점 (0~50), 있으면 ai_bonus 보다 우선 */
    @Column(name = "ai_override_bonus")
    private Integer aiOverrideBonus;

    /** LLM 판정 JSON (Verdict 형식) */
    @Column(name = "ai_detail", columnDefinition = "TEXT")
    private String aiDetail;

    /** 채점 시도 횟수 */
    @Column(name = "ai_attempts")
    private Integer aiAttempts;

    /** 채점 선점 시각 */
    @Column(name = "ai_claimed_at")
    private LocalDateTime aiClaimedAt;

    /** 채점 완료 시각 */
    @Column(name = "ai_graded_at")
    private LocalDateTime aiGradedAt;

    public TimeRoomWish() {}

    public TimeRoomWish(Long eventId, User fromUser, User toUser, String message, LocalDateTime createdAt) {
        this.eventId = eventId;
        this.fromUser = fromUser;
        this.toUser = toUser;
        this.message = message;
        this.createdAt = createdAt;
        this.readAt = null;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public User getFromUser() { return fromUser; }
    public void setFromUser(User fromUser) { this.fromUser = fromUser; }
    public User getToUser() { return toUser; }
    public void setToUser(User toUser) { this.toUser = toUser; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getReadAt() { return readAt; }
    public void setReadAt(LocalDateTime readAt) { this.readAt = readAt; }

    public WishAiStatus getAiStatus() { return aiStatus; }
    public void setAiStatus(WishAiStatus aiStatus) { this.aiStatus = aiStatus; }
    public Integer getAiBonus() { return aiBonus; }
    public void setAiBonus(Integer aiBonus) { this.aiBonus = aiBonus; }
    public Integer getAiOverrideBonus() { return aiOverrideBonus; }
    public void setAiOverrideBonus(Integer aiOverrideBonus) { this.aiOverrideBonus = aiOverrideBonus; }
    public String getAiDetail() { return aiDetail; }
    public void setAiDetail(String aiDetail) { this.aiDetail = aiDetail; }
    public Integer getAiAttempts() { return aiAttempts; }
    public void setAiAttempts(Integer aiAttempts) { this.aiAttempts = aiAttempts; }
    public LocalDateTime getAiClaimedAt() { return aiClaimedAt; }
    public void setAiClaimedAt(LocalDateTime aiClaimedAt) { this.aiClaimedAt = aiClaimedAt; }
    public LocalDateTime getAiGradedAt() { return aiGradedAt; }
    public void setAiGradedAt(LocalDateTime aiGradedAt) { this.aiGradedAt = aiGradedAt; }
}
