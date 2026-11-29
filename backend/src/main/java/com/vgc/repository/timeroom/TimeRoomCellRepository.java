package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomCell;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TimeRoomCellRepository extends JpaRepository<TimeRoomCell, Long> {
    /**
     * 이벤트의 모든 셀 조회 (인덱스 순서).
     */
    @Query("SELECT c FROM TimeRoomCell c WHERE c.eventId = :eventId ORDER BY c.cellIndex ASC")
    List<TimeRoomCell> findByEventId(@Param("eventId") Long eventId);

    /**
     * 특정 셀을 FOR UPDATE로 조회 (write lock).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM TimeRoomCell c WHERE c.eventId = :eventId AND c.cellIndex = :cellIndex")
    Optional<TimeRoomCell> findForUpdateByEventIdAndCellIndex(
        @Param("eventId") Long eventId,
        @Param("cellIndex") int cellIndex
    );

    /** 스칼라 카운트(영속성 컨텍스트에 엔티티를 올리지 않는다 — 잠금 전에 오래된 엔티티가 캐시되는 것을 막음). */
    @Query("SELECT COUNT(c) FROM TimeRoomCell c WHERE c.eventId = :eventId")
    long countByEventId(@Param("eventId") Long eventId);

    /** 셀 행을 멱등하게 생성(동시 생성 경합이 나도 예외 없이 무시). */
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = "INSERT IGNORE INTO time_room_cells (event_id, idx) VALUES (:eventId, :idx)", nativeQuery = true)
    void insertIgnore(@Param("eventId") Long eventId, @Param("idx") int idx);
}
