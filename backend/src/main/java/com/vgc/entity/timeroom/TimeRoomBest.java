package com.vgc.entity.timeroom;

import com.vgc.entity.User;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "time_room_bests", indexes = {
    @Index(name = "idx_time_room_bests_event_user", columnList = "event_id, user_id"),
    @Index(name = "idx_time_room_bests_quest", columnList = "quest_key"),
    @Index(name = "idx_time_room_bests_score", columnList = "best_score DESC"),
    @Index(name = "idx_time_room_bests_achieved_at", columnList = "achieved_at")
}, uniqueConstraints = {
    @UniqueConstraint(name = "uk_time_room_bests_event_user_quest",
                     columnNames = {"event_id", "user_id", "quest_key"})
})
public class TimeRoomBest {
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

    @Column(name = "best_score", nullable = false)
    private int bestScore;

    @Column(name = "achieved_at", nullable = false)
    private LocalDateTime achievedAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    public TimeRoomBest() {}

    public TimeRoomBest(Long eventId, User user, String questKey, int bestScore,
                       LocalDateTime achievedAt, int attempts) {
        this.eventId = eventId;
        this.user = user;
        this.questKey = questKey;
        this.bestScore = bestScore;
        this.achievedAt = achievedAt;
        this.attempts = attempts;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getQuestKey() { return questKey; }
    public void setQuestKey(String questKey) { this.questKey = questKey; }
    public int getBestScore() { return bestScore; }
    public void setBestScore(int bestScore) { this.bestScore = bestScore; }
    public LocalDateTime getAchievedAt() { return achievedAt; }
    public void setAchievedAt(LocalDateTime achievedAt) { this.achievedAt = achievedAt; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
}
