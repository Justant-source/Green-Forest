package com.vgc.service.timeroom;

import com.vgc.service.timeroom.quest.MemoryCardsQuestHandler;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MemoryCardsQuestHandlerTest {

    private final MemoryCardsQuestHandler handler = new MemoryCardsQuestHandler();

    // 카드 i 의 심볼은 i/2 (0,0,1,1,2,2,...) 로 고정한 배치
    private static final List<Integer> LAYOUT = List.of(0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7);

    private TimeRoomAttemptContext ctx(long elapsedMs) {
        return ctx(elapsedMs, null);
    }

    /** begun: null 이면 _begun 키 없음(미시작), 아니면 그 값을 그대로 넣는다. */
    private TimeRoomAttemptContext ctx(long elapsedMs, Boolean begun) {
        LocalDateTime start = LocalDateTime.of(2026, 11, 30, 12, 0, 0);
        Map<String, Object> payload = new HashMap<>();
        payload.put("_shuffledSymbols", LAYOUT);
        if (begun != null) {
            payload.put("_begun", begun);
        }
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
        // 클라이언트가 받는 키에는 배치가 없다(정답 노출 방지). 서버 전용 키에만 있다.
        assertThat(payload).doesNotContainKey("cardLayout");
        assertThat(payload.get("cardCount")).isEqualTo(16);
        assertThat(payload.get("eventId")).isEqualTo(1L);
        List<?> layout = (List<?>) payload.get("_shuffledSymbols");
        assertThat(layout).hasSize(16);
        assertThat(payload.get("_flips")).isEqualTo(List.of());
        for (String k : payload.keySet()) {
            if (!k.startsWith("_")) assertThat(String.valueOf(payload.get(k))).doesNotContain(String.valueOf(layout));
        }
    }

    @Test
    void perfect_8_moves_within_15_seconds_is_1000() {
        assertThat(MemoryCardsQuestHandler.calculateScore(0, 0)).isEqualTo(1000);
        assertThat(MemoryCardsQuestHandler.calculateScore(0, 15_000)).isEqualTo(1000);
        assertThat(handler.score(ctx(15_000), flips(PERFECT))).isEqualTo(1000);
    }

    @Test
    void time_costs_one_point_per_half_second_after_15s() {
        assertThat(MemoryCardsQuestHandler.calculateScore(0, 15_500)).isEqualTo(999);
        assertThat(MemoryCardsQuestHandler.calculateScore(0, 25_000)).isEqualTo(980);
        assertThat(handler.score(ctx(30_000), flips(PERFECT))).isEqualTo(970);
    }

    @Test
    void each_extra_move_costs_10() {
        assertThat(MemoryCardsQuestHandler.calculateScore(1, 0)).isEqualTo(990);
        // 12회(초과 4) · 30초 = 1000 - 40 - 30 = 930
        assertThat(MemoryCardsQuestHandler.calculateScore(4, 30_000)).isEqualTo(930);
    }

    @Test
    void realistic_players_land_between_500_and_1000() {
        // 보통: 20회(초과 12) · 60초 = 1000 - 120 - 90 = 790
        assertThat(MemoryCardsQuestHandler.calculateScore(12, 60_000)).isEqualTo(790);
        // 느린 편: 30회(초과 22) · 90초 = 1000 - 220 - 150 = 630
        assertThat(MemoryCardsQuestHandler.calculateScore(22, 90_000)).isEqualTo(630);
        // 운 좋은 편: 11회 · 25초 = 1000 - 30 - 20 = 950
        assertThat(MemoryCardsQuestHandler.calculateScore(3, 25_000)).isEqualTo(950);
    }

    @Test
    void score_never_negative() {
        assertThat(MemoryCardsQuestHandler.calculateScore(200, 900_000)).isZero();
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
    void begun_plausible_client_elapsed_is_used() {
        // serverElapsed = 25000, begun, clientElapsed = 24500 (within -1000 .. +50) -> 1000 - 2*9.5 = 981
        assertThat(handler.score(ctx(25_000, true), flipsWithClient(24_500, PERFECT))).isEqualTo(981);
        // client 25050 (+50 boundary) -> 1000 - 2*10.05 = 979.9 -> 980
        assertThat(handler.score(ctx(25_000, true), flipsWithClient(25_050, PERFECT))).isEqualTo(980);
        // client 24000 (-1000 boundary) -> 1000 - 2*9 = 982
        assertThat(handler.score(ctx(25_000, true), flipsWithClient(24_000, PERFECT))).isEqualTo(982);
    }

    @Test
    void begun_implausible_client_elapsed_falls_back_to_server_not_zero() {
        // serverElapsed = 25000. client 25100 (> +50) or 23500 (< -1000) -> server 25000 -> 980 (0점 아님)
        assertThat(handler.score(ctx(25_000, true), flipsWithClient(25_100, PERFECT))).isEqualTo(980);
        assertThat(handler.score(ctx(25_000, true), flipsWithClient(23_500, PERFECT))).isEqualTo(980);
    }

    @Test
    void slow_mobile_network_still_scores_when_client_lags_server_by_more_than_window() {
        // 느린 네트워크: 서버 측정 30초, 클라이언트 측정 25초(서버보다 5초 짧음 -> 허용폭 1초 초과)
        // 이전 구현은 0점. 새 규칙은 서버 값 30초 사용 -> 1000 - 2*15 = 970
        int score = handler.score(ctx(30_000, true), flipsWithClient(25_000, PERFECT));
        assertThat(score).isEqualTo(970);
    }

    @Test
    void not_begun_ignores_client_elapsed() {
        // not begun: 클라이언트 값(24500)이 그럴듯해도 서버 값 25000 사용 -> 980
        assertThat(handler.score(ctx(25_000, false), flipsWithClient(24_500, PERFECT))).isEqualTo(980);
        assertThat(handler.score(ctx(25_000), flipsWithClient(24_500, PERFECT))).isEqualTo(980);
    }

    @Test
    void server_too_short_is_zero_even_with_begun_client() {
        // 실제 사용 경과시간 기준 최소 시간 검증: 서버 2s, 클라이언트 5s(허용폭 초과) -> 서버 2s 사용 -> 0
        assertThat(handler.score(ctx(2_000, true), flipsWithClient(5_000, PERFECT))).isZero();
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

    @Test
    void tieBreakPenalty_bothPerfect1000_fasterIsLower() {
        // 둘 다 15초 안(무감점)이라 1000점이지만 원기록은 다르다
        assertThat(handler.score(ctx(8000), flips(PERFECT))).isEqualTo(1000);
        assertThat(handler.score(ctx(14000), flips(PERFECT))).isEqualTo(1000);
        assertThat(handler.tieBreakPenalty(ctx(8000), flips(PERFECT))).isCloseTo(16.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(handler.tieBreakPenalty(ctx(14000), flips(PERFECT))).isCloseTo(28.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(handler.tieBreakPenalty(ctx(8000), flips(0, 1))).isNull();   // 0점 제출은 비교 불가
    }

    // ===== 서버 뒤집기 기록(_flips) 기준 채점 =====

    private static final long T0_MS = LocalDateTime.of(2026, 11, 30, 12, 0, 0)
            .toInstant(java.time.ZoneOffset.UTC).toEpochMilli();

    /** 서버 기록 payload: begin 시각 = T0, 각 flip 은 gapMs 간격(첫 flip 은 gapMs 후). */
    private Map<String, Object> recordedPayload(long gapMs, Integer... ids) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("_shuffledSymbols", LAYOUT);
        List<Object> rec = new ArrayList<>();
        long t = T0_MS;
        for (Integer id : ids) {
            t += gapMs;
            rec.add(new ArrayList<>(List.of(id, t)));
        }
        payload.put("_flips", rec);
        return payload;
    }

    private TimeRoomAttemptContext recordedCtx(Map<String, Object> payload) {
        LocalDateTime start = LocalDateTime.of(2026, 11, 30, 12, 0, 0);
        return new TimeRoomAttemptContext(1L, 1L, 1L, 1, start, start.plusSeconds(500), payload);
    }

    @Test
    void server_record_is_used_and_client_flips_and_elapsed_are_ignored() {
        // 16 flips, 1.5초 간격 -> 마지막 flip 24초 후. 클라이언트가 가짜 flips/시간을 보내도 무시된다.
        Map<String, Object> payload = recordedPayload(1500, PERFECT);
        Map<String, Object> forged = new HashMap<>();
        forged.put("flips", new ArrayList<>(Arrays.asList(0, 1)));
        forged.put("clientElapsedMs", 100L);
        // 24초: 1000 - 2*9 = 982
        assertThat(handler.score(recordedCtx(payload), forged)).isEqualTo(982);
        assertThat(handler.tieBreakPenalty(recordedCtx(payload), forged)).isCloseTo(48.0, org.assertj.core.api.Assertions.within(1e-9));
    }

    @Test
    void server_record_incomplete_or_too_fast_is_zero() {
        assertThat(handler.score(recordedCtx(recordedPayload(1500, 0, 1, 2, 3)), Map.of())).isZero();
        // 마지막 flip 이 begin 후 1.6초 -> 최소 시간 3초 미만
        assertThat(handler.score(recordedCtx(recordedPayload(100, PERFECT)), Map.of())).isZero();
    }

    @Test
    void canonicalSubmission_replaces_client_flips_with_server_record() {
        Map<String, Object> payload = recordedPayload(1500, PERFECT);
        Map<String, Object> canon = handler.canonicalSubmission(recordedCtx(payload),
                Map.of("flips", List.of(5, 6), "inputs", List.of()));
        assertThat(canon.get("flips")).isEqualTo(Arrays.asList(PERFECT));
        assertThat(canon.get("flipsServerRecorded")).isEqualTo(true);
        assertThat(canon).containsKey("inputs");
        // 기록 없는 과거 시도는 그대로
        assertThat(handler.canonicalSubmission(ctx(1000), flips(0, 1))).isEqualTo(flips(0, 1));
    }

    @Test
    void applyFlip_records_order_and_reports_match() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("_shuffledSymbols", LAYOUT);
        payload.put("_flips", new ArrayList<>());

        var f0 = MemoryCardsQuestHandler.applyFlip(payload, 0, 0, 1000L);
        assertThat(f0.symbol()).isEqualTo(0);
        assertThat(f0.matched()).isNull();
        var f1 = MemoryCardsQuestHandler.applyFlip(payload, 2, 1, 1100L);   // 심볼 1 != 0
        assertThat(f1.symbol()).isEqualTo(1);
        assertThat(f1.matched()).isFalse();
        var f2 = MemoryCardsQuestHandler.applyFlip(payload, 0, 2, 1200L);   // 다시 첫 카드로 0
        var f3 = MemoryCardsQuestHandler.applyFlip(payload, 1, 3, 1300L);   // 심볼 0 == 0
        assertThat(f3.matched()).isTrue();
        assertThat(((List<?>) payload.get("_flips"))).hasSize(4);

        // 이미 맞춘 카드 / 범위 밖 / 순서 어긋남
        assertThatThrownBy(() -> MemoryCardsQuestHandler.applyFlip(payload, 0, 4, 1400L)).hasMessageContaining("409");
        assertThatThrownBy(() -> MemoryCardsQuestHandler.applyFlip(payload, 16, 4, 1400L)).hasMessageContaining("400");
        assertThatThrownBy(() -> MemoryCardsQuestHandler.applyFlip(payload, 4, 9, 1400L)).hasMessageContaining("409");
    }

    @Test
    void applyFlip_same_request_retry_is_idempotent_and_does_not_double_record() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("_shuffledSymbols", LAYOUT);
        payload.put("_flips", new ArrayList<>());
        MemoryCardsQuestHandler.applyFlip(payload, 4, 0, 1000L);
        var again = MemoryCardsQuestHandler.applyFlip(payload, 4, 0, 1500L);   // 응답 유실 후 재시도
        assertThat(again.symbol()).isEqualTo(2);
        assertThat(((List<?>) payload.get("_flips"))).hasSize(1);
        // 첫 카드를 다시 누르는 것(seq 가 다음 번호)은 중복 뒤집기로 거부
        assertThatThrownBy(() -> MemoryCardsQuestHandler.applyFlip(payload, 4, 1, 1600L)).hasMessageContaining("409");
    }

    @Test
    void full_server_game_scores_via_recorded_flips() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("_shuffledSymbols", LAYOUT);
        payload.put("_flips", new ArrayList<>());
        long t = T0_MS;
        int seq = 0;
        for (Integer id : PERFECT) {
            t += 1500;
            MemoryCardsQuestHandler.applyFlip(payload, id, seq++, t);
        }
        assertThat(handler.score(recordedCtx(payload), Map.of())).isEqualTo(982);
    }
}
