package com.vgc.service.timeroom;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomTerritoryScoringTest {

    @Test
    void testEmptyMap() {
        Map<Long, Long> empty = new HashMap<>();
        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(empty);
        assertTrue(scores.isEmpty());
    }

    @Test
    void testNullMap() {
        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(null);
        assertTrue(scores.isEmpty());
    }

    @Test
    void testAllZero() {
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 0L);
        millisByUser.put(2L, 0L);
        millisByUser.put(3L, 0L);

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        assertTrue(scores.isEmpty(), "모두 0이면 결과가 비어있어야 함");
    }

    @Test
    void testSingleUser() {
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 5000L);

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        assertEquals(1, scores.size());
        assertEquals(1000, scores.get(1L), "최댓값 하나이면 1000점");
    }

    @Test
    void testTwoUsers_OneMax() {
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 1000L);
        millisByUser.put(2L, 2000L);

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        assertEquals(2, scores.size());
        assertEquals(500, scores.get(1L), "1000ms는 2000ms의 절반이므로 500점");
        assertEquals(1000, scores.get(2L), "최댓값은 1000점");
    }

    @Test
    void testMultipleUsers_Normalization() {
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 1000L);
        millisByUser.put(2L, 2000L);
        millisByUser.put(3L, 3000L);

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        assertEquals(3, scores.size());
        assertEquals(333, scores.get(1L), "1000/3000 ≈ 333점");
        assertEquals(667, scores.get(2L), "2000/3000 ≈ 667점");
        assertEquals(1000, scores.get(3L), "3000/3000 = 1000점");
    }

    @Test
    void testUserWithZeroExcluded() {
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 100L);
        millisByUser.put(2L, 0L);
        millisByUser.put(3L, 200L);

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        assertEquals(2, scores.size());
        assertFalse(scores.containsKey(2L), "0ms 사용자는 결과에 포함 안 됨");
        assertEquals(500, scores.get(1L), "100/200 = 500점");
        assertEquals(1000, scores.get(3L), "200/200 = 1000점");
    }

    @Test
    void testLargeValues() {
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 1_000_000_000L); // 1billion ms
        millisByUser.put(2L, 500_000_000L);  // 500M ms
        millisByUser.put(3L, 1_000_000_000L); // 1B ms (tie)

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        assertEquals(3, scores.size());
        assertEquals(1000, scores.get(1L));
        assertEquals(500, scores.get(2L));
        assertEquals(1000, scores.get(3L), "동점은 1000점");
    }

    @Test
    void testRoundingCorrectness() {
        // 정확한 반올림 테스트
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 333L);
        millisByUser.put(2L, 1000L);

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        // 333/1000 = 0.333, round(1000*0.333) = round(333) = 333
        assertEquals(333, scores.get(1L));
        assertEquals(1000, scores.get(2L));
    }

    @Test
    void testRoundingUp() {
        Map<Long, Long> millisByUser = new HashMap<>();
        millisByUser.put(1L, 500L);
        millisByUser.put(2L, 1000L);

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        // 500/1000 = 0.5, round(1000*0.5) = round(500) = 500
        assertEquals(500, scores.get(1L));
        assertEquals(1000, scores.get(2L));
    }

    @Test
    void testManyUsers() {
        Map<Long, Long> millisByUser = new HashMap<>();
        for (int i = 1; i <= 100; i++) {
            millisByUser.put((long) i, (long) i * 100);
        }

        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser);
        assertEquals(100, scores.size());

        // 마지막 사용자 (100 * 100 = 10000ms)는 최댓값이므로 1000점
        assertEquals(1000, scores.get(100L));

        // 첫 사용자 (1 * 100 = 100ms)는 1/100 = 10점
        assertEquals(10, scores.get(1L));

        // 중간 사용자 (50 * 100 = 5000ms)는 1/2 = 500점
        assertEquals(500, scores.get(50L));
    }
}
