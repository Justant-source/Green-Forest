package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomAttempt;
import org.springframework.data.domain.Pageable;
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

    /** 관리자 감사용: 제출된 시도를 점수 내림차순(동점은 제출 빠른 순)으로 조회. user는 fetch join. */
    @Query("SELECT a FROM TimeRoomAttempt a JOIN FETCH a.user " +
           "WHERE a.eventId = :eventId AND a.questKey = :questKey AND a.submittedAt IS NOT NULL " +
           "ORDER BY a.score DESC, a.submittedAt ASC")
    List<TimeRoomAttempt> findSubmittedForAudit(@Param("eventId") Long eventId,
                                                @Param("questKey") String questKey,
                                                Pageable pageable);

    /** 에이전트 참여 현황용: 이벤트에 시도 기록이 한 번이라도 있는 사용자 id (미제출 포함). */
    @Query("SELECT DISTINCT a.user.id FROM TimeRoomAttempt a WHERE a.eventId = :eventId")
    List<Long> findDistinctUserIdsByEventId(@Param("eventId") Long eventId);

    /** 에이전트 참여 현황용: 퀘스트별 시도 기록이 있는 서로 다른 사용자 수. [questKey, count] */
    @Query("SELECT a.questKey, COUNT(DISTINCT a.user.id) FROM TimeRoomAttempt a "
            + "WHERE a.eventId = :eventId GROUP BY a.questKey")
    List<Object[]> countDistinctUsersByQuestKey(@Param("eventId") Long eventId);
}
