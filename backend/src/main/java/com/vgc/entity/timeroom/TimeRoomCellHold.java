package com.vgc.entity.timeroom;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 시간 조각 점령전 셀 소유 기록 (insert-only 원장).
 * 사용자가 셀을 점유한 시간 구간을 기록한다.
 * held_to 가 null 이면 아직 점유 중, 그렇지 않으면 도둑맞은 것.
 */
@Entity
@Table(name = "time_room_cell_holds", indexes = {
    @Index(name = "idx_time_room_cell_holds_event_cell", columnList = "event_id, cell_idx"),
    @Index(name = "idx_time_room_cell_holds_event_user", columnList = "event_id, user_id"),
    @Index(name = "idx_time_room_cell_holds_held_from", columnList = "held_from")
})
public class TimeRoomCellHold {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "cell_idx", nullable = false)
    private int cellIndex;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "held_from", nullable = false)
    private LocalDateTime heldFrom;

    @Column(name = "held_to")
    private LocalDateTime heldTo;

    public TimeRoomCellHold() {}

    public TimeRoomCellHold(Long eventId, int cellIndex, Long userId, LocalDateTime heldFrom) {
        this.eventId = eventId;
        this.cellIndex = cellIndex;
        this.userId = userId;
        this.heldFrom = heldFrom;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public int getCellIndex() { return cellIndex; }
    public void setCellIndex(int cellIndex) { this.cellIndex = cellIndex; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public LocalDateTime getHeldFrom() { return heldFrom; }
    public void setHeldFrom(LocalDateTime heldFrom) { this.heldFrom = heldFrom; }
    public LocalDateTime getHeldTo() { return heldTo; }
    public void setHeldTo(LocalDateTime heldTo) { this.heldTo = heldTo; }
}
