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

    @Test
    void score_exact_10_seconds_should_return_maximum() {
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
    void score_half_second_error_should_return_high_score() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(10).plusNanos((long) (500) * 1_000_000L); // 10.5초

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isGreaterThan(700).isLessThan(1000);
    }

    @Test
    void score_one_second_error_should_return_medium_score() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(11); // 11초 (1초 오차)

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isEqualTo(500); // 1000ms / 2000ms * 1000 = 500
    }

    @Test
    void score_one_second_early_should_return_medium_score() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(9); // 9초 (1초 오차)

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isEqualTo(500); // 오차는 절댓값
    }

    @Test
    void score_two_seconds_error_should_return_zero() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(12); // 12초 (2초 오차)

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isZero();
    }

    @Test
    void score_way_too_fast_should_return_zero() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(5); // 5초 (5초 오차)

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isZero();
    }

    @Test
    void score_way_too_slow_should_return_zero() {
        // Arrange
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusSeconds(20); // 20초 (10초 오차)

        TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(
                100L, 1L, 1L, 1, start, end, new HashMap<>()
        );

        // Act
        int score = handler.score(ctx, new HashMap<>());

        // Assert
        assertThat(score).isZero();
    }

    @Test
    void key_and_metadata_should_be_correct() {
        assertThat(handler.key()).isEqualTo("STOP_WATCH");
        assertThat(handler.title()).isEqualTo("초침 멈추기");
        assertThat(handler.type()).isEqualTo("MINIGAME");
        assertThat(handler.retryable()).isTrue();
    }
}
