package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomExclusion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomExclusionRepository extends JpaRepository<TimeRoomExclusion, Long> {

    /** 이벤트의 활성(미취소) 제외 전체. */
    List<TimeRoomExclusion> findByEventIdAndRevokedAtIsNullOrderByIdAsc(Long eventId);

    /** 이벤트·퀘스트의 활성 제외. */
    List<TimeRoomExclusion> findByEventIdAndQuestKeyAndRevokedAtIsNull(Long eventId, String questKey);

    /** 같은 시도에 대한 활성 제외 (멱등 판단용). */
    Optional<TimeRoomExclusion> findFirstByEventIdAndQuestKeyAndUserIdAndAttemptIdAndRevokedAtIsNull(
            Long eventId, String questKey, Long userId, Long attemptId);

    /** 사용자 단위(attemptId NULL) 활성 제외 (멱등 판단용). */
    @Query("SELECT e FROM TimeRoomExclusion e WHERE e.eventId = :eventId AND e.questKey = :questKey " +
           "AND e.userId = :userId AND e.attemptId IS NULL AND e.revokedAt IS NULL")
    Optional<TimeRoomExclusion> findActiveUserLevel(@Param("eventId") Long eventId,
                                                    @Param("questKey") String questKey,
                                                    @Param("userId") Long userId);
}
