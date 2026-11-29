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
    void calculateScore_zero_error_should_return_1000() {
        assertThat(StopWatchQuestHandler.calculateScore(0.0)).isEqualTo(1000);
    }

    @Test
    void calculateScore_100ms_error_should_return_900() {
        // e=100: 1000 - 100*(100/100)^2 = 1000 - 100 = 900
        assertThat(StopWatchQuestHandler.calculateScore(100.0)).isEqualTo(900);
    }

    @Test
    void calculateScore_50ms_error_should_return_975() {
        // e=50: 1000 - 100*(50/100)^2 = 1000 - 100*0.25 = 1000 - 25 = 975
        assertThat(StopWatchQuestHandler.calculateScore(50.0)).isEqualTo(975);
    }

    @Test
    void calculateScore_200ms_error_should_be_around_258() {
        // e=200: 900*exp(-(200-100)/80) = 900*exp(-1.25) ≈ 258
        int score = StopWatchQuestHandler.calculateScore(200.0);
        assertThat(score).isBetween(255, 260);
    }

    @Test
    void calculateScore_300ms_error_should_be_around_74() {
        // e=300: 900*exp(-(300-100)/80) = 900*exp(-2.5) ≈ 74
        int score = StopWatchQuestHandler.calculateScore(300.0);
        assertThat(score).isBetween(70, 78);
    }

    @Test
    void calculateScore_500ms_error_should_be_around_6() {
        // e=500: 900*exp(-(500-100)/80) = 900*exp(-5) ≈ 6
        int score = StopWatchQuestHandler.calculateScore(500.0);
        assertThat(score).isBetween(3, 10);
    }

    @Test
    void calculateScore_clamped_to_zero_minimum() {
        // very large error should clamp to 0
        int score = StopWatchQuestHandler.calculateScore(10000.0);
        assertThat(score).isEqualTo(0);
    }

    @Test
    void calculateScore_clamped_to_1000_maximum() {
        // should never exceed 1000
        int score = StopWatchQuestHandler.calculateScore(0.0);
        assertThat(score).isEqualTo(1000);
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
        assertThat(score).isEqualTo(900);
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
        assertThat(score).isEqualTo(975);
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
        assertThat(score).isBetween(255, 260);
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
        assertThat(score).isEqualTo(975);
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
        // Arrange: server 10.100s, client 5.000s (cheating: client much faster)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, serverEnd, new HashMap<>()
        );

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 5000L); // way too fast (outside plausible range)

        // Act
        int score = handler.score(ctx, submission);

        // Assert (should fall back to server elapsed of 100ms error = 900)
        assertThat(score).isEqualTo(900);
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
        assertThat(score).isEqualTo(900);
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
        assertThat(score).isEqualTo(975);
    }

    @Test
    void score_allows_client_up_to_3000ms_slower_due_to_latency() {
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

        // Assert (should use client elapsed: 3100ms error ≈ 0 -> should be very low)
        int score3s = handler.score(ctx, submission);
        assertThat(score3s).isLessThan(10); // very high error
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
        assertThat(score).isEqualTo(900);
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
        assertThat(score).isEqualTo(900);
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
        assertThat(score).isEqualTo(900);
    }

    @Test
    void key_and_metadata_should_be_correct() {
        assertThat(handler.key()).isEqualTo("STOP_WATCH");
        assertThat(handler.title()).isEqualTo("초침 멈추기");
        assertThat(handler.type()).isEqualTo("MINIGAME");
        assertThat(handler.retryable()).isTrue();
    }
}
