package com.vgc.service.timeroom;

import com.vgc.util.AppTime;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.timeroom.TimeRoomAttempt;
import com.vgc.entity.timeroom.TimeRoomCellHold;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 시간의 방 봇 의심 리포트 (관리자 전용, 읽기 전용 분석).
 *
 * - 시도 감사 데이터(start_payload 의 "_audit")와 점령 이력(time_room_cell_holds)을 읽어 신호를 계산한다.
 * - 게임 경로에는 관여하지 않는다. 점수·시상·제출 로직을 바꾸지 않는다.
 * - 메모리 카운터(재시작 시 소실)는 claim/board 호출에서 O(1) 로 증가하며, 실패해도 게임 요청을 막지 않는다.
 * - 신호 계산 함수는 모두 static 순수 함수라 단위 테스트가 가능하다.
 */
@Service
public class TimeRoomSuspicionService {
    private static final Logger log = LoggerFactory.getLogger(TimeRoomSuspicionService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static final Set<String> QUEST_KEYS = Set.of("MEMORY_CARDS", "STOP_WATCH", "NUMBER_GRID", "TERRITORY");

    // ===== 임계값 (이름 있는 상수) =====
    /** 기억의 조각: 완주 뒤집기 횟수(쌍) 이하면 HIGH / MEDIUM. 최소 8회가 완벽 플레이. */
    static final int MC_MOVES_HIGH = 8;
    static final int MC_MOVES_MEDIUM = 9;
    /** 기억의 조각: 처음 보는 카드끼리 한 번에 맞힌 횟수 (한 시도 안). 사람 기대치 0~1. */
    static final int MC_BLIND_HIGH = 3;
    static final int MC_BLIND_MEDIUM = 2;
    /** 초침 멈추기: 목표 10000ms 와의 허용 오차. */
    static final long SW_TARGET_MS = 10_000;
    static final long SW_EXACT_TOLERANCE_MS = 20;
    /** 초침 멈추기: 정확히 맞춘 시도가 이 횟수 이상이면 사용자 HIGH. */
    static final int SW_EXACT_REPEAT_HIGH = 2;
    /** 초침 멈추기: 서버 경과 - 클라이언트 경과 가 이 값 초과면 MEDIUM (CLIENT_GAP). */
    static final long SW_CLIENT_GAP_MS = 1500;
    /** 시간의 숫자판: 완주 시간 미만이면 HIGH / MEDIUM. */
    static final long NG_FAST_HIGH_MS = 8_000;
    static final long NG_FAST_MEDIUM_MS = 10_000;
    /** 입력 로그: 연속 입력 간격이 이 값 미만이면 MEDIUM. */
    static final long IN_MIN_GAP_MS = 60;
    /** 입력 로그: 간격 수가 이 값 이상이고 변동계수가 아래 값 미만이면 MEDIUM. */
    static final int IN_CV_MIN_GAPS = 10;
    static final double IN_CV_LIMIT = 0.08;
    /** 입력 로그: 위치를 아는 입력이 이 개수 이상이고 전부 중앙 밴드(45~55%)면 MEDIUM. */
    static final int IN_CENTER_MIN = 8;
    static final int IN_CENTER_LO = 45;
    static final int IN_CENTER_HI = 55;
    /** 입력 로그 처리 상한 (클라이언트 전송 상한과 동일). */
    static final int IN_MAX = 200;
    /** 퀘스트 시도 횟수가 이 값 초과면 MEDIUM. */
    static final int ATTEMPTS_LIMIT = 40;
    /** 점령전: 칸 잠금(10초) 종료 직후 이 시간(ms) 안의 claim 을 "스나이프"로 본다. */
    static final long TR_LOCK_MS = 10_000;
    static final long TR_SNIPE_WINDOW_MS = 200;
    static final int TR_SNIPE_HIGH = 10;
    static final int TR_SNIPE_MEDIUM = 4;
    /** 점령전: 연속 claim 간격이 이 값 이하면 같은 활동 구간. */
    static final long TR_STRETCH_GAP_MS = 10L * 60_000L;
    /** 점령전: 같은 활동 구간이 이 값 이상 이어지면 MEDIUM. */
    static final long TR_STRETCH_MIN_MS = 3L * 3600_000L;
    /** 점령전: claim 이 이 개수 이상이고 간격 변동계수가 아래 값 미만이면 MEDIUM. */
    static final int TR_CV_MIN_CLAIMS = 20;
    static final double TR_CV_LIMIT = 0.1;
    /** 점령전: 보드 조회 평균(회/분)이 이 값 초과면 MEDIUM (메모리 카운터, 재시작 후 집계). */
    static final double TR_POLL_PER_MIN_LIMIT = 120;

    /** 서버 관측 신호(점령 호출 기준): 서로 다른 IP / User-Agent 가 이 개수 이상이면 MEDIUM. */
    static final int TR_MULTI_IP_MIN = 3;
    static final int TR_MULTI_UA_MIN = 3;
    /** 서버 관측 신호: 이벤트 종료 후에도 점령 호출을 계속한 횟수가 이 값 이상이면 MEDIUM. */
    static final int TR_AFTER_END_MIN = 3;
    /** 서버 관측 신호: 점령 호출 간격(최근 CLAIM_WINDOW 건) 변동계수 판단. 호출이 이 개수 이상 쌓이고 cv 가 아래 값 미만이면 MEDIUM. */
    static final int TR_CALL_CV_MIN = 20;
    static final double TR_CALL_CV_LIMIT = 0.1;
    static final int CLAIM_WINDOW = 32;
    /** 사용자당 보관하는 서로 다른 IP / UA 상한(초과분은 더 늘리지 않는다). */
    static final int MAX_DISTINCT_PER_USER = 16;
    static final int MAX_FIELD_LEN = 160;
    /** 메모리 카운터 상한(이벤트×사용자). 가득 차면 오래된 항목을 정리하고, 그래도 가득이면 새 항목은 기록하지 않는다. */
    static final int MAX_COUNTERS = 20_000;
    static final long COUNTER_IDLE_EVICT_MS = 3_600_000L;
    static final long SWEEP_MIN_INTERVAL_MS = 10_000L;

    // ===== 신호 코드 -> 등급 =====
    static final String HIGH = "HIGH";
    static final String MEDIUM = "MEDIUM";
    static final String NONE = "NONE";

    static final Map<String, String> CODE_LEVEL = Map.ofEntries(
        Map.entry("MC_MOVES_LE8", HIGH),
        Map.entry("MC_MOVES_LE9", MEDIUM),
        Map.entry("MC_BLIND_GE3", HIGH),
        Map.entry("MC_BLIND_GE2", MEDIUM),
        Map.entry("SW_EXACT_10S", MEDIUM),
        Map.entry("SW_EXACT_REPEAT", HIGH),
        Map.entry("CLIENT_GAP_GT1500MS", MEDIUM),
        Map.entry("NG_UNDER_8S", HIGH),
        Map.entry("NG_UNDER_10S", MEDIUM),
        Map.entry("NOT_BEGUN", MEDIUM),
        Map.entry("IN_UNTRUSTED", HIGH),
        Map.entry("IN_GAP_LT60MS", MEDIUM),
        Map.entry("IN_CV_LT008", MEDIUM),
        Map.entry("IN_CENTER_ONLY", MEDIUM),
        Map.entry("ATTEMPTS_OVER_40", MEDIUM),
        Map.entry("TR_SNIPE_GE10", HIGH),
        Map.entry("TR_SNIPE_GE4", MEDIUM),
        Map.entry("TR_STRETCH_GE3H", MEDIUM),
        Map.entry("TR_INTERVAL_CV_LT01", MEDIUM),
        Map.entry("TR_POLL_RATE_GT120", MEDIUM),
        // 클라이언트가 스스로 보고한 값(본문 trusted=false)이라 봇이 쉽게 숨긴다: 약한 신호로만 취급(MEDIUM).
        Map.entry("TR_UNTRUSTED_CLAIM", MEDIUM),
        // 서버가 직접 관측한 신호
        Map.entry("TR_MULTI_IP", MEDIUM),
        Map.entry("TR_MULTI_UA", MEDIUM),
        Map.entry("TR_CALL_CV_LT01", MEDIUM),
        Map.entry("TR_AFTER_END_CLAIMS", MEDIUM)
    );

    private final EntityManager em;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final Map<CounterKey, Counter> counters = new ConcurrentHashMap<>();

    public TimeRoomSuspicionService(EntityManager em, EventRepository eventRepository, UserRepository userRepository) {
        this.em = em;
        this.eventRepository = eventRepository;
        this.userRepository = userRepository;
    }

    // =====================================================================
    // 메모리 카운터 (게임 경로에서 호출. 예외를 던지지 않는다.)
    // =====================================================================

    /** claim 호출 1회(기존 시그니처). 서버 관측 정보 없이 클라이언트 보고 플래그만 기록. */
    public void recordClaimCall(Long eventId, Long userId, boolean untrustedBody) {
        recordClaimCall(eventId, userId, untrustedBody, null, null, false);
    }

    /**
     * claim 호출 1회. clientUntrusted 는 요청 본문 trusted=false (클라이언트 보고, 약한 신호).
     * clientIp / userAgent / afterEventEnd 는 서버가 직접 관측한 값.
     * 임계값을 처음 넘는 순간 구조화 WARN 로그를 남긴다(메모리 카운터는 재시작 시 소실되므로 컨테이너 로그에 증거를 남김).
     */
    public void recordClaimCall(Long eventId, Long userId, boolean clientUntrusted,
                                String clientIp, String userAgent, boolean afterEventEnd) {
        try {
            Counter c = touch(eventId, userId);
            if (c == null) return;
            c.claimCalls.incrementAndGet();
            if (clientUntrusted) c.untrustedClaims.incrementAndGet();
            if (afterEventEnd) c.afterEndClaims.incrementAndGet();
            c.observeClaim(System.currentTimeMillis(), clientIp, userAgent);
            warnOnThreshold(eventId, userId, c);
        } catch (RuntimeException e) {
            log.debug("suspicion counter(claim) skipped: {}", e.toString());
        }
    }

    /** claim 이 4xx 로 거절됨. */
    public void recordRejectedClaim(Long eventId, Long userId) {
        try {
            Counter c = touch(eventId, userId);
            if (c != null) c.rejectedClaims.incrementAndGet();
        } catch (RuntimeException e) {
            log.debug("suspicion counter(rejected) skipped: {}", e.toString());
        }
    }

    /** 보드 GET 1회. */
    public void recordBoardGet(Long eventId, Long userId) {
        try {
            Counter c = touch(eventId, userId);
            if (c != null) c.boardGets.incrementAndGet();
        } catch (RuntimeException e) {
            log.debug("suspicion counter(board) skipped: {}", e.toString());
        }
    }

    /** 카운터 조회/생성. 맵이 상한에 닿으면 오래된 항목을 정리하고, 그래도 가득이면 null(기록 생략). */
    private Counter touch(Long eventId, Long userId) {
        long now = System.currentTimeMillis();
        CounterKey key = new CounterKey(eventId, userId);
        Counter c = counters.get(key);
        if (c == null) {
            if (counters.size() >= MAX_COUNTERS) {
                sweepIdle(now);
                if (counters.size() >= MAX_COUNTERS) return null;
            }
            c = counters.computeIfAbsent(key, k -> new Counter(now));
        }
        c.lastSeenMs = now;
        return c;
    }

    /** 오래 조용한 카운터 제거(최대 10초에 1회). */
    private void sweepIdle(long now) {
        long last = lastSweepMs.get();
        if (now - last < SWEEP_MIN_INTERVAL_MS || !lastSweepMs.compareAndSet(last, now)) return;
        counters.values().removeIf(c -> now - c.lastSeenMs > COUNTER_IDLE_EVICT_MS);
    }

    /** 임계값을 처음 넘는 신호마다 WARN 1회(사용자·신호당). 본문/IP 값은 남기지 않고 개수만 남긴다. */
    private void warnOnThreshold(Long eventId, Long userId, Counter c) {
        ServerSignals sig = c.serverSignals();
        if (sig.distinctIps() >= TR_MULTI_IP_MIN && c.markLogged(1)) {
            log.warn("time-room suspicion signal=TR_MULTI_IP eventId={} userId={} distinctIps={}", eventId, userId, sig.distinctIps());
        }
        if (sig.distinctUserAgents() >= TR_MULTI_UA_MIN && c.markLogged(2)) {
            log.warn("time-room suspicion signal=TR_MULTI_UA eventId={} userId={} distinctUserAgents={}", eventId, userId, sig.distinctUserAgents());
        }
        if (sig.callCv() != null && sig.callSamples() >= TR_CALL_CV_MIN && sig.callCv() < TR_CALL_CV_LIMIT && c.markLogged(4)) {
            log.warn("time-room suspicion signal=TR_CALL_CV_LT01 eventId={} userId={} callCv={} samples={}",
                eventId, userId, round(sig.callCv(), 4), sig.callSamples());
        }
        if (c.afterEndClaims.get() >= TR_AFTER_END_MIN && c.markLogged(8)) {
            log.warn("time-room suspicion signal=TR_AFTER_END_CLAIMS eventId={} userId={} afterEndClaims={}",
                eventId, userId, c.afterEndClaims.get());
        }
        if (c.untrustedClaims.get() > 0 && c.markLogged(16)) {
            log.warn("time-room suspicion signal=TR_UNTRUSTED_CLAIM(client-reported) eventId={} userId={} untrustedClaims={}",
                eventId, userId, c.untrustedClaims.get());
        }
    }

    CounterSnapshot snapshot(Long eventId, Long userId) {
        Counter c = counters.get(new CounterKey(eventId, userId));
        if (c == null) return new CounterSnapshot(0, 0, 0, 0, 0, 0);
        return new CounterSnapshot(c.claimCalls.get(), c.rejectedClaims.get(), c.boardGets.get(),
            c.untrustedClaims.get(), c.firstSeenMs, c.lastSeenMs);
    }

    ServerSignals serverSignals(Long eventId, Long userId) {
        Counter c = counters.get(new CounterKey(eventId, userId));
        return c == null ? new ServerSignals(0, 0, null, 0, 0) : c.serverSignals().withAfterEnd(c.afterEndClaims.get());
    }

    private record CounterKey(Long eventId, Long userId) {}

    /** 해당 이벤트에서 점령 호출이 관측된 사용자 id. */
    private List<Long> counterUserIds(Long eventId) {
        List<Long> out = new ArrayList<>();
        for (Map.Entry<CounterKey, Counter> e : counters.entrySet()) {
            if (eventId.equals(e.getKey().eventId()) && e.getValue().claimCalls.get() > 0) out.add(e.getKey().userId());
        }
        return out;
    }

    private static final class Counter {
        final AtomicLong claimCalls = new AtomicLong();
        final AtomicLong rejectedClaims = new AtomicLong();
        final AtomicLong boardGets = new AtomicLong();
        final AtomicLong untrustedClaims = new AtomicLong();
        final AtomicLong afterEndClaims = new AtomicLong();
        final long firstSeenMs;
        volatile long lastSeenMs;

        // 아래는 lock 으로 보호(점령 호출 경로에서만 접근, 사용자당 소량)
        private final Object lock = new Object();
        private final long[] callTimes = new long[CLAIM_WINDOW];
        private int callCount;       // 누적 호출 수(링 버퍼 위치 계산)
        private final Set<String> ips = new LinkedHashSet<>();
        private final Set<String> userAgents = new LinkedHashSet<>();
        private int loggedMask;

        Counter(long firstSeenMs) {
            this.firstSeenMs = firstSeenMs;
            this.lastSeenMs = firstSeenMs;
        }

        void observeClaim(long nowMs, String ip, String ua) {
            synchronized (lock) {
                callTimes[callCount % CLAIM_WINDOW] = nowMs;
                callCount++;
                addBounded(ips, ip);
                addBounded(userAgents, ua);
            }
        }

        private static void addBounded(Set<String> set, String v) {
            if (v == null || v.isBlank()) return;
            if (set.size() >= MAX_DISTINCT_PER_USER) return; // 상한: 이 이상은 "상한 이상"으로만 표시
            set.add(v.length() > MAX_FIELD_LEN ? v.substring(0, MAX_FIELD_LEN) : v);
        }

        /** 사용자·신호당 1회만 true. */
        boolean markLogged(int bit) {
            synchronized (lock) {
                if ((loggedMask & bit) != 0) return false;
                loggedMask |= bit;
                return true;
            }
        }

        ServerSignals serverSignals() {
            synchronized (lock) {
                int n = Math.min(callCount, CLAIM_WINDOW);
                Double cv = null;
                if (n >= 3) {
                    // 시간순 정렬 복원 후 간격 계산
                    long[] ts = new long[n];
                    int start = callCount > CLAIM_WINDOW ? callCount % CLAIM_WINDOW : 0;
                    for (int i = 0; i < n; i++) ts[i] = callTimes[(start + i) % CLAIM_WINDOW];
                    List<Long> gaps = new ArrayList<>(n - 1);
                    for (int i = 1; i < n; i++) gaps.add(ts[i] - ts[i - 1]);
                    cv = coefficientOfVariation(gaps);
                }
                return new ServerSignals(ips.size(), userAgents.size(), cv, n, 0);
            }
        }
    }

    /**
     * 서버가 직접 관측한 점령 호출 신호. distinct 값은 MAX_DISTINCT_PER_USER 에서 멈춘다.
     * callCv: 최근 호출 간격 변동계수(표본 3개 미만이면 null). 사람은 불규칙, 봇은 거의 일정.
     */
    record ServerSignals(int distinctIps, int distinctUserAgents, Double callCv, int callSamples, long afterEndClaims) {
        ServerSignals withAfterEnd(long n) {
            return new ServerSignals(distinctIps, distinctUserAgents, callCv, callSamples, n);
        }
    }

    private final java.util.concurrent.atomic.AtomicLong lastSweepMs = new java.util.concurrent.atomic.AtomicLong();

    record CounterSnapshot(long claimCalls, long rejectedClaims, long boardGets, long untrustedClaims,
                           long firstSeenMs, long lastSeenMs) {
        /** 활동 구간(분). 최소 1분으로 묶어 짧은 구간의 과대 추정을 막는다. */
        double activeSpanMin() {
            return Math.max(1.0, (lastSeenMs - firstSeenMs) / 60_000.0);
        }
        double boardPollsPerMin() {
            return boardGets / activeSpanMin();
        }
    }

    // =====================================================================
    // 리포트 (관리자 조회)
    // =====================================================================

    @Transactional(readOnly = true)
    public SuspicionReport report(Long eventId, String questKey) {
        if (questKey == null || !QUEST_KEYS.contains(questKey)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "알 수 없는 questKey 입니다.");
        }
        Event event = eventRepository.findById(eventId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));
        List<SuspicionRow> rows = "TERRITORY".equals(questKey)
            ? territoryRows(event)
            : attemptRows(eventId, questKey);

