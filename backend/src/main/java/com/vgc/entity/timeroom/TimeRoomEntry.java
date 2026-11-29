package com.vgc.entity.timeroom;

import com.vgc.entity.User;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "time_room_entries", indexes = {
    @Index(name = "idx_time_room_entries_event_user", columnList = "event_id, user_id"),
    @Index(name = "idx_time_room_entries_entered_at", columnList = "entered_at")
}, uniqueConstraints = {
    @UniqueConstraint(name = "uk_time_room_entries_event_user", columnNames = {"event_id", "user_id"})
})
public class TimeRoomEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "entered_at", nullable = false)
    private LocalDateTime enteredAt;

    public TimeRoomEntry() {}

    public TimeRoomEntry(Long eventId, User user, LocalDateTime enteredAt) {
        this.eventId = eventId;
        this.user = user;
        this.enteredAt = enteredAt;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public LocalDateTime getEnteredAt() { return enteredAt; }
    public void setEnteredAt(LocalDateTime enteredAt) { this.enteredAt = enteredAt; }
}
