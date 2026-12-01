package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomWish;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomWishRepository extends JpaRepository<TimeRoomWish, Long> {
    Optional<TimeRoomWish> findByEventIdAndFromUserIdAndToUserId(Long eventId, Long fromUserId, Long toUserId);

    @Query("SELECT w FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.fromUser.id = :fromUserId ORDER BY w.createdAt DESC")
    List<TimeRoomWish> findByEventIdAndFromUserId(Long eventId, Long fromUserId);

    @Query("SELECT w FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.toUser.id = :toUserId ORDER BY w.createdAt DESC")
    List<TimeRoomWish> findByEventIdAndToUserId(Long eventId, Long toUserId);

    /** 덕담 랭킹용: 사용자별 보낸 상대 수 [userId, count]. */
    @Query("SELECT w.fromUser.id, COUNT(DISTINCT w.toUser.id) FROM TimeRoomWish w WHERE w.eventId = :eventId GROUP BY w.fromUser.id")
    List<Object[]> countSentRecipientsByUser(@Param("eventId") Long eventId);

    /** 덕담 랭킹용: 사용자별 덕담을 보내 준 사람 수 [userId, count]. */
    @Query("SELECT w.toUser.id, COUNT(DISTINCT w.fromUser.id) FROM TimeRoomWish w WHERE w.eventId = :eventId GROUP BY w.toUser.id")
    List<Object[]> countReceivedSendersByUser(@Param("eventId") Long eventId);

    @Query("SELECT COUNT(w) FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.fromUser.id = :fromUserId")
    long countByEventIdAndFromUserId(Long eventId, Long fromUserId);

    @Query("SELECT COUNT(w) FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.toUser.id = :toUserId AND w.readAt IS NULL")
    long countUnreadByEventIdAndToUserId(Long eventId, Long toUserId);

    @Query("SELECT w FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.toUser.id = :toUserId AND w.readAt IS NULL ORDER BY w.createdAt DESC")
    List<TimeRoomWish> findUnreadByEventIdAndToUserId(Long eventId, Long toUserId);

    // ===== AI 채점 =====

    /** 이벤트 전체 덕담 (보낸 사람/받는 사람 fetch join, 작성순) */
    @Query("SELECT w FROM TimeRoomWish w JOIN FETCH w.fromUser JOIN FETCH w.toUser " +
           "WHERE w.eventId = :eventId ORDER BY w.createdAt ASC")
    List<TimeRoomWish> findAllByEventIdWithUsers(@Param("eventId") Long eventId);

    /** 보낸 사람 한 명의 덕담 (보낸 사람/받는 사람 fetch join, 작성순) */
    @Query("SELECT w FROM TimeRoomWish w JOIN FETCH w.fromUser JOIN FETCH w.toUser " +
           "WHERE w.eventId = :eventId AND w.fromUser.id = :fromUserId ORDER BY w.createdAt ASC")
    List<TimeRoomWish> findByEventIdAndFromUserIdOrderByCreatedAtAsc(@Param("eventId") Long eventId,
                                                                     @Param("fromUserId") Long fromUserId);

    /** 이 시간 넘게 GRADING 에 머문 행은 작업이 유실된 것으로 보고 다시 선점할 수 있다. */
    int STUCK_GRADING_MINUTES = 10;

    /**
     * 채점 선점: 상태가 NULL/PENDING/FAILED 인 행, 또는 {@link #STUCK_GRADING_MINUTES}분 넘게 멈춘 GRADING 행을
     * GRADING 으로 바꾸고 시도 횟수를 올린다. 반환값 1 이면 선점 성공.
     */
    default int claimForGrading(Long id, LocalDateTime now) {
        return claimForGrading(id, now, now.minusMinutes(STUCK_GRADING_MINUTES));
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE TimeRoomWish w SET w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.GRADING, " +
           "w.aiAttempts = COALESCE(w.aiAttempts, 0) + 1, w.aiClaimedAt = :now " +
           "WHERE w.id = :id AND (w.aiStatus IS NULL " +
           "OR w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.PENDING " +
           "OR w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.FAILED " +
           "OR (w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.GRADING AND w.aiClaimedAt < :stuckBefore))")
    int claimForGrading(@Param("id") Long id, @Param("now") LocalDateTime now,
                        @Param("stuckBefore") LocalDateTime stuckBefore);

    /**
     * 채점 대상 덕담 id (작성순).
     * - 대기(NULL/PENDING) 이고 pendingBefore 이전에 작성된 행
     * - 실패(FAILED) 이고 시도 횟수가 maxAttempts 미만인 행
     * - 채점 중(GRADING) 이고 선점 시각이 stuckBefore 이전인 행 (유실 회수)
     */
    @Query("SELECT w.id FROM TimeRoomWish w WHERE " +
           "((w.aiStatus IS NULL OR w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.PENDING) AND w.createdAt < :pendingBefore) " +
           "OR (w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.FAILED AND COALESCE(w.aiAttempts, 0) < :maxAttempts) " +
           "OR (w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.GRADING AND w.aiClaimedAt < :stuckBefore) " +
           "ORDER BY w.createdAt ASC")
    List<Long> findIdsToGrade(@Param("pendingBefore") LocalDateTime pendingBefore,
                              @Param("stuckBefore") LocalDateTime stuckBefore,
                              @Param("maxAttempts") int maxAttempts,
                              Pageable page);

    /** 이벤트 내 미완료 덕담 id (NULL/PENDING/FAILED, 작성순) */
    @Query("SELECT w.id FROM TimeRoomWish w WHERE w.eventId = :eventId AND " +
           "(w.aiStatus IS NULL OR w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.PENDING " +
           "OR w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.FAILED) ORDER BY w.createdAt ASC")
    List<Long> findOutstandingIdsByEventId(@Param("eventId") Long eventId);

    /** 재채점 대기 전환: GRADING 이 아닌 행만 PENDING, 시도 횟수/선점 시각 초기화 */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE TimeRoomWish w SET w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.PENDING, " +
           "w.aiAttempts = 0, w.aiClaimedAt = NULL " +
           "WHERE w.id = :id AND (w.aiStatus IS NULL OR w.aiStatus <> com.vgc.entity.timeroom.WishAiStatus.GRADING)")
    int resetToPending(@Param("id") Long id);

    /**
     * 채점 결과 반영(compare-and-set). 선점 토큰(GRADING + ai_attempts + ai_claimed_at)이 그대로일 때만 쓴다.
     * 더 새로운 선점/재채점이 있었다면 0 을 반환(낡은 결과는 버림). ai_override_bonus 는 건드리지 않는다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE TimeRoomWish w SET w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.DONE, " +
           "w.aiBonus = :bonus, w.aiDetail = :detail, w.aiGradedAt = :gradedAt " +
           "WHERE w.id = :id AND w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.GRADING " +
           "AND w.aiAttempts = :attempts AND w.aiClaimedAt = :claimedAt")
    int completeGrading(@Param("id") Long id, @Param("bonus") int bonus, @Param("detail") String detail,
                        @Param("gradedAt") LocalDateTime gradedAt, @Param("attempts") Integer attempts,
                        @Param("claimedAt") LocalDateTime claimedAt);

    /** 채점 실패 반영(compare-and-set): 선점 토큰이 그대로일 때만 FAILED 로. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE TimeRoomWish w SET w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.FAILED " +
           "WHERE w.id = :id AND w.aiStatus = com.vgc.entity.timeroom.WishAiStatus.GRADING " +
           "AND w.aiAttempts = :attempts AND w.aiClaimedAt = :claimedAt")
    int failGrading(@Param("id") Long id, @Param("attempts") Integer attempts,
                    @Param("claimedAt") LocalDateTime claimedAt);

    /** 관리자 수동 가산만 갱신(다른 컬럼은 건드리지 않아 채점 결과를 덮어쓰지 않는다). null 이면 해제. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE TimeRoomWish w SET w.aiOverrideBonus = :bonus WHERE w.id = :id")
    int updateOverrideBonus(@Param("id") Long id, @Param("bonus") Integer bonus);
}
