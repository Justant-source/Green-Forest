package com.vgc.service.timeroom;

import com.vgc.util.AppTime;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.entity.event.EventType;
import com.vgc.entity.timeroom.TimeRoomCell;
import com.vgc.entity.timeroom.TimeRoomCellHold;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomCellHoldRepository;
import com.vgc.repository.timeroom.TimeRoomCellRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 시간 조각 점령전(TERRITORY) 서비스. 5x5 = 25칸, 칸 보유 시간이 점수.
 *
 * 동시성 규칙 (TimeRoomService 와 동일):
 * - 모든 쓰기 경로는 READ_COMMITTED, 첫 문장이 사용자 행 FOR UPDATE(lockRowById) → 그 다음 칸 행 FOR UPDATE.
 * - 칸을 뺏을 때 이전 소유자의 열린 hold 는 "칸 행 잠금" 아래에서만 닫는다(다른 사용자 행은 건드리지 않음 → 교착 없음).
 * - 보유 칸 수/쿨다운 검사는 사용자 잠금 아래에서 수행(본인의 claim 만 값을 늘리므로 안전).
 * - 보드(25행)는 INSERT IGNORE 로 멱등 생성(중복키 예외로 트랜잭션이 rollback-only 되는 것을 방지).
 * - 시각은 전부 UTC 벽시계(LocalDateTime). API 는 epoch ms 로 내려준다.
 *   (events.start_at/end_at 도 UTC 벽시계다. 관리자 입력(KST)은 API 경계에서 UTC 로 변환된다.)
 */
@Service
public class TimeRoomTerritoryService {
    static final String QUEST_KEY = "TERRITORY";
    static final int BOARD_SIZE = 25;
    static final long LOCK_SECONDS = 10L;
    static final long COOLDOWN_SECONDS = 3L;
    static final int MAX_CELLS_PER_USER = 4;

    private final EventRepository eventRepository;
    private final TimeRoomEntryRepository entryRepository;
    private final TimeRoomCellRepository cellRepository;
    private final TimeRoomCellHoldRepository holdRepository;
    private final UserRepository userRepository;
    private final TimeRoomScoreService scoreService;
    private final TimeRoomTerritoryBroadcaster broadcaster;
    private final Map<Long, RankingSnapshot> rankingCache = new java.util.concurrent.ConcurrentHashMap<>();

    public TimeRoomTerritoryService(EventRepository eventRepository,
                                    TimeRoomEntryRepository entryRepository,
                                    TimeRoomCellRepository cellRepository,
                                    TimeRoomCellHoldRepository holdRepository,
                                    UserRepository userRepository,
                                    TimeRoomScoreService scoreService,
                                    TimeRoomTerritoryBroadcaster broadcaster) {
        this.eventRepository = eventRepository;
        this.entryRepository = entryRepository;
        this.cellRepository = cellRepository;
        this.holdRepository = holdRepository;
        this.userRepository = userRepository;
        this.scoreService = scoreService;
        this.broadcaster = broadcaster;
    }

    /** 접속자 판정 창(ms). 프론트는 2초마다 보드를 조회하므로 10초 동안 조회가 없으면 나간 것으로 본다. */
    static final long PRESENCE_WINDOW_MS = 10_000;
    /** eventId -> (userId -> 마지막 보드 조회/점령 epoch ms). 메모리 전용(백엔드 재시작 시 비워지고 10초 안에 다시 찬다). */
    private final Map<Long, java.util.concurrent.ConcurrentHashMap<Long, Long>> presence =
        new java.util.concurrent.ConcurrentHashMap<>();

    /** 접속 기록 후 최근 PRESENCE_WINDOW_MS 안에 보드를 본 사용자 수. 오래된 기록은 지운다. */
    int touchAndCountOnline(Long eventId, Long userId, long nowMs) {
        var m = presence.computeIfAbsent(eventId, k -> new java.util.concurrent.ConcurrentHashMap<>());
        m.put(userId, nowMs);
        m.values().removeIf(t -> nowMs - t > PRESENCE_WINDOW_MS);
        return m.size();
    }

