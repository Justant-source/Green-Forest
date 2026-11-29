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
    void testLinearPoints() {
        // 1위 100000ms 기준 직선: 500 + 500*r
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(100_000, 80_000, 50_000, 20_000, 1_000), true);
        assertEquals(1000, s.get(1L));
        assertEquals(900, s.get(2L));
        assertEquals(750, s.get(3L));
        assertEquals(600, s.get(4L));
        assertEquals(505, s.get(5L));
    }

    @Test
    void testScoreRisesLinearlyWithHoldTime() {
        long leader = 200_000;
        int prev = -1;
        for (int pct = 10; pct < 100; pct += 10) {
            Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(leader, leader * pct / 100), true);
            int sc = s.get(2L);
            if (prev >= 0) assertEquals(50, sc - prev, "10%p 당 50점");
            prev = sc;
        }
    }

    @Test
    void testAnyParticipantAtLeast500() {
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(1_000_000_000L, 1L), true);
        assertTrue(s.get(2L) >= 500, "got " + s.get(2L));
    }

    @Test
    void testNonLeaderNeverExceeds999() {
        Map<Long, Integer> s = TimeRoomTerritoryScoring.scores(of(1_000_000, 999_999), true);
        assertEquals(1000, s.get(1L));
        assertEquals(999, s.get(2L));
    }

    @Test
    void testAllScoresBetween500And1000() {
        Map<Long, Long> m = new HashMap<>();
        Random r = new Random(7);
        for (int i = 1; i <= 26; i++) m.put((long) i, 1L + r.nextInt(1_000_000));
        for (int sc : TimeRoomTerritoryScoring.scores(m, true).values()) {
            assertTrue(sc >= 500 && sc <= 1000, "got " + sc);
        }
    }
}
