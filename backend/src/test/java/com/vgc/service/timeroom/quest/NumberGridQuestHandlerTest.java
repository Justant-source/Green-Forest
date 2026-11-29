package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * NUMBER_GRID 핸들러 단위 테스트.
 * 점수 = 1000*(1-((경과초-15)/105)^2) - 10*오답, 120초에 0점, 음수 없음, 0..1000. 5초 미만은 0(매크로).
 */
class NumberGridQuestHandlerTest {

    private final NumberGridQuestHandler handler = new NumberGridQuestHandler();

    @Test
    void testHandlerMetadata() {
        assertEquals("NUMBER_GRID", handler.key());
        assertEquals("MINIGAME", handler.type());
        assertTrue(handler.retryable());
    }

    @Test
    void testStartPayloadStructure() {
        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );

        Map<String, Object> payload = handler.start(ctx);

        assertNotNull(payload);
        assertTrue(payload.containsKey("layout"));
        assertTrue(payload.containsKey("_correctSequence"));

        @SuppressWarnings("unchecked")
        List<Integer> layout = (List<Integer>) payload.get("layout");
        @SuppressWarnings("unchecked")
        List<Integer> correctSequence = (List<Integer>) payload.get("_correctSequence");

        assertEquals(25, layout.size());
        assertEquals(25, correctSequence.size());

        // layout은 1~25 섞임 (고유값 확인)
        assertEquals(25, layout.stream().distinct().count());
        // correctSequence는 1~25 순서
        for (int i = 0; i < 25; i++) {
            assertEquals(i + 1, correctSequence.get(i).intValue());
        }
    }

    private int scoreOf(long elapsedMs, List<Integer> taps) {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusNanos(elapsedMs * 1_000_000L);
        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(1L, 1L, 1L, 1, start, end, payload);
        return handler.score(ctx, Map.of("taps", taps, "completed", true));
    }

    private static List<Integer> cleanTaps() {
        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) taps.add(i);
        return taps;
    }

    /** 정답 순서에 오답 터치(현재 정답이 아닌 숫자)를 wrong 번 끼워 넣는다. */
    private static List<Integer> tapsWithWrong(int wrong) {
        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            if (i <= wrong) taps.add(i == 25 ? 24 : 25); // 현재 기대값(i)이 아닌 숫자
            taps.add(i);
        }
        return taps;
    }

    @Test
    void testNoPenaltyUpTo15Seconds() {
        assertEquals(1000, scoreOf(12_000, cleanTaps()));
        assertEquals(1000, scoreOf(15_000, cleanTaps()));
    }

    @Test
    void testAcceleratingDropAfter15() {
        assertEquals(980, scoreOf(25_000, cleanTaps()));
        assertEquals(930, scoreOf(40_000, cleanTaps()));
        assertEquals(850, scoreOf(60_000, cleanTaps()));
        assertEquals(730, scoreOf(90_000, cleanTaps()));
        assertEquals(610, scoreOf(120_000, cleanTaps()));
        assertEquals(0, scoreOf(280_000, cleanTaps()));
        assertEquals(290, scoreOf(200_000, cleanTaps()));
    }

    @Test
    void testDropDoublesAfter30Seconds() {
        int d1 = scoreOf(15_000, cleanTaps()) - scoreOf(30_000, cleanTaps());   // 15~30초 15초 구간: 30점
        int d2 = scoreOf(30_000, cleanTaps()) - scoreOf(45_000, cleanTaps());   // 30~45초 15초 구간: 60점
        assertEquals(30, d1);
        assertEquals(60, d2);
    }

    @Test
    void testWrongTapCosts10Each() {
        assertEquals(990, scoreOf(10_000, tapsWithWrong(1)));
        assertEquals(970, scoreOf(10_000, tapsWithWrong(3)));
        // 오답 3회 + 30초 = 980 - 30
        assertEquals(940, scoreOf(30_000, tapsWithWrong(3)));
    }

    @Test
    void testNeverNegative() {
        assertEquals(560, scoreOf(120_000, tapsWithWrong(5)));
        assertEquals(0, NumberGridQuestHandler.calculateScore(900_000, 50));
        assertEquals(0, NumberGridQuestHandler.calculateScore(100_000, 100));
        assertEquals(1000, NumberGridQuestHandler.calculateScore(0, 0));
    }

    @Test
    void testScoreMacroDetection() {
        assertEquals(0, scoreOf(3_000, cleanTaps()));
    }

    @Test
    void testIncompleteIsZero() {
        assertEquals(0, scoreOf(15_000, cleanTaps().subList(0, 20)));
    }

    @Test
    void testInvalidNumberIsZero() {
        List<Integer> taps = cleanTaps();
        taps.add(99);
        assertEquals(0, scoreOf(15_000, taps));
    }

    @Test
    void testScoreDeterminism() {
        TimeRoomAttemptContext c = new TimeRoomAttemptContext(1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of());
        assertEquals(handler.start(c).get("layout"), handler.start(c).get("layout"));
    }

    @Test
    void testAllScoresInRange() {
        for (long ms = 6000; ms <= 600_000; ms += 7000) {
            int sc = scoreOf(ms, tapsWithWrong(5));
            assertTrue(sc >= 0 && sc <= 1000, "got " + sc);
        }
    }
}
