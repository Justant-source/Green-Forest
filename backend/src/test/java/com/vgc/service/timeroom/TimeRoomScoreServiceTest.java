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

    @Test
    void recordScore_missingRow_insertsIgnoreThenLocksAndUpdates() {
        TimeRoomBestRepository repo = mock(TimeRoomBestRepository.class);
        User u = mock(User.class);
        when(u.getId()).thenReturn(7L);
        TimeRoomBest created = new TimeRoomBest(3L, u, "STOP_WATCH", 0, T1, 0);
        // 첫 조회는 없음 → INSERT IGNORE → 두 번째 조회는 있음
        when(repo.findForUpdateByEventIdAndUserIdAndQuestKey(3L, 7L, "STOP_WATCH"))
                .thenReturn(Optional.empty(), Optional.of(created));

        boolean improved = new TimeRoomScoreService(repo).recordScore(3L, u, "STOP_WATCH", 800, T1);

        assertTrue(improved);
        verify(repo).insertIgnore(3L, 7L, "STOP_WATCH", 0, T1);
        verify(repo, never()).save(argThat((TimeRoomBest b) -> b != created)); // JPA insert 경합 예외 경로 없음
        assertEquals(800, created.getBestScore());
        assertEquals(1, created.getAttempts());
    }

    @Test
    void setScore_doesNotBumpAttempts_andKeepsAchievedAtWhenScoreSame() {
        TimeRoomBestRepository repo = mock(TimeRoomBestRepository.class);
        TimeRoomBest b = givenBest(repo, 500); // attempts=1
        TimeRoomScoreService svc = new TimeRoomScoreService(repo);

        svc.setScore(3L, mock(User.class), "STOP_WATCH", 500, T1); // 점령전 15초 동기화처럼 값이 같음
        assertEquals(1, b.getAttempts());
        assertEquals(T0, b.getAchievedAt());

        svc.setScore(3L, mock(User.class), "STOP_WATCH", 600, T1);
        assertEquals(1, b.getAttempts());
        assertEquals(600, b.getBestScore());
        assertEquals(T1, b.getAchievedAt());
    }

    @Test
    void setScore_missingRow_createdOnceViaInsertIgnore() {
        TimeRoomBestRepository repo = mock(TimeRoomBestRepository.class);
        User u = mock(User.class);
        when(u.getId()).thenReturn(7L);
        TimeRoomBest created = new TimeRoomBest(3L, u, "TERRITORY", 250, T1, 0);
        when(repo.findForUpdateByEventIdAndUserIdAndQuestKey(3L, 7L, "TERRITORY"))
                .thenReturn(Optional.empty(), Optional.of(created));

        new TimeRoomScoreService(repo).setScore(3L, u, "TERRITORY", 250, T1);

        verify(repo).insertIgnore(3L, 7L, "TERRITORY", 250, T1);
        assertEquals(0, created.getAttempts());
    }
}
