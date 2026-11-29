package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomRankView;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface TimeRoomRankViewRepository extends JpaRepository<TimeRoomRankView, Long> {
    Optional<TimeRoomRankView> findByIdempotencyKey(String idempotencyKey);

    Optional<TimeRoomRankView> findFirstByEventIdAndUserIdAndQuestKeyAndKindOrderByViewedAtDesc(
            Long eventId, Long userId, String questKey, String kind);
}