    /** 보드 + 내 정보. 입장한 사용자만. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomTerritoryBoardDto getBoard(Long eventId, User user) {
        Event event = loadTimeRoomEvent(eventId);
        requireEntered(eventId, user.getId());
        TimeRoomTerritoryBoardDto board = buildBoard(event, user.getId(), now());
        board.onlineCount = touchAndCountOnline(eventId, user.getId(), System.currentTimeMillis());
        return board;
    }

    /** 칸 점령. 에러: 400 잘못된 칸/내 칸/종료, 403 미입장/잠김, 409 잠금/쿨다운/최대 보유. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomTerritoryBoardDto claimCell(Long eventId, User authUser, int cellIndex) {
        Long uid = authUser.getId();
        lockUser(uid);

        Event event = loadTimeRoomEvent(eventId);
        LocalDateTime now = now();
        if (!EventStatus.ACTIVE.equals(event.getStatus()) || !now.isBefore(event.getEndAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이벤트가 진행 중이 아닙니다.");
        }
        requireEntered(eventId, uid);
        checkTerritoryOpen(event, authUser);
        if (cellIndex < 0 || cellIndex >= BOARD_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "유효하지 않은 칸입니다.");
        }
        ensureBoard(eventId);

        // 주의: 이 시점까지 TimeRoomCell 엔티티를 영속성 컨텍스트에 올리지 않았으므로(스칼라 조회만) 잠금 조회가 최신 행을 읽는다.
        TimeRoomCell cell = cellRepository.findForUpdateByEventIdAndCellIndex(eventId, cellIndex)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "칸을 찾을 수 없습니다."));
        // 칸 잠금 이후 시각을 다시 잡는다(잠금 대기 중 흐른 시간 반영)
        now = now();
        // 종료 게이트 재검사(사용자·칸 잠금을 모두 잡은 뒤): 잠금 대기 중 endAt 을 넘겼으면 점령을 기록하지 않는다.
        // 위쪽 검사는 잠금 대기 전 시각 기준이라 대기가 길면 종료 후 점령이 새어 나갈 수 있다.
        if (event.getEndAt() != null && !now.isBefore(event.getEndAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이벤트가 진행 중이 아닙니다.");
        }

        if (uid.equals(cell.getOwnerUserId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미 내 칸입니다.");
        }
        if (cell.getLockedUntil() != null && cell.getLockedUntil().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "잠긴 칸입니다. (" + ceilSeconds(now, cell.getLockedUntil()) + "초 후 가능)");
        }
        LocalDateTime cooldownUntil = cooldownUntil(eventId, uid, now);
        if (cooldownUntil != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "잠시 후 다시 눌러주세요. (" + ceilSeconds(now, cooldownUntil) + "초)");
        }
        if (holdRepository.countOpenHolds(eventId, uid) >= MAX_CELLS_PER_USER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "최대 " + MAX_CELLS_PER_USER + "칸까지 보유할 수 있어요.");
        }

        if (cell.getOwnerUserId() != null) {
            final LocalDateTime closeAt = now;
            holdRepository.findOpenHoldByEventIdAndCellIndex(eventId, cellIndex)
                .ifPresent(prev -> prev.setHeldTo(closeAt));
        }
        TimeRoomCellHold hold = new TimeRoomCellHold(eventId, cellIndex, uid, now);
        holdRepository.save(hold);

        cell.setOwnerUserId(uid);
        cell.setOwnedSince(now);
        cell.setLockedUntil(now.plusSeconds(LOCK_SECONDS));
        cellRepository.save(cell);

        TimeRoomTerritoryBoardDto board = buildBoard(event, uid, now);
        board.onlineCount = touchAndCountOnline(eventId, uid, System.currentTimeMillis());
        afterCommit(() -> broadcaster.requestPublish(eventId));
        return board;
    }

    /** 점수 동기화(스케줄러/시상 직전 호출). 별도 트랜잭션. 멱등. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public int syncScores(Long eventId) {
        Event event = eventRepository.findById(eventId).orElse(null);
        if (event == null || !EventType.TIME_ROOM.equals(event.getType())) return 0;

        LocalDateTime now = now();
        LocalDateTime cap = now.isAfter(event.getEndAt()) ? event.getEndAt() : now;
        Map<Long, Long> millisByUser = new HashMap<>();
        for (Object[] row : holdRepository.sumMillisByUser(eventId, cap)) {
            millisByUser.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millisByUser, !now.isBefore(event.getEndAt()));
        for (Map.Entry<Long, Integer> e : scores.entrySet()) {
            scoreService.setScore(eventId, userRepository.getReferenceById(e.getKey()), QUEST_KEY, e.getValue(), now);
        }
        return scores.size();
    }

    // ===== 내부 =====

    private TimeRoomTerritoryBoardDto buildBoard(Event event, Long userId, LocalDateTime now) {
        Long eventId = event.getId();
        ensureBoard(eventId);
        List<TimeRoomTerritoryBoardDto.CellInfo> cells = loadCells(eventId, now);

        LocalDateTime cap = now.isAfter(event.getEndAt()) ? event.getEndAt() : now;
        long myMillis = holdRepository.sumMillisForUser(eventId, userId, cap).longValue();
        int myCells = holdRepository.countOpenHolds(eventId, userId);
        LocalDateTime cd = cooldownUntil(eventId, userId, now);
        // 실시간 내 점수: 1초 캐시된 전체 점령 시간에 내 최신 값을 덮어 계산 (종료 전 1위 999, 종료 후 1000)
        Map<Long, Long> allMs = new HashMap<>();
        for (TimeRoomTerritoryBoardDto.RankEntry e : rankingSnapshot(event).entries) allMs.put(e.userId, e.holdMs);
        if (myMillis > 0) allMs.put(userId, myMillis);
        boolean finalized = !now.isBefore(event.getEndAt());
        Integer myScore = TimeRoomTerritoryScoring.scores(allMs, finalized).get(userId);
        return new TimeRoomTerritoryBoardDto(toMs(now), toMs(event.getEndAt()), LOCK_SECONDS, COOLDOWN_SECONDS,
            MAX_CELLS_PER_USER, cells, myCells, myMillis, cd == null ? null : toMs(cd), myScore, finalized);
    }

    /** 순위 스냅샷(이벤트별 1초 캐시: 26명이 2초마다 폴링해도 집계 쿼리는 초당 1회 이하). */
    RankingSnapshot rankingSnapshot(Event event) {
        Long eventId = event.getId();
        long nowMs = System.currentTimeMillis();
        RankingSnapshot cached = rankingCache.get(eventId);
        if (cached != null && nowMs - cached.computedAtMs < 1000) return cached;
        synchronized (rankingCache) {
            cached = rankingCache.get(eventId);
            nowMs = System.currentTimeMillis();
            if (cached != null && nowMs - cached.computedAtMs < 1000) return cached;
            LocalDateTime now = now();
            LocalDateTime cap = now.isAfter(event.getEndAt()) ? event.getEndAt() : now;
            Map<Long, Long> ms = new HashMap<>();
            for (Object[] r : holdRepository.sumMillisByUser(eventId, cap)) {
                ms.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
            }
            Map<Long, Integer> open = new HashMap<>();
            if (now.isBefore(event.getEndAt())) { // 종료 후에는 더 쌓이지 않으므로 배수 0
                for (Object[] r : holdRepository.countOpenHoldsByUser(eventId)) {
                    open.put(((Number) r[0]).longValue(), ((Number) r[1]).intValue());
                }
            }
            List<Long> ids = ms.entrySet().stream()
                .sorted((a, b) -> b.getValue() != a.getValue().longValue()
                    ? Long.compare(b.getValue(), a.getValue()) : Long.compare(a.getKey(), b.getKey()))
                .map(Map.Entry::getKey).collect(Collectors.toList());
            Map<Long, String> nick = new HashMap<>();
            if (!ids.isEmpty()) for (User u : userRepository.findAllById(ids)) nick.put(u.getId(), u.getNickname());
            List<TimeRoomTerritoryBoardDto.RankEntry> entries = new ArrayList<>();
            int rank = 0;
            for (Long id : ids) {
                entries.add(new TimeRoomTerritoryBoardDto.RankEntry(++rank, id, nick.get(id), ms.get(id), open.getOrDefault(id, 0)));
            }
            RankingSnapshot snap = new RankingSnapshot(toMs(now), nowMs, entries);
            rankingCache.put(eventId, snap);
            return snap;
        }
    }

