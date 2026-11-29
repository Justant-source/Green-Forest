package com.vgc.repository.timeroom;

import com.vgc.entity.timeroom.TimeRoomWish;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TimeRoomWishRepository extends JpaRepository<TimeRoomWish, Long> {
    Optional<TimeRoomWish> findByEventIdAndFromUserIdAndToUserId(Long eventId, Long fromUserId, Long toUserId);

    @Query("SELECT w FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.fromUser.id = :fromUserId ORDER BY w.createdAt DESC")
    List<TimeRoomWish> findByEventIdAndFromUserId(Long eventId, Long fromUserId);

    @Query("SELECT w FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.toUser.id = :toUserId ORDER BY w.createdAt DESC")
    List<TimeRoomWish> findByEventIdAndToUserId(Long eventId, Long toUserId);

    @Query("SELECT COUNT(w) FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.fromUser.id = :fromUserId")
    long countByEventIdAndFromUserId(Long eventId, Long fromUserId);

    @Query("SELECT COUNT(w) FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.toUser.id = :toUserId AND w.readAt IS NULL")
    long countUnreadByEventIdAndToUserId(Long eventId, Long toUserId);

    @Query("SELECT w FROM TimeRoomWish w WHERE w.eventId = :eventId AND w.toUser.id = :toUserId AND w.readAt IS NULL ORDER BY w.createdAt DESC")
    List<TimeRoomWish> findUnreadByEventIdAndToUserId(Long eventId, Long toUserId);
}
