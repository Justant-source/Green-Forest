package com.vgc.service.timeroom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomSuspicionServiceTest {

    private static final ObjectMapper M = new ObjectMapper();

    /** 기억의 조각 배치: 심볼 쌍 (0,11) (1,10) (2,15) (3,8) (4,13) (5,12) (6,9) (7,14). */
    private static final List<Integer> LAYOUT = List.of(3, 1, 5, 0, 2, 7, 4, 6, 0, 4, 1, 3, 7, 2, 6, 5);

    private static JsonNode json(String s) throws Exception {
        return M.readTree(s);
    }

    private static List<Integer> ints(int... v) {
        List<Integer> out = new ArrayList<>();
        for (int x : v) out.add(x);
        return out;
    }

    private static List<int[]> rows(int[][] r) {
        List<int[]> out = new ArrayList<>();
        for (int[] x : r) out.add(x);
        return out;
    }

    // ===== 기억의 조각 =====

    @Test
    void memoryCards_humanFourteenMovesIsNotFlagged() throws Exception {
        // 사람: 6번 실패 뒤집기로 카드를 먼저 익힌 뒤 8쌍 전부 기억으로 맞춤 -> 14회, 처음 보는 쌍 맞춤 0회
        List<Integer> flips = ints(0, 1, 2, 4, 5, 6, 7, 8, 9, 10, 12, 13, 0, 11, 1, 10, 2, 15, 3, 8, 4, 13, 5, 12, 6, 9, 7, 14);
        TimeRoomSuspicionService.MemoryCardsStats s = TimeRoomSuspicionService.analyzeMemoryCards(LAYOUT, flips);
        assertTrue(s.completed());
        assertEquals(14, s.moves());
        assertEquals(0, s.blindMatches());

        String flipsJson = M.writeValueAsString(flips);
        JsonNode audit = json("{\"serverElapsedMs\":41000,\"clientElapsedMs\":40500,\"begun\":true,"
            + "\"submission\":{\"flips\":" + flipsJson + ",\"clientElapsedMs\":40500}}");
        TimeRoomSuspicionService.AttemptEval eval = TimeRoomSuspicionService.evaluateAttempt("MEMORY_CARDS", LAYOUT, audit);
        assertTrue(eval.flags().isEmpty(), "flags=" + eval.flags());
    }

    /** 문서화: 11회 이하로 완주하면 처음 보는 쌍 맞춤이 구조적으로 2회 이상 생긴다(카드 16장 소진 개수 논리). */
    @Test
    void memoryCards_elevenMovesForcesTwoBlindMatches() throws Exception {
        List<Integer> flips = ints(0, 1, 0, 11, 2, 4, 1, 10, 5, 6, 3, 8, 2, 15, 4, 13, 5, 12, 6, 9, 7, 14);
        TimeRoomSuspicionService.MemoryCardsStats s = TimeRoomSuspicionService.analyzeMemoryCards(LAYOUT, flips);
        assertTrue(s.completed());
        assertEquals(11, s.moves());
        assertEquals(2, s.blindMatches());
        JsonNode audit = json("{\"serverElapsedMs\":41000,\"begun\":true,\"submission\":{\"flips\":"
            + M.writeValueAsString(flips) + "}}");
        // 11회 완주는 사람도 가능: 처음 보는 쌍 수만으로는 표시하지 않는다(증거로만 남김)
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("MEMORY_CARDS", LAYOUT, audit).flags().isEmpty());
    }

    @Test
    void memoryCards_nineMovesHasSixBlindMatches() {
        // 9회 완주 (실패 1회 + 매치 8회): 처음 보는 쌍 6회 (하한 6)
        List<Integer> flips = ints(0, 1, 0, 11, 1, 10, 2, 15, 3, 8, 4, 13, 5, 12, 6, 9, 7, 14);
        TimeRoomSuspicionService.MemoryCardsStats s = TimeRoomSuspicionService.analyzeMemoryCards(LAYOUT, flips);
        assertTrue(s.completed());
        assertEquals(9, s.moves());
        assertEquals(6, s.blindMatches());
    }

    @Test
    void memoryCards_botEightMovesAllBlindIsHigh() throws Exception {
        List<Integer> flips = ints(3, 8, 0, 11, 1, 10, 2, 15, 4, 13, 5, 12, 6, 9, 7, 14);
        TimeRoomSuspicionService.MemoryCardsStats s = TimeRoomSuspicionService.analyzeMemoryCards(LAYOUT, flips);
        assertEquals(8, s.moves());
        assertEquals(8, s.blindMatches());

        JsonNode audit = json("{\"serverElapsedMs\":4200,\"clientElapsedMs\":4180,\"begun\":true,"
            + "\"submission\":{\"flips\":[3,8,0,11,1,10,2,15,4,13,5,12,6,9,7,14],\"clientElapsedMs\":4180}}");
        TimeRoomSuspicionService.AttemptEval eval = TimeRoomSuspicionService.evaluateAttempt("MEMORY_CARDS", LAYOUT, audit);
        assertTrue(eval.flags().contains("MC_MOVES_LE8"));
        assertEquals("HIGH", TimeRoomSuspicionService.CODE_LEVEL.get("MC_MOVES_LE8"));
        assertEquals(8, eval.evidence().get("blindMatches"));
    }

    @Test
    void memoryCards_invalidOrMissingLayoutDoesNotComplete() {
        assertFalse(TimeRoomSuspicionService.analyzeMemoryCards(null, ints(0, 1)).completed());
        assertFalse(TimeRoomSuspicionService.analyzeMemoryCards(LAYOUT, ints(0, 0)).completed());
        assertFalse(TimeRoomSuspicionService.analyzeMemoryCards(LAYOUT, ints(3, 8, 3, 8)).completed());
    }

    // ===== 시간의 숫자판 =====

    @Test
    void numberGrid_wrongTapsCountedAndCompletion() {
        List<Integer> taps = new ArrayList<>();
        for (int i = 1; i <= 25; i++) taps.add(i);
        taps.add(3, 7); // 오답 한 번 삽입
        TimeRoomSuspicionService.NumberGridStats s = TimeRoomSuspicionService.analyzeNumberGrid(taps);
        assertTrue(s.completed());
        assertEquals(1, s.wrongTaps());
        assertFalse(TimeRoomSuspicionService.analyzeNumberGrid(List.of(1, 2, 4)).completed());
    }

    @Test
    void numberGrid_fastCompletionIsHighUnder8sAndMediumUnder10s() throws Exception {
        List<Integer> taps = new ArrayList<>();
        for (int i = 1; i <= 25; i++) taps.add(i);
        String tapsJson = M.writeValueAsString(taps);
        JsonNode fast = json("{\"serverElapsedMs\":6000,\"begun\":true,\"submission\":{\"taps\":" + tapsJson + "}}");
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("NUMBER_GRID", null, fast).flags().contains("NG_UNDER_8S"));

        JsonNode mid = json("{\"serverElapsedMs\":9000,\"begun\":true,\"submission\":{\"taps\":" + tapsJson + "}}");
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("NUMBER_GRID", null, mid).flags().contains("NG_UNDER_10S"));

        JsonNode human = json("{\"serverElapsedMs\":21000,\"begun\":true,\"submission\":{\"taps\":" + tapsJson + "}}");
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("NUMBER_GRID", null, human).flags().isEmpty());
    }

    // ===== 초침 멈추기 =====

    @Test
    void stopWatch_exactTenSecondsAndClientGap() throws Exception {
        assertTrue(TimeRoomSuspicionService.isExactTenSeconds(10_000.0));
        assertTrue(TimeRoomSuspicionService.isExactTenSeconds(9_981.0));
        assertFalse(TimeRoomSuspicionService.isExactTenSeconds(9_970.0));
        assertFalse(TimeRoomSuspicionService.isExactTenSeconds(null));

        JsonNode bot = json("{\"serverElapsedMs\":10400,\"clientElapsedMs\":10001,\"begun\":true,\"submission\":{\"clientElapsedMs\":10001}}");
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("STOP_WATCH", null, bot).flags().contains("SW_EXACT_10S"));

        JsonNode gap = json("{\"serverElapsedMs\":12000,\"clientElapsedMs\":9000,\"begun\":true,\"submission\":{\"clientElapsedMs\":9000}}");
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("STOP_WATCH", null, gap).flags().contains("CLIENT_GAP_GT1500MS"));

        JsonNode human = json("{\"serverElapsedMs\":9600,\"clientElapsedMs\":9412,\"begun\":true,\"submission\":{\"clientElapsedMs\":9412}}");
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("STOP_WATCH", null, human).flags().isEmpty());
    }

    @Test
    void notBegun_isFlagged() throws Exception {
        JsonNode audit = json("{\"serverElapsedMs\":9600,\"clientElapsedMs\":9412,\"begun\":false,\"submission\":{\"clientElapsedMs\":9412}}");
        assertTrue(TimeRoomSuspicionService.evaluateAttempt("STOP_WATCH", null, audit).flags().contains("NOT_BEGUN"));
    }

    // ===== 입력 로그 =====

    @Test
    void inputs_humanLogIsNotFlagged() {
        // 사람: 간격 301~980ms 불규칙, 위치 분산, 모두 신뢰 입력
        int[] gaps = {412, 655, 301, 980, 533, 470, 720, 395, 610, 888, 350, 505, 690, 420, 575, 310, 760, 480, 640, 365, 920, 455, 530, 400};
        int[] xs = {12, 88, 30, 70, 5, 95, 50, 40, 60, 20, 80, 10, 90, 35, 65, 25, 75, 15, 85, 45, 55, 33, 66, 99, 12};
        int[] ys = {80, 20, 60, 40, 10, 90, 50, 70, 30, 85, 15, 45, 55, 25, 75, 65, 35, 5, 95, 48, 52, 11, 88, 42, 80};
        int[][] r = new int[gaps.length + 1][];
        int t = 1000;
        r[0] = new int[]{t, xs[0], ys[0], 1};
        for (int i = 0; i < gaps.length; i++) {
            t += gaps[i];
            r[i + 1] = new int[]{t, xs[i + 1], ys[i + 1], 1};
        }
        TimeRoomSuspicionService.InputStats st = TimeRoomSuspicionService.analyzeInputs(rows(r), 0);
        assertEquals(0, st.untrustedCount());
        assertEquals(301L, st.minGapMs());
        assertTrue(st.gapCv() > TimeRoomSuspicionService.IN_CV_LIMIT, "cv=" + st.gapCv());
        assertTrue(TimeRoomSuspicionService.inputFlags(st).isEmpty());
    }

    @Test
    void inputs_botLogIsFlagged() {
        // 봇: 간격 200ms 고정, 일부 비신뢰 입력, 전부 중앙
        int[][] r = new int[12][];
        for (int i = 0; i < r.length; i++) {
            r[i] = new int[]{1000 + i * 200, 50, 50, i % 4 == 0 ? 0 : 1};
        }
        TimeRoomSuspicionService.InputStats st = TimeRoomSuspicionService.analyzeInputs(rows(r), 0);
        assertEquals(3, st.untrustedCount());
        List<String> flags = TimeRoomSuspicionService.inputFlags(st);
        assertTrue(flags.contains("IN_UNTRUSTED"));
        assertTrue(flags.contains("IN_CV_LT008"));
        assertTrue(flags.contains("IN_CENTER_ONLY"));
        assertFalse(flags.contains("IN_GAP_LT60MS"));
    }

    @Test
    void inputs_shortGapAndUnknownPositions() {
        int[][] r = {{100, -1, -1, 1}, {140, -1, -1, 1}, {900, 20, 30, 1}};
        TimeRoomSuspicionService.InputStats st = TimeRoomSuspicionService.analyzeInputs(rows(r), 0);
        assertEquals(40L, st.minGapMs());
        assertEquals(1, st.knownPos());
        assertEquals(List.of("IN_GAP_LT60MS"), TimeRoomSuspicionService.inputFlags(st));
    }

    @Test
    void inputs_absentOrTruncatedLegacySubmissionHasNoInputFlags() throws Exception {
        JsonNode legacy = json("{\"serverElapsedMs\":6000,\"begun\":true,\"submission\":{\"taps\":[1,2,3]}}");
        TimeRoomSuspicionService.AttemptEval e = TimeRoomSuspicionService.evaluateAttempt("NUMBER_GRID", null, legacy);
        assertEquals(false, e.evidence().get("inputsPresent"));
        assertEquals(false, e.evidence().get("inputsDropped"));

        JsonNode truncated = json("{\"serverElapsedMs\":6000,\"begun\":true,\"submission\":{\"truncated\":true,\"size\":5000}}");
        TimeRoomSuspicionService.AttemptEval t = TimeRoomSuspicionService.evaluateAttempt("NUMBER_GRID", null, truncated);
        assertEquals(true, t.evidence().get("inputsDropped"));
        assertFalse(t.flags().contains("IN_UNTRUSTED"));
    }

    @Test
    void botNumberGridWithUntrustedInputsIsHigh() throws Exception {
        List<Integer> taps = new ArrayList<>();
        for (int i = 1; i <= 25; i++) taps.add(i);
        String inputsJson = "[[1000,50,50,0],[1200,50,50,0],[1400,50,50,0]]";
        JsonNode bot = json("{\"serverElapsedMs\":7000,\"begun\":true,\"submission\":{\"taps\":"
            + M.writeValueAsString(taps) + ",\"inputs\":" + inputsJson + ",\"untrusted\":3}}");
        List<String> flags = TimeRoomSuspicionService.evaluateAttempt("NUMBER_GRID", null, bot).flags();
        assertTrue(flags.contains("NG_UNDER_8S"));
        assertTrue(flags.contains("IN_UNTRUSTED"));
    }

    // ===== 점령전 =====

    @Test
    void territory_humanHasNoSnipesOrStretch() {
        List<TimeRoomSuspicionService.Hold> holds = new ArrayList<>();
        long[] times = {0, 95_000, 240_000, 610_000, 700_000, 1_400_000};
        for (int i = 0; i < times.length; i++) {
            holds.add(new TimeRoomSuspicionService.Hold(i, 1L, 1_000_000L + times[i]));
        }
        holds.add(new TimeRoomSuspicionService.Hold(0, 2L, 1_000_000L + 15_000)); // 잠금 종료 5초 뒤: 스나이프 아님
        Map<Long, TimeRoomSuspicionService.TerritoryStats> stats = TimeRoomSuspicionService.analyzeTerritory(holds);
        assertEquals(0, stats.get(1L).snipeCount());
        assertEquals(0, stats.get(2L).snipeCount());
        assertEquals(6, stats.get(1L).claimCount());
        assertTrue(stats.get(1L).longestStretchMs() < TimeRoomSuspicionService.TR_STRETCH_MIN_MS);
    }

    @Test
    void territory_snipeWindowBoundaries() {
        long t0 = 5_000_000L;
        List<TimeRoomSuspicionService.Hold> holds = List.of(
            new TimeRoomSuspicionService.Hold(7, 1L, t0),
            new TimeRoomSuspicionService.Hold(7, 2L, t0 + 10_050),     // 잠금 종료 후 50ms: 스나이프
            new TimeRoomSuspicionService.Hold(8, 1L, t0),
            new TimeRoomSuspicionService.Hold(8, 2L, t0 + 9_999),      // 잠금 종료 전: 스나이프 아님
            new TimeRoomSuspicionService.Hold(9, 1L, t0),
            new TimeRoomSuspicionService.Hold(9, 2L, t0 + 10_250)      // 250ms: 창 밖
        );
        Map<Long, TimeRoomSuspicionService.TerritoryStats> stats = TimeRoomSuspicionService.analyzeTerritory(holds);
        assertEquals(1, stats.get(2L).snipeCount());
    }

    @Test
    void territory_botFixedIntervalAndLongStretch() {
        // 봇: 9분 간격 25회 -> 연속 활동 3.6시간, 간격 변동계수 0
        List<TimeRoomSuspicionService.Hold> holds = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            holds.add(new TimeRoomSuspicionService.Hold(i, 9L, 1_000_000L + i * 9L * 60_000L));
        }
        TimeRoomSuspicionService.TerritoryStats s = TimeRoomSuspicionService.analyzeTerritory(holds).get(9L);
        assertEquals(25, s.claimCount());
        assertTrue(s.longestStretchMs() >= TimeRoomSuspicionService.TR_STRETCH_MIN_MS);
        assertEquals(0.0, s.intervalCv(), 1e-9);
        assertEquals(0, s.snipeCount());
    }

    @Test
    void counters_recordWithoutThrowingAndSnapshot() {
        TimeRoomSuspicionService svc = new TimeRoomSuspicionService(null, null, null);
        svc.recordClaimCall(3L, 42L, true);
        svc.recordClaimCall(3L, 42L, false);
        svc.recordRejectedClaim(3L, 42L);
        svc.recordBoardGet(3L, 42L);
        svc.recordBoardGet(3L, 42L);
        TimeRoomSuspicionService.CounterSnapshot c = svc.snapshot(3L, 42L);
        assertEquals(2, c.claimCalls());
        assertEquals(1, c.untrustedClaims());
        assertEquals(1, c.rejectedClaims());
        assertEquals(2, c.boardGets());
        assertEquals(0, svc.snapshot(3L, 99L).claimCalls());
    }

    @Test
    void serverSignals_countDistinctIpsAndAgents_andAfterEnd() {
        TimeRoomSuspicionService svc = new TimeRoomSuspicionService(null, null, null);
        svc.recordClaimCall(3L, 42L, false, "1.1.1.1", "UA-A", false);
        svc.recordClaimCall(3L, 42L, false, "1.1.1.1", "UA-A", false);
        svc.recordClaimCall(3L, 42L, false, "2.2.2.2", "UA-B", true);
        svc.recordClaimCall(3L, 42L, true, "3.3.3.3", "UA-C", true);

        TimeRoomSuspicionService.ServerSignals sig = svc.serverSignals(3L, 42L);
        assertEquals(3, sig.distinctIps());
        assertEquals(3, sig.distinctUserAgents());
        assertEquals(2, sig.afterEndClaims());
        assertEquals(4, svc.snapshot(3L, 42L).claimCalls());
        assertEquals(1, svc.snapshot(3L, 42L).untrustedClaims()); // 클라이언트 보고값은 별도 집계
        assertEquals(0, svc.serverSignals(3L, 99L).distinctIps());
    }

    @Test
    void serverSignals_distinctValuesAreBounded() {
        TimeRoomSuspicionService svc = new TimeRoomSuspicionService(null, null, null);
        for (int i = 0; i < 500; i++) {
            svc.recordClaimCall(3L, 42L, false, "10.0.0." + i, "UA-" + i + "-" + "x".repeat(400), false);
        }
        TimeRoomSuspicionService.ServerSignals sig = svc.serverSignals(3L, 42L);
        assertEquals(TimeRoomSuspicionService.MAX_DISTINCT_PER_USER, sig.distinctIps());
        assertEquals(TimeRoomSuspicionService.MAX_DISTINCT_PER_USER, sig.distinctUserAgents());
        assertEquals(TimeRoomSuspicionService.CLAIM_WINDOW, sig.callSamples()); // 링 버퍼 상한
    }

    @Test
    void counters_mapIsBounded_whenFlooded() {
        TimeRoomSuspicionService svc = new TimeRoomSuspicionService(null, null, null);
        int over = TimeRoomSuspicionService.MAX_COUNTERS + 50;
        for (int i = 0; i < over; i++) svc.recordBoardGet((long) i, 1L);
        // 상한 이후의 새 키는 기록되지 않는다(메모리 무한 증가 방지)
        assertEquals(0, svc.snapshot((long) (over - 1), 1L).boardGets());
        assertEquals(1, svc.snapshot(0L, 1L).boardGets());
    }

    @Test
    void untrustedClaimIsOnlyMediumNow() {
        assertEquals("MEDIUM", TimeRoomSuspicionService.CODE_LEVEL.get("TR_UNTRUSTED_CLAIM"));
        assertTrue(TimeRoomSuspicionService.reasonOf("TR_UNTRUSTED_CLAIM", Map.of("untrustedClaims", 2)).contains("클라이언트 보고"));
        assertTrue(TimeRoomSuspicionService.reasonOf("TR_AFTER_END_CLAIMS", Map.of("afterEndClaims", 5)).contains("서버 관측"));
    }

    // ===== 공통 =====

    @Test
    void reasonsCarryNumbersAndLevelsAreFixed() {
        String r = TimeRoomSuspicionService.reasonOf("MC_MOVES_LE8", Map.of("moves", 8));
        assertTrue(r.contains("8"));
        assertEquals("HIGH", TimeRoomSuspicionService.CODE_LEVEL.get("TR_SNIPE_GE10"));
        assertEquals("MEDIUM", TimeRoomSuspicionService.CODE_LEVEL.get("TR_POLL_RATE_GT120"));
    }

    @Test
    void nullAuditIsNoSignal() {
        TimeRoomSuspicionService.AttemptEval e = TimeRoomSuspicionService.evaluateAttempt("MEMORY_CARDS", LAYOUT, null);
        assertTrue(e.flags().isEmpty());
        assertEquals(true, e.evidence().get("auditMissing"));
    }
}
