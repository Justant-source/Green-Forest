package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomAward;
import com.vgc.entity.timeroom.TimeRoomAwardTier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomAwardRepository extends JpaRepository<TimeRoomAward, Long> {
    @Query("SELECT a FROM TimeRoomAward a JOIN FETCH a.user WHERE a.eventId = :eventId")
    List<TimeRoomAward> findByEventIdWithUser(@Param("eventId") Long eventId);

    @Query("SELECT a FROM TimeRoomAward a WHERE a.eventId = :eventId")
    List<TimeRoomAward> findByEventId(@Param("eventId") Long eventId);

    @Query("SELECT a FROM TimeRoomAward a JOIN FETCH a.user WHERE a.eventId = :eventId AND a.tier = :tier")
    List<TimeRoomAward> findByEventIdAndTierWithUser(@Param("eventId") Long eventId, @Param("tier") TimeRoomAwardTier tier);

    @Query("SELECT a FROM TimeRoomAward a JOIN FETCH a.user WHERE a.eventId = :eventId AND a.tier = :tier AND a.questKey = :questKey")
    List<TimeRoomAward> findByEventIdTierAndQuestKeyWithUser(@Param("eventId") Long eventId, @Param("tier") TimeRoomAwardTier tier, @Param("questKey") String questKey);

    Optional<TimeRoomAward> findByEventIdAndUserIdAndTierAndQuestKey(Long eventId, Long userId, TimeRoomAwardTier tier, String questKey);

    long countByEventId(Long eventId);
}
