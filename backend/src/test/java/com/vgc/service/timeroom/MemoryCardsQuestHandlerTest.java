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

    private static final Integer[] PERFECT = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};

    @Test
    void start_returns_16_cards_with_pairs() {
        Map<String, Object> payload = handler.start(ctx(0));
        List<?> layout = (List<?>) payload.get("cardLayout");
        assertThat(layout).hasSize(16);
        assertThat(payload).containsKey("_shuffledSymbols");
    }

    @Test
    void perfect_fast_game_scores_high() {
        assertThat(handler.score(ctx(25_000), flips(PERFECT))).isGreaterThan(900);
    }

    @Test
    void more_moves_scores_lower() {
        // 한 번 틀리고(0,2) 이후 완성 = 9번
        Integer[] withMiss = {0, 2, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
        int perfect = handler.score(ctx(40_000), flips(PERFECT));
        int missed = handler.score(ctx(40_000), flips(withMiss));
        assertThat(missed).isLessThan(perfect).isGreaterThan(0);
    }

    @Test
    void slower_scores_lower() {
        assertThat(handler.score(ctx(120_000), flips(PERFECT)))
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
}
