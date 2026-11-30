package com.vgc.entity.timeroom;

import com.vgc.entity.User;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "time_room_awards", indexes = {
    @Index(name = "idx_time_room_awards_event_user", columnList = "event_id, user_id"),
    @Index(name = "idx_time_room_awards_tier", columnList = "tier"),
    @Index(name = "idx_time_room_awards_quest_key", columnList = "quest_key")
}, uniqueConstraints = {
    @UniqueConstraint(name = "uk_time_room_awards_event_user_tier_quest",
                     columnNames = {"event_id", "user_id", "tier", "quest_key"})
})
public class TimeRoomAward {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TimeRoomAwardTier tier;

    @Column(name = "quest_key", length = 50)
    private String questKey;

    @Column(nullable = false)
    private boolean delivered = false;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "delivery_memo", length = 255)
    private String deliveryMemo;

    public TimeRoomAward() {}

    public TimeRoomAward(Long eventId, User user, TimeRoomAwardTier tier, String questKey) {
        this.eventId = eventId;
        this.user = user;
        this.tier = tier;
        this.questKey = questKey;
        this.delivered = false;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public TimeRoomAwardTier getTier() { return tier; }
    public void setTier(TimeRoomAwardTier tier) { this.tier = tier; }

    public String getQuestKey() { return questKey; }
    public void setQuestKey(String questKey) { this.questKey = questKey; }

    public boolean isDelivered() { return delivered; }
    public void setDelivered(boolean delivered) { this.delivered = delivered; }

    public LocalDateTime getDeliveredAt() { return deliveredAt; }
    public void setDeliveredAt(LocalDateTime deliveredAt) { this.deliveredAt = deliveredAt; }

    public String getDeliveryMemo() { return deliveryMemo; }
    public void setDeliveryMemo(String deliveryMemo) { this.deliveryMemo = deliveryMemo; }
}
