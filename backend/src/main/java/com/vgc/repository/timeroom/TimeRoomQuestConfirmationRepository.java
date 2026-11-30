package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomQuestConfirmation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomQuestConfirmationRepository extends JpaRepository<TimeRoomQuestConfirmation, Long> {
    Optional<TimeRoomQuestConfirmation> findByEventIdAndQuestKey(Long eventId, String questKey);

    List<TimeRoomQuestConfirmation> findByEventId(Long eventId);
}
