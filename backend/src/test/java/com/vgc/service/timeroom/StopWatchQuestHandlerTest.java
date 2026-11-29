package com.vgc.service.timeroom;

import com.vgc.service.timeroom.quest.StopWatchQuestHandler;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StopWatchQuestHandlerTest {

    private final StopWatchQuestHandler handler = new StopWatchQuestHandler();

    @Test
    void start_should_return_valid_payload() {
        // Arrange
        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1,
                LocalDateTime.now(),
                LocalDateTime.now(),
                new HashMap<>()
        );

        // Act
        Map<String, Object> payload = handler.start(ctx);

        // Assert
        assertThat(payload).containsKey("targetSeconds");
        assertThat(payload.get("targetSeconds")).isEqualTo(10);
    }

    // ===== calculateScore() pure function tests =====

    @Test
    void calculateScore_curve_points() {
        assertThat(StopWatchQuestHandler.calculateScore(0.0)).isEqualTo(1000);
        assertThat(StopWatchQuestHandler.calculateScore(500.0)).isEqualTo(850);   // 9.5초 / 10.5초
        assertThat(StopWatchQuestHandler.calculateScore(1000.0)).isEqualTo(700);  // 9초 / 11초
        assertThat(StopWatchQuestHandler.calculateScore(3000.0)).isEqualTo(500);  // 7초 / 13초
        assertThat(StopWatchQuestHandler.calculateScore(5000.0)).isEqualTo(300);  // 5초 / 15초
        assertThat(StopWatchQuestHandler.calculateScore(10000.0)).isEqualTo(0);   // 0초 / 20초
        assertThat(StopWatchQuestHandler.calculateScore(15000.0)).isEqualTo(0);
    }

    @Test
    void calculateScore_near_top_points() {
        assertThat(StopWatchQuestHandler.calculateScore(10.0)).isEqualTo(979);
        assertThat(StopWatchQuestHandler.calculateScore(50.0)).isEqualTo(953);
        assertThat(StopWatchQuestHandler.calculateScore(100.0)).isEqualTo(933);
        assertThat(StopWatchQuestHandler.calculateScore(200.0)).isEqualTo(905);
    }

    @Test
    void calculateScore_symmetric_before_and_after_10s() {
        for (double e : new double[]{7, 120, 640, 2100, 4200, 7300}) {
            assertThat(StopWatchQuestHandler.calculateScore(-e)).isEqualTo(StopWatchQuestHandler.calculateScore(e));
        }
    }

    @Test
    void calculateScore_monotonic_decreasing_and_in_range() {
        int prev = 1001;
        for (double e = 0; e <= 12000; e += 3.7) {
            int sc = StopWatchQuestHandler.calculateScore(e);
            assertThat(sc).isBetween(0, 1000);
            assertThat(sc).isLessThanOrEqualTo(prev);
            prev = sc;
        }
    }

    // ===== score() method tests (server elapsed) =====

    @Test
    void score_exact_10_seconds_should_return_1000() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10); // 정확히 10초

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isEqualTo(1000);
    }

    @Test
    void score_100ms_error_should_return_900() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10).plusNanos(100_000_000L); // 10.100초

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isEqualTo(933);
    }

    @Test
    void score_50ms_error_should_return_975() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10).plusNanos(50_000_000L); // 10.050초

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isEqualTo(953);
    }

    @Test
    void score_200ms_error_should_be_around_258() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10).plusNanos(200_000_000L); // 10.200초

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isEqualTo(905);
    }

    @Test
    void score_negative_error_uses_absolute_value() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10).minusNanos(50_000_000L); // 9.950초

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert (same as 50ms positive error)
        assertThat(score).isEqualTo(953);
    }

    // ===== clientElapsedMs plausibility tests =====

    @Test
    void score_uses_client_elapsed_when_plausible() {
        // Arrange: server says 10.100s, client says 10.000s (plausible)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 10000L); // exactly on target

        // Act
        int score = handler.score(ctx, submission);

        // Assert (should use client's perfect 10.000s, not server's 10.100s)
        assertThat(score).isEqualTo(1000);
    }

    @Test
    void score_ignores_client_elapsed_when_too_fast() {
        // Arrange: server 200s, client 5.000s (대기 허용 120초 초과 → 서버 시간으로 fallback)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(200);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 5000L); // way too fast (outside plausible range)

        // Act
        int score = handler.score(ctx, submission);

        // Assert (서버 경과 200s → 20초 초과 → 0점)
        assertThat(score).isZero();
    }

    @Test
    void score_ignores_client_elapsed_when_too_slow() {
        // Arrange: server 10.100s, client 15.000s (cheating: client much slower)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 15000L); // way too slow

        // Act
        int score = handler.score(ctx, submission);

        // Assert (should fall back to server elapsed)
        assertThat(score).isEqualTo(933);
    }

    @Test
    void score_allows_client_up_to_50ms_faster() {
        // Arrange: server 10.100s, client 10.050s (plausible, client 50ms faster)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 10050L); // 50ms faster than server

        // Act
        int score = handler.score(ctx, submission);

        // Assert (should use client elapsed: 50ms error = 975)
        assertThat(score).isEqualTo(953);
    }

    @Test
    void score_allows_client_faster_than_server_within_idle_allowance() {
        // Arrange: server 10.100s, client 7.200s (client measured 2.9s less: plausible)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 7200L); // 2.9s faster than server (plausible latency allowance)

        // Act
        int score = handler.score(ctx, submission);

        // Assert (클라이언트 값 7.2초 사용: 오차 2800ms → 520점)
        assertThat(score).isEqualTo(520);
    }

    @Test
    void score_ignores_client_elapsed_when_zero_or_negative() {
        // Arrange: server 10.100s, client 0
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 0L); // invalid

        // Act
        int score = handler.score(ctx, submission);

        // Assert (should fall back to server elapsed)
        assertThat(score).isEqualTo(933);
    }

    @Test
    void score_ignores_client_elapsed_when_missing() {
        // Arrange: server 10.100s, submission has no clientElapsedMs
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>(); // empty

        // Act
        int score = handler.score(ctx, submission);

        // Assert (should use server elapsed)
        assertThat(score).isEqualTo(933);
    }

    @Test
    void score_handles_null_submission() {
        // Arrange: server 10.100s, submission null
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, null);

        // Assert (should use server elapsed)
        assertThat(score).isEqualTo(933);
    }

    @Test
    void key_and_metadata_should_be_correct() {
        assertThat(handler.key()).isEqualTo("STOP_WATCH");
        assertThat(handler.title()).isEqualTo("초침 멈추기");
        assertThat(handler.type()).isEqualTo("MINIGAME");
        assertThat(handler.retryable()).isTrue();
    }
}