        rows.sort(Comparator
            .comparingInt((SuspicionRow r) -> rank(r.level()))
            .thenComparing(Comparator.comparingInt((SuspicionRow r) -> r.bestScore() == null ? -1 : r.bestScore()).reversed()));
        return new SuspicionReport(questKey, AppTime.isoUtc(AppTime.nowUtc()), rows);
    }

    private List<SuspicionRow> attemptRows(Long eventId, String questKey) {
        List<TimeRoomAttempt> all = em.createQuery(
                "SELECT a FROM TimeRoomAttempt a JOIN FETCH a.user " +
                "WHERE a.eventId = :e AND a.questKey = :q ORDER BY a.user.id, a.attemptNo", TimeRoomAttempt.class)
            .setParameter("e", eventId)
            .setParameter("q", questKey)
            .getResultList();

        Map<Long, List<TimeRoomAttempt>> byUser = new LinkedHashMap<>();
        for (TimeRoomAttempt a : all) {
            byUser.computeIfAbsent(a.getUser().getId(), k -> new ArrayList<>()).add(a);
        }

        List<SuspicionRow> rows = new ArrayList<>();
        for (Map.Entry<Long, List<TimeRoomAttempt>> e : byUser.entrySet()) {
            List<TimeRoomAttempt> attempts = e.getValue();
            User user = attempts.get(0).getUser();
            List<FlaggedAttempt> flagged = new ArrayList<>();
            Integer best = null;
            int submitted = 0, began = 0, inputsPresent = 0, inputsDropped = 0;
            Long minServer = null;
            for (TimeRoomAttempt a : attempts) {
                if (a.getSubmittedAt() == null) continue;
                submitted++;
                if (a.getScore() != null) best = best == null ? a.getScore() : Math.max(best, a.getScore());
                JsonNode root = readRoot(a.getStartPayload());
                JsonNode audit = root == null ? null : root.get("_audit");
                if (audit == null || !audit.isObject()) audit = null;
                AttemptEval eval = evaluateAttempt(questKey, layoutOf(root), audit);
                if (Boolean.TRUE.equals(boolOf(audit, "begun"))) began++;
                if (Boolean.TRUE.equals(eval.evidence().get("inputsPresent"))) inputsPresent++;
                if (Boolean.TRUE.equals(eval.evidence().get("inputsDropped"))) inputsDropped++;
                Long server = longOf(audit, "serverElapsedMs");
                if (server != null) minServer = minServer == null ? server : Math.min(minServer, server);
                if (!eval.flags().isEmpty()) {
                    flagged.add(new FlaggedAttempt(a.getId(), a.getScore(),
                        AppTime.isoUtc(a.getSubmittedAt()), eval.flags(), eval.evidence()));
                }
            }

            Map<String, List<Map<String, Object>>> userCodes = new LinkedHashMap<>();
            if (attempts.size() > ATTEMPTS_LIMIT) {
                userCodes.computeIfAbsent("ATTEMPTS_OVER_40", k -> new ArrayList<>())
                    .add(Map.of("attemptCount", attempts.size()));
            }
            if ("STOP_WATCH".equals(questKey)) {
                long exact = flagged.stream().filter(f -> f.flags().contains("SW_EXACT_10S")).count();
                if (exact >= SW_EXACT_REPEAT_HIGH) {
                    userCodes.computeIfAbsent("SW_EXACT_REPEAT", k -> new ArrayList<>())
                        .add(Map.of("exactCount", exact));
                }
            }

            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("submittedCount", submitted);
            metrics.put("beganCount", began);
            metrics.put("inputsPresentCount", inputsPresent);
            metrics.put("inputsDroppedCount", inputsDropped);
            metrics.put("minServerElapsedMs", minServer);

            rows.add(assemble(user, attempts.size(), best, flagged, userCodes, metrics));
        }
        return rows;
    }

    private List<SuspicionRow> territoryRows(Event event) {
        Long eventId = event.getId();
        LocalTimes t = LocalTimes.of(event, AppTime.nowUtc());
        List<TimeRoomCellHold> holds = em.createQuery(
                "SELECT h FROM TimeRoomCellHold h WHERE h.eventId = :e", TimeRoomCellHold.class)
            .setParameter("e", eventId)
            .getResultList();

        List<Hold> list = new ArrayList<>(holds.size());
        Map<Long, Long> msByUser = new HashMap<>();
        for (TimeRoomCellHold h : holds) {
            long from = toEpochMs(h.getHeldFrom());
            list.add(new Hold(h.getCellIndex(), h.getUserId(), from));
            long to = h.getHeldTo() != null ? toEpochMs(h.getHeldTo()) : toEpochMs(t.cap());
            msByUser.merge(h.getUserId(), Math.max(0L, to - from), Long::sum);
        }
        Map<Long, TerritoryStats> stats = analyzeTerritory(list);
        // 점령 이력은 없지만 서버가 점령 호출을 관측한 사용자(예: 종료 후 계속 호출한 봇)도 후보에 넣는다. 신호가 없으면 아래에서 제외.
        for (Long uid : counterUserIds(eventId)) {
            stats.putIfAbsent(uid, new TerritoryStats(0, 0, 0, null, 0));
        }
        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(msByUser, t.finalized());

        Map<Long, User> users = new HashMap<>();
        for (User u : userRepository.findAllById(stats.keySet())) users.put(u.getId(), u);

        List<SuspicionRow> rows = new ArrayList<>();
        for (Map.Entry<Long, TerritoryStats> e : stats.entrySet()) {
            Long uid = e.getKey();
            TerritoryStats s = e.getValue();
            CounterSnapshot c = snapshot(eventId, uid);
            Map<String, List<Map<String, Object>>> userCodes = new LinkedHashMap<>();
            if (s.snipeCount() >= TR_SNIPE_HIGH) {
                addCode(userCodes, "TR_SNIPE_GE10", Map.of("snipeCount", s.snipeCount()));
            } else if (s.snipeCount() >= TR_SNIPE_MEDIUM) {
                addCode(userCodes, "TR_SNIPE_GE4", Map.of("snipeCount", s.snipeCount()));
            }
            if (s.longestStretchMs() >= TR_STRETCH_MIN_MS) {
                addCode(userCodes, "TR_STRETCH_GE3H", Map.of("longestStretchHours", round(s.longestStretchMs() / 3_600_000.0, 2)));
            }
            if (s.claimCount() >= TR_CV_MIN_CLAIMS && s.intervalCv() != null && s.intervalCv() < TR_CV_LIMIT) {
                addCode(userCodes, "TR_INTERVAL_CV_LT01", Map.of("intervalCv", round(s.intervalCv(), 4), "claimCount", s.claimCount()));
            }
            double polls = c.boardPollsPerMin();
            if (c.untrustedClaims() > 0) {
                addCode(userCodes, "TR_UNTRUSTED_CLAIM", Map.of("untrustedClaims", c.untrustedClaims()));
            }
            ServerSignals sig = serverSignals(eventId, uid);
            if (sig.distinctIps() >= TR_MULTI_IP_MIN) {
                addCode(userCodes, "TR_MULTI_IP", Map.of("distinctIps", sig.distinctIps()));
            }
            if (sig.distinctUserAgents() >= TR_MULTI_UA_MIN) {
                addCode(userCodes, "TR_MULTI_UA", Map.of("distinctUserAgents", sig.distinctUserAgents()));
            }
            if (sig.callCv() != null && sig.callSamples() >= TR_CALL_CV_MIN && sig.callCv() < TR_CALL_CV_LIMIT) {
                addCode(userCodes, "TR_CALL_CV_LT01", Map.of("callCv", round(sig.callCv(), 4), "callSamples", sig.callSamples()));
            }
            if (sig.afterEndClaims() >= TR_AFTER_END_MIN) {
                addCode(userCodes, "TR_AFTER_END_CLAIMS", Map.of("afterEndClaims", sig.afterEndClaims()));
            }
            if (s.claimCount() == 0 && userCodes.isEmpty()) continue; // 이력 없고 신호도 없는 사용자는 목록에서 제외
            if (c.boardGets() > 0 && polls > TR_POLL_PER_MIN_LIMIT) {
                addCode(userCodes, "TR_POLL_RATE_GT120", Map.of("boardPollsPerMin", round(polls, 1)));
            }

            User u = users.get(uid);
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("claimCount", s.claimCount());
            metrics.put("snipeCount", s.snipeCount());
            metrics.put("longestStretchMin", round(s.longestStretchMs() / 60_000.0, 1));
            metrics.put("intervalCv", s.intervalCv() == null ? null : round(s.intervalCv(), 4));
            metrics.put("intervalCount", s.intervalCount());
            metrics.put("holdSeconds", msByUser.getOrDefault(uid, 0L) / 1000);
            Map<String, Object> since = new LinkedHashMap<>();
            since.put("claimCalls", c.claimCalls());
            since.put("rejectedClaims", c.rejectedClaims());
            since.put("untrustedClaims", c.untrustedClaims());
            since.put("boardGets", c.boardGets());
            since.put("boardPollsPerMin", round(polls, 1));
            since.put("activeSpanMin", round(c.activeSpanMin(), 1));
            since.put("note", "메모리 카운터: 서버 재시작 시 0으로 초기화");
            metrics.put("sinceRestart", since);
            // 서버가 직접 관측한 값(IP/UA 는 개수만 노출). untrustedClaims 는 클라이언트 보고라 별도 표시.
            Map<String, Object> observed = new LinkedHashMap<>();
            observed.put("distinctIps", sig.distinctIps());
            observed.put("distinctUserAgents", sig.distinctUserAgents());
            observed.put("callIntervalCv", sig.callCv() == null ? null : round(sig.callCv(), 4));
            observed.put("callSamples", sig.callSamples());
            observed.put("afterEndClaims", sig.afterEndClaims());
            observed.put("note", "서버 관측(메모리, 재시작 시 초기화). 개수 상한 " + MAX_DISTINCT_PER_USER);
            metrics.put("serverObserved", observed);
            metrics.put("clientReported", Map.of("untrustedClaims", c.untrustedClaims(),
                "note", "클라이언트가 스스로 보고한 값(약한 신호)"));

            rows.add(assembleUser(uid, u, 0, scores.get(uid), List.of(), userCodes, metrics));
        }
        return rows;
    }

    private SuspicionRow assemble(User user, int attemptCount, Integer best, List<FlaggedAttempt> flagged,
                                  Map<String, List<Map<String, Object>>> userCodes, Map<String, Object> metrics) {
        return assembleUser(user.getId(), user, attemptCount, best, flagged, userCodes, metrics);
    }

    private SuspicionRow assembleUser(Long uid, User user, int attemptCount, Integer best, List<FlaggedAttempt> flagged,
                                      Map<String, List<Map<String, Object>>> userCodes, Map<String, Object> metrics) {
        // 코드별 증거 모으기: 시도 신호 + 사용자 신호
        Map<String, List<Map<String, Object>>> byCode = new LinkedHashMap<>();
        for (FlaggedAttempt f : flagged) {
            for (String code : f.flags()) {
                byCode.computeIfAbsent(code, k -> new ArrayList<>()).add(f.evidence());
            }
        }
        for (Map.Entry<String, List<Map<String, Object>>> e : userCodes.entrySet()) {
            byCode.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).addAll(e.getValue());
        }

        List<String> codes = new ArrayList<>(byCode.keySet());
        codes.sort(Comparator.comparingInt((String c) -> rank(CODE_LEVEL.getOrDefault(c, NONE))));
        List<String> reasons = new ArrayList<>();
        String level = NONE;
        for (String code : codes) {
            String lv = CODE_LEVEL.getOrDefault(code, NONE);
            level = maxLevel(level, lv);
            List<Map<String, Object>> evs = byCode.get(code);
            String text = reasonOf(code, evs.get(0));
            if (evs.size() > 1 && flagged.stream().anyMatch(f -> f.flags().contains(code))) {
                text += " (해당 " + evs.size() + "회)";
            }
            reasons.add(text);
        }

        String name = user == null ? null : user.getName();
        String nickname = user == null ? null : user.getNickname();
        return new SuspicionRow(uid, nickname, name, attemptCount, best, level, reasons, flagged, metrics);
    }

    // =====================================================================
    // 시도 단위 신호 (순수 함수)
    // =====================================================================

    /** 시도 1건 평가 결과. flags 는 신호 코드 목록, evidence 는 측정값. */
    record AttemptEval(List<String> flags, Map<String, Object> evidence) {}

    /**
     * 시도 1건 평가. audit 은 start_payload 의 "_audit" 객체(없으면 null), layout 은 "_shuffledSymbols"(기억의 조각 전용).
     * 과거 제출(입력 로그 없음)은 입력 신호만 생략된다.
     */
    static AttemptEval evaluateAttempt(String questKey, List<Integer> layout, JsonNode audit) {
        List<String> flags = new ArrayList<>();
        Map<String, Object> ev = new LinkedHashMap<>();
        if (audit == null) {
            ev.put("auditMissing", true);
            return new AttemptEval(flags, ev);
        }
        Long serverMs = longOf(audit, "serverElapsedMs");
        Double clientMs = doubleOf(audit, "clientElapsedMs");
        Boolean begun = boolOf(audit, "begun");
        JsonNode submission = audit.get("submission");
        if (submission != null && !submission.isObject()) submission = null;

        ev.put("serverElapsedMs", serverMs);
        ev.put("clientElapsedMs", clientMs);
        ev.put("begun", begun);
        ev.put("score", intOf(audit, "score"));
        if (Boolean.FALSE.equals(begun)) flags.add("NOT_BEGUN");

        switch (questKey) {
            case "MEMORY_CARDS" -> {
                List<Integer> flips = intList(submission, "flips");
                MemoryCardsStats s = analyzeMemoryCards(layout, flips);
                ev.put("moves", s.moves());
                ev.put("matchedPairs", s.matchedPairs());
                ev.put("blindMatches", s.blindMatches());
                ev.put("completed", s.completed());
                if (s.completed()) {
                    if (s.moves() <= MC_MOVES_HIGH) flags.add("MC_MOVES_LE8");
                    else if (s.moves() <= MC_MOVES_MEDIUM) flags.add("MC_MOVES_LE9");
                }
                // blindMatches 는 증거로만 남긴다: 16장을 다 봐야 끝나므로 11회 이하 완주는 수학적으로 2회 이상이 강제되어
                // 뒤집기 횟수 신호와 중복이고, 빠른 사람을 오탐한다.
            }
            case "NUMBER_GRID" -> {
                NumberGridStats s = analyzeNumberGrid(intList(submission, "taps"));
                ev.put("completed", s.completed());
                ev.put("wrongTaps", s.wrongTaps());
                if (s.completed() && serverMs != null) {
                    if (serverMs < NG_FAST_HIGH_MS) flags.add("NG_UNDER_8S");
                    else if (serverMs < NG_FAST_MEDIUM_MS) flags.add("NG_UNDER_10S");
                }
            }
            case "STOP_WATCH" -> {
                if (isExactTenSeconds(clientMs)) flags.add("SW_EXACT_10S");
                if (clientMs != null) ev.put("deltaFromTargetMs", round(clientMs - SW_TARGET_MS, 1));
                if (serverMs != null && clientMs != null && (serverMs - clientMs) > SW_CLIENT_GAP_MS) {
                    flags.add("CLIENT_GAP_GT1500MS");
                    ev.put("serverMinusClientMs", round(serverMs - clientMs, 1));
                }
            }
            default -> { }
        }

        // 입력 로그 (새 프론트가 보낼 때만 존재)
        boolean truncated = submission != null && submission.path("truncated").asBoolean(false);
        boolean dropped = truncated || (submission != null && submission.path("inputsDropped").asBoolean(false));
        ev.put("inputsDropped", dropped);
        JsonNode inputsNode = submission == null ? null : submission.get("inputs");
        boolean present = inputsNode != null && inputsNode.isArray();
        ev.put("inputsPresent", present);
        if (present) {
            InputStats st = analyzeInputs(parseInputs(inputsNode), intOf(submission, "untrusted", 0));
            ev.put("inputCount", st.count());
            ev.put("untrustedCount", st.untrustedCount());
            ev.put("gapCount", st.gapCount());
            ev.put("minGapMs", st.minGapMs());
            ev.put("gapCv", round(st.gapCv(), 4));
            ev.put("knownPosCount", st.knownPos());
            ev.put("centerPosCount", st.centerPos());
            flags.addAll(inputFlags(st));
        }
        return new AttemptEval(flags, ev);
    }

    // ----- 기억의 조각 -----

    record MemoryCardsStats(int moves, int matchedPairs, int blindMatches, boolean completed) {}

    /**
     * flips 를 서버 배치(layout, 16칸)로 재생한다. 쌍 (x,y) 중 두 카드 모두 이전에 한 번도 뒤집히지 않았고 맞으면 blind 매치.
     * 잘못된 입력이 나오면 거기서 멈추고 completed=false.
     */
    static MemoryCardsStats analyzeMemoryCards(List<Integer> layout, List<Integer> flips) {
        int moves = flips == null ? 0 : flips.size() / 2;
        if (layout == null || layout.size() != 16 || flips == null || flips.size() % 2 != 0) {
            return new MemoryCardsStats(moves, 0, 0, false);
        }
        boolean[] seen = new boolean[16];
        boolean[] matched = new boolean[16];
        int pairs = 0;
        int blind = 0;
        for (int i = 0; i < flips.size(); i += 2) {
            int x = flips.get(i);
            int y = flips.get(i + 1);
            if (x < 0 || x > 15 || y < 0 || y > 15 || x == y || matched[x] || matched[y]) {
                return new MemoryCardsStats(moves, pairs, blind, false);
            }
            if (Objects.equals(layout.get(x), layout.get(y))) {
                if (!seen[x] && !seen[y]) blind++;
                matched[x] = true;
                matched[y] = true;
                pairs++;
            }
            seen[x] = true;
            seen[y] = true;
        }
        return new MemoryCardsStats(moves, pairs, blind, pairs == 8);
    }

    // ----- 시간의 숫자판 -----

    record NumberGridStats(boolean completed, int wrongTaps) {}

    /** 1..25 순서대로 재생. 25까지 완주하면 completed. */
    static NumberGridStats analyzeNumberGrid(List<Integer> taps) {
        if (taps == null) return new NumberGridStats(false, 0);
        int expected = 1;
        int wrong = 0;
        for (Integer v : taps) {
            if (v == null || v < 1 || v > 25) return new NumberGridStats(false, wrong);
            if (v == expected) expected++;
            else wrong++;
        }
        return new NumberGridStats(expected == 26, wrong);
    }

    // ----- 초침 멈추기 -----

    /** 클라이언트 경과가 10000ms ± 20ms 이내. null 이면 false. */
    static boolean isExactTenSeconds(Double clientElapsedMs) {
        return clientElapsedMs != null && Math.abs(clientElapsedMs - SW_TARGET_MS) <= SW_EXACT_TOLERANCE_MS;
    }

    // ----- 입력 로그 -----

    record InputStats(int count, int untrustedCount, int gapCount, Long minGapMs, double gapCv,
                      int knownPos, int centerPos) {}

    /**
     * inputs: 각 원소 int[]{tMs, xPct, yPct, trusted}. untrustedField 는 클라이언트가 보낸 "untrusted" 개수.
     * 위치는 x,y 가 모두 0 이상인 입력만 "위치를 아는 입력"으로 센다.
     */
    static InputStats analyzeInputs(List<int[]> inputs, int untrustedField) {
        int n = Math.min(inputs.size(), IN_MAX);
        int zeroTrusted = 0, known = 0, center = 0;
        List<Long> gaps = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int[] in = inputs.get(i);
            if (in[3] == 0) zeroTrusted++;
            if (in[1] >= 0 && in[2] >= 0) {
                known++;
                if (in[1] >= IN_CENTER_LO && in[1] <= IN_CENTER_HI && in[2] >= IN_CENTER_LO && in[2] <= IN_CENTER_HI) {
                    center++;
                }
            }
            if (i > 0) gaps.add((long) in[0] - (long) inputs.get(i - 1)[0]);
        }
        Long minGap = null;
        double cv = 0;
        if (!gaps.isEmpty()) {
            double mean = 0;
            minGap = Long.MAX_VALUE;
            for (long g : gaps) {
                mean += g;
                minGap = Math.min(minGap, g);
            }
            mean /= gaps.size();
            double var = 0;
            for (long g : gaps) var += (g - mean) * (g - mean);
            double sd = Math.sqrt(var / gaps.size());
            cv = mean > 0 ? sd / mean : 0;
        }
        return new InputStats(n, Math.max(Math.max(0, untrustedField), zeroTrusted), gaps.size(), minGap, cv, known, center);
    }

    /** 입력 통계 -> 신호 코드. */
    static List<String> inputFlags(InputStats s) {
        List<String> flags = new ArrayList<>();
        if (s.untrustedCount() > 0) flags.add("IN_UNTRUSTED");
        if (s.minGapMs() != null && s.minGapMs() < IN_MIN_GAP_MS) flags.add("IN_GAP_LT60MS");
        if (s.gapCount() >= IN_CV_MIN_GAPS && s.gapCv() < IN_CV_LIMIT) flags.add("IN_CV_LT008");
        if (s.knownPos() >= IN_CENTER_MIN && s.centerPos() == s.knownPos()) flags.add("IN_CENTER_ONLY");
        return flags;
    }

    private static List<int[]> parseInputs(JsonNode arr) {
        List<int[]> out = new ArrayList<>();
        if (arr == null || !arr.isArray()) return out;
        for (JsonNode el : arr) {
            if (out.size() >= IN_MAX) break;
            if (!el.isArray() || el.size() < 4) continue;
            if (!(el.get(0).isNumber() && el.get(1).isNumber() && el.get(2).isNumber() && el.get(3).isNumber())) continue;
            out.add(new int[]{el.get(0).asInt(), el.get(1).asInt(), el.get(2).asInt(), el.get(3).asInt()});
        }
        return out;
    }

    // ----- 점령전 -----

    record Hold(int cellIndex, long userId, long heldFromMs) {}

    record TerritoryStats(int claimCount, int snipeCount, long longestStretchMs, Double intervalCv, int intervalCount) {}

    /**
     * 사용자별 점령 신호. 스나이프: 같은 칸의 직전 hold 의 heldFrom + 10초(잠금 종료) 이후 0~200ms 안에 잡은 claim.
     * 활동 구간: 연속 claim 간격 10분 이하로 이어진 최장 길이. 간격 변동계수는 구간 내 간격만 사용.
     */
    static Map<Long, TerritoryStats> analyzeTerritory(List<Hold> holds) {
        List<Hold> byCell = new ArrayList<>(holds);
        byCell.sort(Comparator.comparingInt(Hold::cellIndex).thenComparingLong(Hold::heldFromMs));
        Map<Long, Integer> snipes = new HashMap<>();
        Hold prev = null;
        for (Hold h : byCell) {
            if (prev != null && prev.cellIndex() == h.cellIndex()) {
                long d = h.heldFromMs() - (prev.heldFromMs() + TR_LOCK_MS);
                if (d >= 0 && d <= TR_SNIPE_WINDOW_MS) snipes.merge(h.userId(), 1, Integer::sum);
            }
            prev = h;
        }

        Map<Long, List<Long>> times = new HashMap<>();
        for (Hold h : holds) times.computeIfAbsent(h.userId(), k -> new ArrayList<>()).add(h.heldFromMs());

        Map<Long, TerritoryStats> out = new HashMap<>();
        for (Map.Entry<Long, List<Long>> e : times.entrySet()) {
            List<Long> t = e.getValue();
            t.sort(null);
            long longest = 0;
            long chainStart = t.get(0);
            List<Long> intervals = new ArrayList<>();
            for (int i = 1; i < t.size(); i++) {
                long gap = t.get(i) - t.get(i - 1);
                if (gap > TR_STRETCH_GAP_MS) {
                    chainStart = t.get(i);
                } else {
                    intervals.add(gap);
                }
                longest = Math.max(longest, t.get(i) - chainStart);
            }
            Double cv = intervals.size() >= 2 ? coefficientOfVariation(intervals) : null;
            out.put(e.getKey(), new TerritoryStats(t.size(), snipes.getOrDefault(e.getKey(), 0), longest, cv, intervals.size()));
        }
        return out;
    }

    // ----- 공통 -----

    static double coefficientOfVariation(List<Long> values) {
        double mean = 0;
        for (long v : values) mean += v;
        mean /= values.size();
        if (mean <= 0) return 0;
        double var = 0;
        for (long v : values) var += (v - mean) * (v - mean);
        return Math.sqrt(var / values.size()) / mean;
    }

    /** 신호 코드 -> 사람이 읽는 한국어 사유 (수치 포함). */
    static String reasonOf(String code, Map<String, Object> ev) {
        return switch (code) {
            case "MC_MOVES_LE8" -> String.format("기억의 조각: %s회 뒤집기로 완주 (8회 이하)", ev.get("moves"));
            case "MC_MOVES_LE9" -> String.format("기억의 조각: %s회 뒤집기로 완주 (9회 이하)", ev.get("moves"));
            case "MC_BLIND_GE3" -> String.format("기억의 조각: 처음 보는 카드 쌍을 한 번에 맞힌 횟수 %s회 (기준 3회 이상)", ev.get("blindMatches"));
            case "MC_BLIND_GE2" -> String.format("기억의 조각: 처음 보는 카드 쌍을 한 번에 맞힌 횟수 %s회 (기준 2회 이상)", ev.get("blindMatches"));
            case "SW_EXACT_10S" -> String.format(Locale.ROOT, "초침 멈추기: 클라이언트 경과 %s ms (목표 10000ms ±20ms 이내)", ms(ev.get("clientElapsedMs")));
            case "SW_EXACT_REPEAT" -> String.format("초침 멈추기: 정확히 10.000초(±20ms) 제출 %s회 (기준 2회 이상)", ev.get("exactCount"));
            case "CLIENT_GAP_GT1500MS" -> String.format(Locale.ROOT, "초침 멈추기: 서버 경과보다 클라이언트 경과가 %s ms 짧음 (기준 1500ms 초과)", ms(ev.get("serverMinusClientMs")));
            case "NG_UNDER_8S" -> String.format("시간의 숫자판: 완주 %s ms (8000ms 미만)", ev.get("serverElapsedMs"));
            case "NG_UNDER_10S" -> String.format("시간의 숫자판: 완주 %s ms (10000ms 미만)", ev.get("serverElapsedMs"));
            case "NOT_BEGUN" -> "시작 확인(/begin) 없이 제출";
            case "IN_UNTRUSTED" -> String.format("입력 로그: 비신뢰 입력(isTrusted=false) %s건", ev.get("untrustedCount"));
            case "IN_GAP_LT60MS" -> String.format("입력 로그: 연속 입력 간격 %s ms (60ms 미만 존재)", ev.get("minGapMs"));
            case "IN_CV_LT008" -> String.format(Locale.ROOT, "입력 로그: 입력 간격 변동계수 %s (기준 0.08 미만, 간격 %s개)", fmt(ev.get("gapCv")), ev.get("gapCount"));
            case "IN_CENTER_ONLY" -> String.format("입력 로그: 위치를 아는 입력 %s회 모두 화면 중앙(45~55%%)", ev.get("knownPosCount"));
            case "ATTEMPTS_OVER_40" -> String.format("퀘스트 시도 %s회 (기준 40회 초과)", ev.get("attemptCount"));
            case "TR_SNIPE_GE10" -> String.format("점령전: 칸 잠금 종료 직후 0~200ms 안에 뺏은 횟수 %s회 (기준 10회 이상)", ev.get("snipeCount"));
            case "TR_SNIPE_GE4" -> String.format("점령전: 칸 잠금 종료 직후 0~200ms 안에 뺏은 횟수 %s회 (기준 4회 이상)", ev.get("snipeCount"));
            case "TR_STRETCH_GE3H" -> String.format(Locale.ROOT, "점령전: 10분 간격 이내로 이어진 활동 최장 %s시간 (기준 3시간 이상)", fmt(ev.get("longestStretchHours")));
            case "TR_INTERVAL_CV_LT01" -> String.format(Locale.ROOT, "점령전: 점령 간격 변동계수 %s (기준 0.1 미만, 점령 %s회)", fmt(ev.get("intervalCv")), ev.get("claimCount"));
            case "TR_UNTRUSTED_CLAIM" -> String.format("점령전: [클라이언트 보고] 비신뢰 클릭(isTrusted=false)으로 점령 시도 %s건 (재시작 후 집계, 약한 신호)", ev.get("untrustedClaims"));
            case "TR_MULTI_IP" -> String.format("점령전: [서버 관측] 점령 요청 IP %s종 (기준 3종 이상, 재시작 후 집계)", ev.get("distinctIps"));
            case "TR_MULTI_UA" -> String.format("점령전: [서버 관측] 점령 요청 User-Agent %s종 (기준 3종 이상, 재시작 후 집계)", ev.get("distinctUserAgents"));
            case "TR_CALL_CV_LT01" -> String.format(Locale.ROOT, "점령전: [서버 관측] 점령 요청 간격 변동계수 %s (기준 0.1 미만, 최근 %s건, 재시작 후 집계)", fmt(ev.get("callCv")), ev.get("callSamples"));
            case "TR_AFTER_END_CLAIMS" -> String.format("점령전: [서버 관측] 이벤트 종료 후에도 점령 요청 %s회 (기준 3회 이상, 재시작 후 집계)", ev.get("afterEndClaims"));
            case "TR_POLL_RATE_GT120" -> String.format(Locale.ROOT, "점령전: 보드 조회 평균 %s회/분 (기준 120회 초과, 재시작 후 집계)", fmt(ev.get("boardPollsPerMin")));
            default -> code;
        };
    }

    /** ms 값은 정수로 표시 (10000.0 -> "10000"). */
    private static String ms(Object v) {
        return v instanceof Number n ? String.valueOf(Math.round(n.doubleValue())) : String.valueOf(v);
    }

    private static String fmt(Object v) {
        return v instanceof Double d ? String.format(Locale.ROOT, "%.4g", d) : String.valueOf(v);
    }

    private static void addCode(Map<String, List<Map<String, Object>>> codes, String code, Map<String, Object> ev) {
        codes.computeIfAbsent(code, k -> new ArrayList<>()).add(new LinkedHashMap<>(ev));
    }

    static int rank(String level) {
        return switch (level) {
            case HIGH -> 0;
            case MEDIUM -> 1;
            default -> 2;
        };
    }

    static String maxLevel(String a, String b) {
        return rank(a) <= rank(b) ? a : b;
    }

    static double round(double v, int digits) {
        double p = Math.pow(10, digits);
        return Math.round(v * p) / p;
    }

    private static Long longOf(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v != null && v.isNumber() ? v.asLong() : null;
    }

    private static Double doubleOf(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v != null && v.isNumber() ? v.asDouble() : null;
    }

    private static Boolean boolOf(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v != null && v.isBoolean() ? v.asBoolean() : null;
    }

    private static Integer intOf(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v != null && v.isNumber() ? v.asInt() : null;
    }

    private static int intOf(JsonNode n, String f, int dflt) {
        Integer v = intOf(n, f);
        return v == null ? dflt : v;
    }

    private static List<Integer> intList(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        if (v == null || !v.isArray()) return null;
        List<Integer> out = new ArrayList<>(v.size());
        for (JsonNode el : v) {
            if (!el.isNumber()) return null;
            out.add(el.asInt());
        }
        return out;
    }

    private static List<Integer> layoutOf(JsonNode root) {
        if (root == null) return null;
        JsonNode v = root.get("_shuffledSymbols");
        if (v == null || !v.isArray()) return null;
        List<Integer> out = new ArrayList<>(v.size());
        for (JsonNode el : v) {
            if (!el.isNumber()) return null;
            out.add(el.asInt());
        }
        return out;
    }

    private static JsonNode readRoot(String startPayload) {
        if (startPayload == null || startPayload.isBlank()) return null;
        try {
            return MAPPER.readTree(startPayload);
        } catch (Exception e) {
            return null;
        }
    }

    private static long toEpochMs(java.time.LocalDateTime t) {
        return AppTime.toEpochMs(t);
    }

    /** 이벤트 시각 계산 보조 (cap = min(now, endAt), finalized = now >= endAt). */
    private record LocalTimes(java.time.LocalDateTime cap, boolean finalized) {
        static LocalTimes of(Event event, java.time.LocalDateTime now) {
            java.time.LocalDateTime end = event.getEndAt();
            boolean fin = end != null && !now.isBefore(end);
            return new LocalTimes(fin ? end : now, fin);
        }
    }

    // =====================================================================
    // DTO
    // =====================================================================

    public record SuspicionReport(String questKey, String generatedAt, List<SuspicionRow> rows) {}

    public record SuspicionRow(Long userId, String nickname, String name, int attemptCount, Integer bestScore,
                               String level, List<String> reasons, List<FlaggedAttempt> flaggedAttempts,
                               Map<String, Object> metrics) {}

    public record FlaggedAttempt(Long attemptId, Integer score, String submittedAt, List<String> flags,
                                 Map<String, Object> evidence) {}
}
