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

    long countByEventIdAndTierIn(Long eventId, java.util.Collection<TimeRoomAwardTier> tiers);

    /**
     * 한 번이라도 참여한 사람(관리자 제외): 퀘스트 기록 제출, 감사 전송, 점령전 칸 점령 중 하나라도 있으면 참여.
     */
    @Query(value = "SELECT u.id FROM users u WHERE u.role <> 'ADMIN' AND u.id IN ("
            + " SELECT user_id FROM time_room_attempts WHERE event_id = :eventId AND submitted_at IS NOT NULL"
            + " UNION SELECT from_user_id FROM time_room_wishes WHERE event_id = :eventId"
            + " UNION SELECT user_id FROM time_room_cell_holds WHERE event_id = :eventId)", nativeQuery = true)
    List<Number> findParticipantUserIds(@Param("eventId") Long eventId);
}