    static final class RankingSnapshot {
        final long asOfMs;
        final long computedAtMs;
        final List<TimeRoomTerritoryBoardDto.RankEntry> entries;
        RankingSnapshot(long asOfMs, long computedAtMs, List<TimeRoomTerritoryBoardDto.RankEntry> entries) {
            this.asOfMs = asOfMs; this.computedAtMs = computedAtMs; this.entries = entries;
        }
    }

    /** 공개 보드(브로드캐스트용). 개인 필드 없음. */
    List<TimeRoomTerritoryBoardDto.CellInfo> loadCells(Long eventId, LocalDateTime now) {
        List<TimeRoomCell> cells = cellRepository.findByEventId(eventId);
        Set<Long> ownerIds = cells.stream().map(TimeRoomCell::getOwnerUserId)
            .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> nicknames = new HashMap<>();
        if (!ownerIds.isEmpty()) {
            for (User u : userRepository.findAllById(ownerIds)) nicknames.put(u.getId(), u.getNickname());
        }
        List<TimeRoomTerritoryBoardDto.CellInfo> out = new ArrayList<>();
        for (TimeRoomCell c : cells) {
            Long owner = c.getOwnerUserId();
            Long lockedMs = (c.getLockedUntil() != null && c.getLockedUntil().isAfter(now)) ? toMs(c.getLockedUntil()) : null;
            out.add(new TimeRoomTerritoryBoardDto.CellInfo(c.getCellIndex(), owner,
                owner == null ? null : nicknames.get(owner), lockedMs));
        }
        return out;
    }

