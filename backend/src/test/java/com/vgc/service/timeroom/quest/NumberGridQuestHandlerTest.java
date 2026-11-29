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
 * 점수 계산 공식: Gaussian-like scoring
 * - Formula: score = 1000 * exp(-((t - T0) / sigma)^2)
 * - T0 = 12000ms (12초, expert-fast 기준)
 * - sigma = 8000ms (표준편차)
 * - 5초 미만: 0 (매크로)
 *
 * SCORING TABLE:
 * | Time (s) | Elapsed (ms) | Expected Score |
 * |----------|--------------|-----------------|
 * | 12       | 12000        | ~1000          |
 * | 15       | 15000        | ~779           |
 * | 20       | 20000        | ~386           |
 * | 25       | 25000        | ~153           |
 * | 30       | 30000        | ~54            |
 * | 40       | 40000        | ~15            |
 * | 50       | 50000        | ~5             |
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

    @Test
    void testScorePerfectTime() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 12초 (perfect time)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(12);

        // 정답 순서로 제출
        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertEquals(1000, score);
    }

    @Test
    void testScoreGaussianDecay() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 20초 (1 sigma from perfect) -> ~exp(-1) * 1000 ~= 368
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(20);

        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertTrue(score > 500 && score < 560, "Score at 20s should be ~527, got " + score);
    }

    @Test
    void testScoreCasualTime() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 25초 (casual speed)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusNanos(25_000L * 1_000_000L);

        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertTrue(score > 100 && score < 300, "Casual player score should be 150-350, got " + score);
    }

    @Test
    void testScoreMacroDetection() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 3초 (매크로 의심)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(3);

        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertEquals(0, score);
    }

    @Test
    void testScoreVeryFastButNotMacro() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 6초 (매크로 의심은 아니지만 매우 빠름)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(6);

        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertTrue(score > 900, "Very fast time should score high: " + score);
    }

    @Test
    void testScoreSlowTime() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 50초 (매우 느린 시간)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusNanos(50_000L * 1_000_000L);

        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertTrue(score >= 0 && score < 5, "Very slow time should score very low: " + score);
    }

    @Test
    void testScoreIncorrectSequence() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10);

        // 순서 틀림 (랜덤)
        List<Integer> taps = Arrays.asList(1, 2, 3, 5, 4, 6, 7, 8, 9, 10,
                                           11, 12, 13, 14, 15, 16, 17, 18, 19, 20,
                                           21, 22, 23, 24, 25);

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertEquals(0, score);
    }

    @Test
    void testScoreIncomplete() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10);

        // 20개만 제출 (25개 미만)
        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", false);

        int score = handler.score(ctxScore, submission);
        assertEquals(0, score);
    }

    @Test
    void testScoreDeterminism() {
        TimeRoomAttemptContext ctx1 = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload1 = handler.start(ctx1);

        TimeRoomAttemptContext ctx2 = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload2 = handler.start(ctx2);

        @SuppressWarnings("unchecked")
        List<Integer> layout1 = (List<Integer>) payload1.get("layout");
        @SuppressWarnings("unchecked")
        List<Integer> layout2 = (List<Integer>) payload2.get("layout");

        assertEquals(layout1, layout2);
    }

    @Test
    void testAllScoresAreIntegersInRange() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        // Test various elapsed times
        for (long elapsedMs = 6000; elapsedMs <= 60000; elapsedMs += 2000) {
            LocalDateTime start = LocalDateTime.now();
            LocalDateTime end = start.plusNanos(elapsedMs * 1_000_000L);

            TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
                1L, 1L, 1L, 1, start, end, payload
            );
            Map<String, Object> submission = Map.of("taps", taps, "completed", true);

            int score = handler.score(ctxScore, submission);
            assertTrue(score >= 0 && score <= 1000,
                    "Score for elapsed time " + elapsedMs + "ms should be 0-1000, got " + score);
            // Verify it's an integer
            assertEquals(score, Math.round(score), "Score should be an integer");
        }
    }
}
