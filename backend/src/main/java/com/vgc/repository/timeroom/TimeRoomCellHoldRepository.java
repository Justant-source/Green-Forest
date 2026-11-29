package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomCellHold;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TimeRoomCellHoldRepository extends JpaRepository<TimeRoomCellHold, Long> {
    /** 사용자의 가장 최근 hold 시작 시각(쿨다운 계산용). 없으면 null. */
    @Query("SELECT MAX(h.heldFrom) FROM TimeRoomCellHold h WHERE h.eventId = :eventId AND h.userId = :userId")
    LocalDateTime findMostRecentHeldFrom(@Param("eventId") Long eventId, @Param("userId") Long userId);

    /**
     * 사용자의 현재 점유 중인 셀 개수 (heldTo IS NULL).
     */
    @Query("SELECT COUNT(h) FROM TimeRoomCellHold h " +
           "WHERE h.eventId = :eventId AND h.userId = :userId AND h.heldTo IS NULL")
    int countOpenHolds(@Param("eventId") Long eventId, @Param("userId") Long userId);

    /**
     * 셀의 현재 열린 hold (사용자가 아직 점유 중).
     */
    @Query("SELECT h FROM TimeRoomCellHold h " +
           "WHERE h.eventId = :eventId AND h.cellIndex = :cellIndex AND h.heldTo IS NULL")
    Optional<TimeRoomCellHold> findOpenHoldByEventIdAndCellIndex(
        @Param("eventId") Long eventId,
        @Param("cellIndex") int cellIndex
    );

    /** 사용자별 누적 보유 시간(ms). cap 이후는 잘라낸다. [user_id, millis] */
    @Query(value = "SELECT user_id, SUM(GREATEST(0, TIMESTAMPDIFF(MICROSECOND, held_from, "
                 + "LEAST(COALESCE(held_to, :cap), :cap)))) / 1000 "
                 + "FROM time_room_cell_holds WHERE event_id = :eventId GROUP BY user_id", nativeQuery = true)
    List<Object[]> sumMillisByUser(@Param("eventId") Long eventId, @Param("cap") LocalDateTime cap);

    @Query(value = "SELECT COALESCE(SUM(GREATEST(0, TIMESTAMPDIFF(MICROSECOND, held_from, "
                 + "LEAST(COALESCE(held_to, :cap), :cap)))) / 1000, 0) "
                 + "FROM time_room_cell_holds WHERE event_id = :eventId AND user_id = :userId", nativeQuery = true)
    Number sumMillisForUser(@Param("eventId") Long eventId, @Param("userId") Long userId,
                            @Param("cap") LocalDateTime cap);

    /** 사용자별 현재 점유 중인 칸 수(보유 시간이 초당 몇 배로 쌓이는지). [user_id, count] */
    @Query("SELECT h.userId, COUNT(h) FROM TimeRoomCellHold h WHERE h.eventId = :eventId AND h.heldTo IS NULL GROUP BY h.userId")
    List<Object[]> countOpenHoldsByUser(@Param("eventId") Long eventId);
}
