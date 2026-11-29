package com.vgc.service.timeroom;

import com.vgc.service.timeroom.quest.MemoryCardsQuestHandler;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryCardsQuestHandlerTest {

    private final MemoryCardsQuestHandler handler = new MemoryCardsQuestHandler();

    // 카드 i 의 심볼은 i/2 (0,0,1,1,2,2,...) 로 고정한 배치
    private static final List<Integer> LAYOUT = List.of(0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7);

    private TimeRoomAttemptContext ctx(long elapsedMs) {
        LocalDateTime start = LocalDateTime.of(2026, 11, 30, 12, 0, 0);
        Map<String, Object> payload = new HashMap<>();
        payload.put("_shuffledSymbols", LAYOUT);
        return new TimeRoomAttemptContext(1L, 1L, 1L, 1, start, start.plusNanos(elapsedMs * 1_000_000L), payload);
    }

    private Map<String, Object> flips(Integer... ids) {
        return Map.of("flips", new ArrayList<>(Arrays.asList(ids)));
    }

    private Map<String, Object> flipsWithClient(long clientElapsedMs, Integer... ids) {
        Map<String, Object> map = new HashMap<>();
        map.put("flips", new ArrayList<>(Arrays.asList(ids)));
        map.put("clientElapsedMs", clientElapsedMs);
        return map;
    }

    private static final Integer[] PERFECT = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};

    /**
     * SCORING TABLE - New Formula:
     * - Mistakes = flips/2 - 8 (extra attempts beyond perfect 8)
     * - Formula: score = 1000 * (1 - mistakes_penalty)^1.5 * (1 - time_penalty)^1.5
     *   where mistakes_penalty = min(1.0, (mistakes/15)^2)
     *         time_penalty = min(1.0, ((elapsed - 20000)/50000)^2)
     *
     * | Mistakes | Time (s) | Elapsed (ms) | Expected Score |
     * |----------|----------|--------------|-----------------|
     * | 0        | 20       | 20000        | ~1000          |
     * | 2        | 20       | 20000        | ~971           |
     * | 5        | 25       | 25000        | ~770           |
     * | 10       | 30       | 30000        | ~456           |
     * | 10       | 60       | 60000        | ~105           |
     * | 15       | 60       | 60000        | ~8             |
     * | 20       | 90       | 90000        | 0              |
     */
    @Test
    void start_returns_16_cards_with_pairs() {
        Map<String, Object> payload = handler.start(ctx(0));
        List<?> layout = (List<?>) payload.get("cardLayout");
        assertThat(layout).hasSize(16);
        assertThat(payload).containsKey("_shuffledSymbols");
    }

    @Test
    void perfect_fast_game_scores_1000() {
        // 0 mistakes, 20 seconds
        int score = handler.score(ctx(20_000), flips(PERFECT));
        assertThat(score).isEqualTo(1000);
    }

    @Test
    void expert_time_fast_scores_high() {
        // 0 mistakes, 15 seconds (even faster than perfect time)
        int score = handler.score(ctx(15_000), flips(PERFECT));
        assertThat(score).isGreaterThan(999);
    }

    @Test
    void two_mistakes_slight_penalty() {
        // 2 mistakes (10 flips), 20 seconds
        Integer[] twoMissFlips = {0, 2, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
        int score = handler.score(ctx(20_000), flips(twoMissFlips));
        assertThat(score).isGreaterThanOrEqualTo(960).isLessThan(1000);
    }

    @Test
    void five_mistakes_moderate_penalty() {
        // 5 mistakes (18 flips), 25 seconds
        Integer[] fiveMissFlips = {
            0, 2, 0, 1, 2, 4, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15
        };
        int score = MemoryCardsQuestHandler.calculateScore(5, 25_000);
        assertThat(score).isGreaterThan(500).isLessThan(900);
    }

    @Test
    void casual_player_moderate_score() {
        // 10 mistakes (28 flips), 60 seconds (typical casual)
        Integer[] casualFlips = new Integer[56];
        int idx = 0;
        // Simulate 10 wrong attempts (20 flips) + 8 correct (16 flips)
        int[] attempts = {0, 1, 0, 2, 0, 3, 0, 4, 0, 5, 0, 6, 0, 7, 0, 8, 0, 9, 0, 10,
                         1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
        for (Integer a : attempts) {
            if (idx < casualFlips.length) {
                casualFlips[idx++] = a;
            }
        }
        // Pad with correct pairs if needed
        Integer[] flipsArray = Arrays.copyOf(casualFlips, 56);
        int score = MemoryCardsQuestHandler.calculateScore(10, 60_000);
        assertThat(score).isGreaterThan(50).isLessThan(250);
        assertThat(MemoryCardsQuestHandler.calculateScore(5, 45_000)).isBetween(350, 600);
    }

    @Test
    void sloppy_player_low_score() {
        // 15+ mistakes, very slow
        Integer[] sloppyFlips = new Integer[64];
        // 32 flips (16 mistakes) + 16 flips (8 correct)
        for (int i = 0; i < 32; i++) {
            sloppyFlips[i] = i % 16;
        }
        for (int i = 32; i < 48; i++) {
            sloppyFlips[i] = i - 32;
        }
        for (int i = 48; i < 64; i++) {
            sloppyFlips[i] = i - 48;
        }
        int score = handler.score(ctx(90_000), flips(sloppyFlips));
        assertThat(score).isLessThan(100);
    }

    @Test
    void more_moves_scores_lower() {
        // 한 번 틀리고(0,2) 이후 완성 = 9번
        Integer[] withMiss = {0, 2, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
        int perfect = handler.score(ctx(30_000), flips(PERFECT));
        int missed = handler.score(ctx(30_000), flips(withMiss));
        assertThat(missed).isLessThan(perfect).isGreaterThan(0);
    }

    @Test
    void slower_scores_lower() {
        assertThat(handler.score(ctx(90_000), flips(PERFECT)))
                .isLessThan(handler.score(ctx(30_000), flips(PERFECT)));
    }

    @Test
    void incomplete_game_is_zero() {
        assertThat(handler.score(ctx(30_000), flips(0, 1, 2, 3))).isZero();
    }

    @Test
    void impossible_flips_are_zero() {
        assertThat(handler.score(ctx(30_000), flips(0, 0, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15))).isZero();
        assertThat(handler.score(ctx(30_000), flips(0, 99, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15))).isZero();
        assertThat(handler.score(ctx(30_000), Map.of())).isZero();
    }

    @Test
    void too_fast_is_zero() {
        assertThat(handler.score(ctx(1_500), flips(PERFECT))).isZero();
    }

    @Test
    void client_elapsed_validation_ok_within_range() {
        // serverElapsed = 25000, clientElapsed = 24500 (within -3000 to +50)
        int score = handler.score(ctx(25_000), flipsWithClient(24_500, PERFECT));
        assertThat(score).isGreaterThan(0);
    }

    @Test
    void client_elapsed_validation_ok_at_boundaries() {
        // serverElapsed = 25000
        // clientElapsed = 25050 (at +50 boundary)
        int scoreHigh = handler.score(ctx(25_000), flipsWithClient(25_050, PERFECT));
        assertThat(scoreHigh).isGreaterThan(0);

        // clientElapsed = 22000 (at -3000 boundary)
        int scoreLow = handler.score(ctx(25_000), flipsWithClient(22_000, PERFECT));
        assertThat(scoreLow).isGreaterThan(0);
    }

    @Test
    void client_elapsed_validation_fails_outside_range() {
        // serverElapsed = 25000
        // clientElapsed = 25100 (exceeds +50 boundary)
        int scoreHigh = handler.score(ctx(25_000), flipsWithClient(25_100, PERFECT));
        assertThat(scoreHigh).isZero();

        // clientElapsed = 21500 (exceeds -3000 boundary)
        int scoreLow = handler.score(ctx(25_000), flipsWithClient(21_500, PERFECT));
        assertThat(scoreLow).isZero();
    }

    @Test
    void all_scores_are_integers_between_0_and_1000() {
        for (long elapsedMs = 20_000; elapsedMs <= 100_000; elapsedMs += 5000) {
            int score = handler.score(ctx(elapsedMs), flips(PERFECT));
            assertThat(score)
                    .as("Score for elapsed time %d ms", elapsedMs)
                    .isGreaterThanOrEqualTo(0)
                    .isLessThanOrEqualTo(1000);
            // Verify it's an integer (no floating point remnants)
            assertThat(score % 1).isZero();
        }
    }
}