    private void ensureBoard(Long eventId) {
        if (cellRepository.countByEventId(eventId) >= BOARD_SIZE) return;
        for (int i = 0; i < BOARD_SIZE; i++) cellRepository.insertIgnore(eventId, i);
    }

    private LocalDateTime cooldownUntil(Long eventId, Long userId, LocalDateTime now) {
        LocalDateTime last = holdRepository.findMostRecentHeldFrom(eventId, userId);
        if (last == null) return null;
        LocalDateTime until = last.plusSeconds(COOLDOWN_SECONDS);
        return until.isAfter(now) ? until : null;
    }

    private Event loadTimeRoomEvent(Long eventId) {
        Event event = eventRepository.findById(eventId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));
        if (!EventType.TIME_ROOM.equals(event.getType())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다.");
        }
        return event;
    }

    private void requireEntered(Long eventId, Long userId) {
        if (entryRepository.findByEventIdAndUserId(eventId, userId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "먼저 시간의 방에 입장해 주세요.");
        }
    }

    private void checkTerritoryOpen(Event event, User user) {
        if ("ADMIN".equals(user.getRole())) {
            return;
        }
        Integer openHour = TimeRoomPolicy.QUEST_OPEN_HOURS.get(QUEST_KEY);
        if (openHour == null) {
            return; // 오픈 시간이 없으면 항상 열림
        }
        LocalDateTime now = now();
        LocalDateTime openAt = TimeRoomPolicy.questOpenAt(event.getEndAt(), QUEST_KEY);
        if (openAt == null) {
            return; // OPEN_ALL 등으로 오픈 시각이 없으면 항상 열림
        }
        if (now.isBefore(openAt)) {
            String message = String.format("아직 열리지 않은 퀘스트예요. %02d시에 열려요.", openHour);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }

    private void lockUser(Long userId) {
        userRepository.lockRowById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."));
    }

    private void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { r.run(); }
            });
        } else {
            r.run();
        }
    }

    private static LocalDateTime now() { return AppTime.nowUtc(); }
    private static long toMs(LocalDateTime t) { return AppTime.toEpochMs(t); }
    private static long ceilSeconds(LocalDateTime from, LocalDateTime to) {
        return Math.max(1, (ChronoUnit.MILLIS.between(from, to) + 999) / 1000);
    }

    // ===== DTO =====

    public static class TimeRoomTerritoryBoardDto {
        public final long serverNowMs;
        public final long endAtMs;
        public final long lockSeconds;
        public final long cooldownSeconds;
        public final int maxCells;
        public final List<CellInfo> cells;
        public final int myCellCount;
        public final long myHoldSeconds;
        public final long myHoldMs;
        public final Long myCooldownUntilMs;
        public final Integer myScore;      // 실시간 내 점수(점령 이력이 없으면 null)
        public final boolean scoreFinal;   // true: 이벤트 종료로 순위 확정(1위 1000점)
        public Integer onlineCount;        // 최근 10초 안에 점령전 보드를 본 사용자 수(나 포함)

        public TimeRoomTerritoryBoardDto(long serverNowMs, long endAtMs, long lockSeconds, long cooldownSeconds,
                                         int maxCells, List<CellInfo> cells, int myCellCount,
                                         long myHoldMs, Long myCooldownUntilMs, Integer myScore, boolean scoreFinal) {
            this.serverNowMs = serverNowMs;
            this.endAtMs = endAtMs;
            this.lockSeconds = lockSeconds;
            this.cooldownSeconds = cooldownSeconds;
            this.maxCells = maxCells;
            this.cells = cells;
            this.myCellCount = myCellCount;
            this.myHoldSeconds = myHoldMs / 1000;
            this.myHoldMs = myHoldMs;
            this.myCooldownUntilMs = myCooldownUntilMs;
            this.myScore = myScore;
            this.scoreFinal = scoreFinal;
        }

        public static class RankEntry {
            public final int rank;
            public final Long userId;
            public final String nickname;
            public final long holdMs;
            public final int cells;

            public RankEntry(int rank, Long userId, String nickname, long holdMs, int cells) {
                this.rank = rank;
                this.userId = userId;
                this.nickname = nickname;
                this.holdMs = holdMs;
                this.cells = cells;
            }
        }

        public static class CellInfo {
            public final int idx;
            public final Long ownerId;
            public final String ownerNickname;
            public final Long lockedUntilMs;

            public CellInfo(int idx, Long ownerId, String ownerNickname, Long lockedUntilMs) {
                this.idx = idx;
                this.ownerId = ownerId;
                this.ownerNickname = ownerNickname;
                this.lockedUntilMs = lockedUntilMs;
            }
        }
    }
}
