package com.vgc.repository.event;

import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<Event, Long> {

    List<Event> findByStatusInOrderByEndAtDesc(List<EventStatus> statuses);

    List<Event> findByStatusAndStartAtLessThanEqual(EventStatus status, LocalDateTime cutoff);

    List<Event> findByStatusAndEndAtLessThanEqual(EventStatus status, LocalDateTime cutoff);

    Optional<Event> findFirstByStatusOrderByEndAtAsc(EventStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Event e where e.id = :id")
    Optional<Event> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    /** 점령전 점수 동기화 대상: 진행 중이거나 since 이후 종료된 TIME_ROOM 이벤트. */
    @Query("SELECT e FROM Event e WHERE e.type = com.vgc.entity.event.EventType.TIME_ROOM "
         + "AND (e.status = com.vgc.entity.event.EventStatus.ACTIVE OR e.endAt >= :since)")
    List<Event> findTimeRoomEventsForTerritorySync(
        @org.springframework.data.repository.query.Param("since") LocalDateTime since);
}
