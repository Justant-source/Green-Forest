package com.vgc.entity.timeroom;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * 퀘스트 1위 확정 스냅샷 (이벤트·퀘스트당 1행). 확정 시점의 조정 후 1위를 기록하며,
 * 이후 1위가 바뀌면 stale 로 판정해 시상 확정을 막는다.
 */
@Entity
@Table(name = "time_room_quest_confirmations", uniqueConstraints = {
    @UniqueConstraint(name = "uk_trqc_event_quest", columnNames = {"event_id", "quest_key"})
})
public class TimeRoomQuestConfirmation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "quest_key", nullable = false, length = 50)
    private String questKey;

    /** 1위가 없으면 null. */
    @Column(name = "first_user_id")
    private Long firstUserId;

    @Column(name = "first_score")
    private Integer firstScore;

    @Column(name = "confirmed_by", nullable = false)
    private Long confirmedBy;

    @Column(name = "confirmed_at", nullable = false)
    private LocalDateTime confirmedAt;

    public TimeRoomQuestConfirmation() {}

    public TimeRoomQuestConfirmation(Long eventId, String questKey, Long firstUserId, Integer firstScore,
                                     Long confirmedBy, LocalDateTime confirmedAt) {
        this.eventId = eventId;
        this.questKey = questKey;
        this.firstUserId = firstUserId;
        this.firstScore = firstScore;
        this.confirmedBy = confirmedBy;
        this.confirmedAt = confirmedAt;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }

    public String getQuestKey() { return questKey; }
    public void setQuestKey(String questKey) { this.questKey = questKey; }

    public Long getFirstUserId() { return firstUserId; }
    public void setFirstUserId(Long firstUserId) { this.firstUserId = firstUserId; }

    public Integer getFirstScore() { return firstScore; }
    public void setFirstScore(Integer firstScore) { this.firstScore = firstScore; }

    public Long getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(Long confirmedBy) { this.confirmedBy = confirmedBy; }

    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(LocalDateTime confirmedAt) { this.confirmedAt = confirmedAt; }
}
