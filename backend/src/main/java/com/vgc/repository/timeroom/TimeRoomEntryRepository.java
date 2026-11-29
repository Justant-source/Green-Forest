package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomEntryRepository extends JpaRepository<TimeRoomEntry, Long> {
    Optional<TimeRoomEntry> findByEventIdAndUserId(Long eventId, Long userId);
    long countByEventId(Long eventId);

    @Query("SELECT e FROM TimeRoomEntry e JOIN FETCH e.user WHERE e.eventId = :eventId")
    List<TimeRoomEntry> findAllByEventId(@Param("eventId") Long eventId);
}
