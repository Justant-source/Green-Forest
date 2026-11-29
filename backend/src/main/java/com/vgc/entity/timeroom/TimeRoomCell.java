package com.vgc.entity.timeroom;

import com.vgc.entity.User;
import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 시간 조각 점령전 보드 셀 (5x5 = 25개).
 * 각 이벤트마다 25개의 셀이 존재 (인덱스 0..24).
 * owned_since 가 null 이면 미점유, owner_user_id 는 현재 소유자.
 * locked_until 이 현재보다 크면 그 시간까지는 다른 사용자가 가져갈 수 없음.
 */
@Entity
@Table(name = "time_room_cells", indexes = {
    @Index(name = "idx_time_room_cells_event_idx", columnList = "event_id, idx"),
    @Index(name = "idx_time_room_cells_owner", columnList = "owner_user_id"),
    @Index(name = "idx_time_room_cells_locked_until", columnList = "locked_until")
}, uniqueConstraints = {
    @UniqueConstraint(name = "uk_time_room_cells_event_idx", columnNames = {"event_id", "idx"})
})
public class TimeRoomCell {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "idx", nullable = false)
    private int cellIndex;

    @Column(name = "owner_user_id")
    private Long ownerUserId;

    @Column(name = "owned_since")
    private LocalDateTime ownedSince;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    public TimeRoomCell() {}

    public TimeRoomCell(Long eventId, int cellIndex) {
        this.eventId = eventId;
        this.cellIndex = cellIndex;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public int getCellIndex() { return cellIndex; }
    public void setCellIndex(int cellIndex) { this.cellIndex = cellIndex; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public LocalDateTime getOwnedSince() { return ownedSince; }
    public void setOwnedSince(LocalDateTime ownedSince) { this.ownedSince = ownedSince; }
    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; }
}
