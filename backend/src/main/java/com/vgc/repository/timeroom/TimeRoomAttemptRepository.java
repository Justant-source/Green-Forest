package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomAttemptRepository extends JpaRepository<TimeRoomAttempt, Long> {
    Optional<TimeRoomAttempt> findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(
            Long eventId, Long userId, String questKey);

    @Query("SELECT a FROM TimeRoomAttempt a WHERE a.eventId = :eventId AND a.user.id = :userId " +
           "AND a.questKey = :questKey ORDER BY a.attemptNo DESC LIMIT 1")
    Optional<TimeRoomAttempt> findLatestByEventIdAndUserIdAndQuestKey(
            @Param("eventId") Long eventId,
            @Param("userId") Long userId,
            @Param("questKey") String questKey);

    int countByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNotNull(
            Long eventId, Long userId, String questKey);

    Optional<TimeRoomAttempt> findByIdempotencyKey(String idempotencyKey);
    int countByEventIdAndUserIdAndQuestKey(Long eventId, Long userId, String questKey);
}
