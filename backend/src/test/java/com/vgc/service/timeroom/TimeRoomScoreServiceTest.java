package com.vgc.service.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 최고점 기록: 동점 재달성 시 achievedAt 갱신(동점자 중 최근 달성자가 위). */
class TimeRoomScoreServiceTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 30, 11, 0);
    private static final LocalDateTime T1 = T0.plusMinutes(10);

    private TimeRoomBest givenBest(TimeRoomBestRepository repo, int score) {
        TimeRoomBest b = new TimeRoomBest(3L, mock(User.class), "STOP_WATCH", score, T0, 1);
        when(repo.findForUpdateByEventIdAndUserIdAndQuestKey(eq(3L), any(), eq("STOP_WATCH"))).thenReturn(Optional.of(b));
        return b;
    }

    @Test
    void sameScoreAgain_refreshesAchievedAt_notImproved() {
        TimeRoomBestRepository repo = mock(TimeRoomBestRepository.class);
        TimeRoomBest b = givenBest(repo, 1000);

        boolean improved = new TimeRoomScoreService(repo).recordScore(3L, mock(User.class), "STOP_WATCH", 1000, T1);

        assertFalse(improved);
        assertEquals(1000, b.getBestScore());
        assertEquals(T1, b.getAchievedAt());
        assertEquals(2, b.getAttempts());
    }

    @Test
    void lowerScore_keepsAchievedAt() {
        TimeRoomBestRepository repo = mock(TimeRoomBestRepository.class);
        TimeRoomBest b = givenBest(repo, 1000);

        new TimeRoomScoreService(repo).recordScore(3L, mock(User.class), "STOP_WATCH", 990, T1);

        assertEquals(1000, b.getBestScore());
        assertEquals(T0, b.getAchievedAt());
    }

    @Test
    void higherScore_updatesScoreAndAchievedAt() {
        TimeRoomBestRepository repo = mock(TimeRoomBestRepository.class);
        TimeRoomBest b = givenBest(repo, 900);

        boolean improved = new TimeRoomScoreService(repo).recordScore(3L, mock(User.class), "STOP_WATCH", 950, T1);

        assertTrue(improved);
        assertEquals(950, b.getBestScore());
        assertEquals(T1, b.getAchievedAt());
    }
}
