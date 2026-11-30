package com.vgc.service.timeroom;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomTerritoryScoringTest {

    private static Map<Long, Long> of(long... ms) {
        Map<Long, Long> m = new HashMap<>();
        for (int i = 0; i < ms.length; i++) m.put((long) (i + 1), ms[i]);
        return m;
    }

    @Test
    void testEmptyAndNull() {
        assertTrue(TimeRoomTerritoryScoring.scores(new HashMap<>()).isEmpty());
        assertTrue(TimeRoomTerritoryScoring.scores(null).isEmpty());
    }

    @Test
    void testAllZeroOrNoHoldIsExcluded() {
        assertTrue(TimeRoomTerritoryScoring.scores(of(0, 0, 0)).isEmpty());
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(100, 0, 200));
        assertFalse(s.containsKey(2L));
    }

    @Test
    void testLeaderIs999WhileRunningAnd1000WhenFinal() {
        Map<Long, Long> m = of(1000, 4000, 2500);
        assertEquals(999, TimeRoomTerritoryScoring.scores(m, false).get(2L));
        assertEquals(1000, TimeRoomTerritoryScoring.scores(m, true).get(2L));
        assertEquals(1000, TimeRoomTerritoryScoring.scores(m).get(2L));
    }

    @Test
    void testSingleParticipant() {
        assertEquals(999, TimeRoomTerritoryScoring.scores(of(5000), false).get(1L));
        assertEquals(1000, TimeRoomTerritoryScoring.scores(of(5000), true).get(1L));
    }

    @Test
    void testTieForFirstShareLeaderScore() {
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(1000, 1000, 500), false);
        assertEquals(999, s.get(1L));
        assertEquals(999, s.get(2L));
    }

    @Test
    void testCubeRootPoints() {
        // 1위 1,000,000ms 기준: 700 + 300 * cbrt(r)
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(
            of(1_000_000, 500_000, 300_000, 200_000, 125_000, 50_000, 10_000, 1_000), true);
        assertEquals(1000, s.get(1L));
        assertEquals(938, s.get(2L));
        assertEquals(901, s.get(3L));
        assertEquals(875, s.get(4L));
        assertEquals(850, s.get(5L));
        assertEquals(811, s.get(6L));
        assertEquals(765, s.get(7L));
        assertEquals(730, s.get(8L));
    }

    @Test
    void testScoreIncreasesWithHoldTime() {
        long leader = 200_000;
        int prev = -1;
        for (int pct = 1; pct < 100; pct++) {
            int sc = TimeRoomTerritoryScoring.scores(of(leader, leader * pct / 100), true).get(2L);
            assertTrue(sc >= prev, "점령 시간이 늘면 점수가 줄지 않아야 함: " + pct + "% -> " + sc);
            prev = sc;
        }
    }

    @Test
    void testAnyParticipantAtLeast700() {
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(1_000_000_000L, 1L), true);
        assertTrue(s.get(2L) >= 700, "got " + s.get(2L));
    }

    @Test
    void testNonLeaderNeverExceeds999() {
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(1_000_000, 999_999), true);
        assertEquals(1000, s.get(1L));
        assertEquals(999, s.get(2L));
    }

    @Test
    void testAllScoresBetween700And1000() {
        Map<Long, Long> m = new HashMap<>();
        Random r = new Random(7);
        for (int i = 1; i <= 26; i++) m.put((long) i, 1L + r.nextInt(1_000_000));
        for (int sc : TimeRoomTerritoryScoring.scores(m, true).values()) {
            assertTrue(sc >= 700 && sc <= 1000, "got " + sc);
        }
    }
}
