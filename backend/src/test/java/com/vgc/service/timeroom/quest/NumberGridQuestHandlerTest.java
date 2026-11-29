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
 * 점수 계산 공식: 경과시간 기반
 * - 5초 미만: 0 (매크로)
 * - 15초 이내: 1000
 * - 15~60초: 선형 감소
 * - 60초 이상: 0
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

        // 15초 이내에 완성
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10);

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
    void testScoreLinearDecay() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 37.5초 (중간값: 15초와 60초의 중앙) -> 약 500점
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusNanos((long) (37500) * 1_000_000L);

        List<Integer> taps = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            taps.add(i);
        }

        TimeRoomAttemptContext ctxScore = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, start, end, payload
        );
        Map<String, Object> submission = Map.of("taps", taps, "completed", true);

        int score = handler.score(ctxScore, submission);
        assertTrue(score > 400 && score < 600); // 대략 500 근처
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
    void testScoreTimeout() {
        TimeRoomAttemptContext ctxStart = new TimeRoomAttemptContext(
            1L, 1L, 1L, 1, LocalDateTime.now(), LocalDateTime.now(), Map.of()
        );
        Map<String, Object> payload = handler.start(ctxStart);

        // 90초 (타임아웃)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(90);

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
}
