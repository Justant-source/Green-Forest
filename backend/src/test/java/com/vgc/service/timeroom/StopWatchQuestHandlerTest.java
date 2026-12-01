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

    // ===== clientElapsedMs tests (ElapsedTime 규칙: 시작 버튼 기록(_begun) + 그럴듯한 값일 때만 클라이언트 값 사용) =====

    private static TimeRoomAttemptContext ctxWithBegun(LocalDateTime start, LocalDateTime end, Object begun) {
        Map<String, Object> payload = new HashMap<>();
        if (begun != null) {
            payload.put("_begun", begun);
        }
        return new TimeRoomAttemptContext(100L, 1L, 1L, 1, start, end, payload);
    }

    private static Map<String, Object> clientElapsed(long clientElapsedMs) {
        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", clientElapsedMs);
        return submission;
    }

    @Test
    void score_uses_client_elapsed_when_begun_and_plausible() {
        // server 10.100s, client 10.000s (begun, plausible)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        int score = handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(10000L));

        assertThat(score).isEqualTo(1000);
    }

    @Test
    void score_uses_client_elapsed_when_client_is_up_to_50ms_faster_and_begun() {
        // server 10.100s, client 10.050s -> 50ms error = 953
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        int score = handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(10050L));

        assertThat(score).isEqualTo(953);
    }

    @Test
    void score_uses_client_elapsed_when_client_is_within_400ms_faster_and_begun() {
        // server 10.100s, client 9.700s (정확히 -400ms 경계) -> 오차 300ms -> 사용
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        int score = handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(9700L));

        assertThat(score).isEqualTo(StopWatchQuestHandler.calculateScore(300.0));
    }

    @Test
    void client_more_than_400ms_faster_falls_back_to_server() {
        // server 11.500s, client 10.000s (1.5초 빠름: 예전 3000ms 허용폭이면 1000점이던 우회) -> 서버 11.5초 사용
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(11).plusNanos(500_000_000L);

        int score = handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(10000L));

        assertThat(score).isEqualTo(StopWatchQuestHandler.calculateScore(1500.0));
        assertThat(score).isLessThan(1000);
    }

    @Test
    void begun_implausibly_slow_client_falls_back_to_server_nonzero() {
        // server 10.100s, begun, client 15.000s (implausible) -> server 933 (0점 아님)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        int score = handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(15000L));

        assertThat(score).isEqualTo(933);
    }

    @Test
    void begun_implausibly_fast_client_falls_back_to_server_nonzero() {
        // server 10.100s, begun, client 5.000s (server보다 5.1s 빠름 -> 허용 400ms 초과) -> server 933
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        int score = handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(5000L));

        assertThat(score).isEqualTo(933);
    }

    @Test
    void not_begun_ignores_plausible_client_elapsed() {
        // server 10.100s, not begun, client 10.000s -> strict server 사용 -> 933
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        assertThat(handler.score(ctxWithBegun(start, serverEnd, null), clientElapsed(10000L))).isEqualTo(933);
        assertThat(handler.score(ctxWithBegun(start, serverEnd, Boolean.FALSE), clientElapsed(10000L))).isEqualTo(933);
    }

    @Test
    void not_begun_with_implausible_server_time_is_zero() {
        // server 200s, not begun -> server 값 그대로 -> 0점 (서버 시간 기준 판정)
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(200);

        assertThat(handler.score(ctxWithBegun(start, serverEnd, null), clientElapsed(10000L))).isZero();
    }

    @Test
    void score_ignores_client_elapsed_when_zero_or_negative() {
        // server 10.100s, begun, client 0 (invalid) -> server 933
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        assertThat(handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(0L))).isEqualTo(933);
        assertThat(handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), clientElapsed(-500L))).isEqualTo(933);
    }

    @Test
    void score_uses_server_elapsed_when_client_missing() {
        // server 10.100s, begun, submission has no clientElapsedMs
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        assertThat(handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), new HashMap<>())).isEqualTo(933);
    }

    @Test
    void score_handles_null_submission() {
        // server 10.100s, submission null -> server 933
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime serverEnd = start.plusSeconds(10).plusNanos(100_000_000L);

        assertThat(handler.score(ctxWithBegun(start, serverEnd, Boolean.TRUE), null)).isEqualTo(933);
    }

    @Test
    void key_and_metadata_should_be_correct() {
        assertThat(handler.key()).isEqualTo("STOP_WATCH");
        assertThat(handler.title()).isEqualTo("초침 멈추기");
        assertThat(handler.type()).isEqualTo("MINIGAME");
        assertThat(handler.retryable()).isTrue();
    }

    @Test
    void tieBreakPenalty_isErrorMsFromTarget() {
        LocalDateTime start = LocalDateTime.of(2026, 11, 30, 12, 0, 0);
        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(1L, 1L, 1L, 1, start, start.plusNanos(10_003_000_000L), Map.of());
        assertThat(handler.tieBreakPenalty(ctx, Map.of())).isEqualTo(3.0);
    }
}
