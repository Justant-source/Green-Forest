package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomBest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomBestRepository extends JpaRepository<TimeRoomBest, Long> {
    Optional<TimeRoomBest> findByEventIdAndUserIdAndQuestKey(Long eventId, Long userId, String questKey);

    @Query("SELECT b FROM TimeRoomBest b WHERE b.eventId = :eventId AND b.questKey = :questKey " +
           "ORDER BY b.bestScore DESC, b.achievedAt DESC, b.user.id ASC") // 동점: 더 최근에 그 점수를 낸 사람이 위
    List<TimeRoomBest> findQuestRanking(@Param("eventId") Long eventId, @Param("questKey") String questKey);

    @Query("SELECT b.user.id FROM TimeRoomBest b WHERE b.eventId = :eventId " +
           "GROUP BY b.user.id ORDER BY SUM(b.bestScore) DESC, MAX(b.achievedAt) ASC")
    List<Long> findOverallRankingUserIds(@Param("eventId") Long eventId);

    @Query("SELECT b FROM TimeRoomBest b WHERE b.eventId = :eventId AND b.user.id = :userId")
    List<TimeRoomBest> findAllByEventIdAndUserId(Long eventId, Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM TimeRoomBest b WHERE b.eventId = :eventId AND b.user.id = :userId AND b.questKey = :questKey")
    Optional<TimeRoomBest> findForUpdateByEventIdAndUserIdAndQuestKey(
            @Param("eventId") Long eventId, @Param("userId") Long userId, @Param("questKey") String questKey);

    /**
     * 최고점 행을 멱등하게 생성(attempts=0). 동시 생성 경합이 나도 예외 없이 무시한다
     * (JPA save 의 DataIntegrityViolationException 은 바깥 트랜잭션을 rollback-only 로 만들기 때문).
     * 유니크 키: uk_time_room_bests_event_user_quest (event_id, user_id, quest_key).
     */
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = "INSERT IGNORE INTO time_room_bests (event_id, user_id, quest_key, best_score, achieved_at, attempts) "
            + "VALUES (:eventId, :userId, :questKey, :score, :at, 0)", nativeQuery = true)
    void insertIgnore(@Param("eventId") Long eventId, @Param("userId") Long userId,
                      @Param("questKey") String questKey, @Param("score") int score,
                      @Param("at") java.time.LocalDateTime at);
}
