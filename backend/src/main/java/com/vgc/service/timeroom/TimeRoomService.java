package com.vgc.service.timeroom;

import com.vgc.util.AppTime;
import com.vgc.dto.timeroom.*;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.entity.timeroom.*;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.*;
import com.vgc.service.DropService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 시간의 방 메인 로직. 동시성 규칙(26명 동시 사용):
 * - 모든 변경 경로는 트랜잭션 첫 문장에서 사용자 행을 FOR UPDATE(lockRowById)로 잠가 같은 사용자의 요청을 직렬화한다.
 *   일반 SELECT 보다 먼저 잠그고 READ_COMMITTED 로 실행해, 락 획득 후 다른 요청이 방금 커밋한 데이터가 보이게 한다.
 * - 물방울은 조건부 UPDATE 한 문장으로 차감한다(잔액 검사와 차감이 분리되지 않음, 음수 불가).
 * - 시도는 시작 시점부터 1회로 센다(첫 도전만 무료). 5초 이내 중복 시작이나 같은 Idempotency-Key 는 기존 시도를 돌려준다.
 * - 제출은 submittedAt 이 비어 있을 때만 판정하고, 이후 요청은 첫 결과를 그대로 돌려준다.
 * - Idempotency-Key 는 사용자별로 분리해 저장하고, 랭킹 조회는 첫 결과 스냅샷을 돌려줘 무료 재조회를 막는다.
 */
@Service
public class TimeRoomService {
    private static final Logger log = LoggerFactory.getLogger(TimeRoomService.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final EventRepository eventRepository;
    private final TimeRoomEntryRepository entryRepository;
    private final TimeRoomAttemptRepository attemptRepository;
    private final TimeRoomBestRepository bestRepository;
    private final TimeRoomRankViewRepository rankViewRepository;
    private final UserRepository userRepository;
    private final DropService dropService;
    private final TimeRoomQuestRegistry questRegistry;
    private final TimeRoomScoreService scoreService;
    private final TimeRoomRankingService rankingService;
    private final TimeRoomTerritoryService territoryService;

    public TimeRoomService(EventRepository eventRepository,
                          TimeRoomEntryRepository entryRepository,
                          TimeRoomAttemptRepository attemptRepository,
                          TimeRoomBestRepository bestRepository,
                          TimeRoomRankViewRepository rankViewRepository,
                          UserRepository userRepository,
                          DropService dropService,
                          TimeRoomQuestRegistry questRegistry,
                          TimeRoomScoreService scoreService,
                          TimeRoomRankingService rankingService,
                          TimeRoomTerritoryService territoryService) {
        this.eventRepository = eventRepository;
        this.entryRepository = entryRepository;
        this.attemptRepository = attemptRepository;
        this.bestRepository = bestRepository;
        this.rankViewRepository = rankViewRepository;
        this.userRepository = userRepository;
        this.dropService = dropService;
        this.questRegistry = questRegistry;
        this.scoreService = scoreService;
        this.rankingService = rankingService;
        this.territoryService = territoryService;
    }

    private static final long DUPLICATE_START_WINDOW_SECONDS = 5;
    // 게임을 시작(begin)했지만 제출하지 않은 시도가 이 시간보다 어리면 아직 진행 중으로 보고 새 시작을 막는다(409).
    // 이보다 오래되면 포기한 것으로 보고 재도전(과금)으로 새 시도를 만든다. 가장 느린 정상 플레이(숫자판 ~263초에 0점)보다 짧게 잡아 병렬 시도를 막는다.
    private static final long OPEN_ATTEMPT_MAX_SECONDS = 180;

    /** 입장 (멱등). 사용자 락 안에서 확인 후 저장하므로 중복키 예외가 발생하지 않는다. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomEntry enter(Long eventId, User authUser) {
        lockUser(authUser.getId());
        getEventAndValidate(eventId);
        return entryRepository.findByEventIdAndUserId(eventId, authUser.getId())
            .orElseGet(() -> entryRepository.save(
                new TimeRoomEntry(eventId, userRepository.getReferenceById(authUser.getId()), AppTime.nowUtc())));
    }

    /** 현재 상태 조회 (입장 여부, 각 퀘스트 최고점, 시도 상황). */
    @Transactional(readOnly = true)
    public TimeRoomStateDto state(Long eventId, User user) {
        Event event = getEventAndValidate(eventId);

        boolean entered = entryRepository.findByEventIdAndUserId(eventId, user.getId()).isPresent();
        int myDrops = userRepository.findTotalDrops(user.getId());

        List<TimeRoomQuestStateDto> questStates = new ArrayList<>();
        for (TimeRoomQuestHandler handler : questRegistry.all()) {
            var best = bestRepository.findByEventIdAndUserIdAndQuestKey(eventId, user.getId(), handler.key());
            int attempts = attemptRepository.countByEventIdAndUserIdAndQuestKey(eventId, user.getId(), handler.key());
            // 아직 시작 전(_begunAtMs 없음)인 미제출 시도는 startAttempt 에서 무료로 재설정되므로 0원
            var pending = attemptRepository.findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(
                eventId, user.getId(), handler.key());
            boolean freeReset = pending.isPresent() && !isBegun(pending.get());
            int nextAttemptCost = (!handler.retryable() || attempts == 0 || freeReset) ? 0 : TimeRoomPolicy.RETRY_COST;

            boolean locked = !isQuestOpen(event, handler.key(), user);
            long openAtMs = getQuestOpenAtMs(event, handler.key());
            Integer openHour = TimeRoomPolicy.QUEST_OPEN_HOURS.get(handler.key());

            String title = locked ? "???" : handler.title();
            String description = locked ? (openHour != null ?
                String.format("아직 비밀이에요. %02d시에 열려요.", openHour) : "아직 비밀이에요.")
                : handler.description();

            questStates.add(new TimeRoomQuestStateDto(
                handler.key(),
                title,
                description,
                handler.type(),
                handler.retryable(),
                best.map(TimeRoomBest::getBestScore).orElse(0),
                attempts,
                nextAttemptCost,
                locked,
                openAtMs
            ));
        }

        int myTotal = bestRepository.findAllByEventIdAndUserId(eventId, user.getId()).stream()
            .mapToInt(TimeRoomBest::getBestScore).sum();

        return new TimeRoomStateDto(
            eventId,
            event.getStatus().toString(),
            event.getStartAt(),
            event.getEndAt(),
            AppTime.nowUtc(),
            myDrops,
            new TimeRoomPolicyDto(TimeRoomPolicy.RETRY_COST, TimeRoomPolicy.TOP_VIEW_COST),
            myTotal,
            entered,
            questStates
        );
    }

    /**
     * 시도 시작. 첫 도전 무료, 이후 RETRY_COST 차감. 시작 시점부터 1회로 센다.
     * 같은 Idempotency-Key 이거나 5초 이내 중복 시작이면 기존 시도를 돌려준다(이중 차감 없음).
     * begin 했지만 제출 안 한 시도가 3분 이내면 새 시작을 409 로 막고, 그보다 오래된 것은 포기로 본다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomAttemptStartDto startAttempt(Long eventId, User authUser, String questKey, String idempotencyKey) {
        return startAttempt(eventId, authUser, questKey, idempotencyKey, TimeRoomClientInfo.NONE);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomAttemptStartDto startAttempt(Long eventId, User authUser, String questKey, String idempotencyKey,
                                                TimeRoomClientInfo client) {
        Long uid = authUser.getId();
        lockUser(uid);

        Event event = getEventAndValidate(eventId);
        requireActive(event);
        checkQuestOpen(event, questKey, authUser);

        TimeRoomQuestHandler handler = questRegistry.get(questKey);
        if (handler == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "퀘스트를 찾을 수 없습니다.");
        }
        if (!handler.retryable()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이 퀘스트는 별도 API로 진행됩니다.");
        }

        String key = scopedKey(uid, eventId, "ATTEMPT:" + questKey, idempotencyKey);
        if (key != null) {
            var byKey = attemptRepository.findByIdempotencyKey(key);
            if (byKey.isPresent()) {
                return buildAttemptStartDto(byKey.get());
            }
        }

        var unsubmitted = attemptRepository
            .findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(eventId, uid, questKey);
        LocalDateTime now = AppTime.nowUtc();
        if (unsubmitted.isPresent()
                && unsubmitted.get().getStartedAt().isAfter(now.minusSeconds(DUPLICATE_START_WINDOW_SECONDS))) {
            TimeRoomAttempt dup = unsubmitted.get();
            if (key != null && dup.getIdempotencyKey() == null) {
                dup.setIdempotencyKey(key);
                attemptRepository.save(dup);
            }
            return buildAttemptStartDto(dup);
        }

        if (unsubmitted.isPresent()) {
            Map<String, Object> pendingPayload = deserializePayload(unsubmitted.get().getStartPayload());
            Long pendingBegunMs = begunAtMsOf(pendingPayload);
            if (pendingBegunMs != null) {
                // begin 했지만 제출 안 한 시도: 진행 중이면 병렬 시작 금지, 오래됐으면 포기로 보고 아래에서 새 시도(과금)
                if (fromEpochMs(pendingBegunMs).isAfter(now.minusSeconds(OPEN_ATTEMPT_MAX_SECONDS))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "진행 중인 도전이 있어요. 끝내거나 잠시 후(최대 3분) 다시 시도해 주세요.");
                }
            } else {
                // 아직 시작(begin) 전인 미제출 시도는 무료로 다시 입장시킨다(새로고침/화면 잠금 보호). 과금 없음.
                // 기존 payload(배치 포함)를 그대로 쓰고 startedAt 만 갱신한다: 다시 시작해서 쉬운 배치를 뽑는 것을 막는다.
                TimeRoomAttempt reset = unsubmitted.get();
                if (handler.isLegacyPayload(pendingPayload)) {
                    // 배치가 노출되던 과거 형식 payload 는 새 계약으로 한 번만 다시 발급한다(새 형식은 아래처럼 재사용)
                    reset.setStartPayload(serializePayload(handler.start(
                        new TimeRoomAttemptContext(eventId, uid, reset.getId(), reset.getAttemptNo(), now, null, new HashMap<>()))));
                }
                reset.setStartedAt(now);
                reset.setStartIp(TimeRoomClientInfo.truncate(client.ip(), 64));
                reset.setStartUserAgent(TimeRoomClientInfo.truncate(client.userAgent(), 300));
                if (key != null) {
                    reset.setIdempotencyKey(key);
                }
                return buildAttemptStartDto(attemptRepository.save(reset));
            }
        }

        int attemptNo = attemptRepository.countByEventIdAndUserIdAndQuestKey(eventId, uid, questKey) + 1;
        int cost = attemptNo == 1 ? 0 : TimeRoomPolicy.RETRY_COST;
        if (cost > 0
                && dropService.deductForTimeRoom(uid, cost, "시간의 방 '" + handler.key() + "' 재도전") < 0) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "물방울이 부족합니다.");
        }

        Map<String, Object> startPayload = handler.start(
            new TimeRoomAttemptContext(eventId, uid, null, attemptNo, now, null, new HashMap<>()));

        TimeRoomAttempt attempt = new TimeRoomAttempt(eventId, userRepository.getReferenceById(uid), questKey,
                                                      attemptNo, cost, serializePayload(startPayload), now);
        if (key != null) {
            attempt.setIdempotencyKey(key);
        }
        attempt.setStartIp(TimeRoomClientInfo.truncate(client.ip(), 64));
        attempt.setStartUserAgent(TimeRoomClientInfo.truncate(client.userAgent(), 300));
        return buildAttemptStartDto(attemptRepository.save(attempt));
    }

    /**
     * 게임 시작 확정(begin). 대기 화면에서 실제 게임을 시작한 시각을 start payload 의 "_begunAtMs" 에 저장한다.
     * 멱등: 이미 값이 있으면 처음 값을 유지한다. 채점 기준 시각은 이 값이 된다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> beginAttempt(Long eventId, User authUser, Long attemptId) {
        Long uid = authUser.getId();
        lockUser(uid);

        Event event = getEventAndValidate(eventId);
        requireActive(event);

        TimeRoomAttempt attempt = loadOwnedAttempt(eventId, uid, attemptId);
        if (attempt.getSubmittedAt() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 제출된 시도예요.");
        }

        Map<String, Object> payload = deserializePayload(attempt.getStartPayload());
        Long begunAtMs = begunAtMsOf(payload);
        if (begunAtMs == null) {
            begunAtMs = System.currentTimeMillis();
            payload.put("_begunAtMs", begunAtMs);
            attempt.setStartPayload(serializePayload(payload));
            attemptRepository.save(attempt);
        }
        return Map.of("begunAtMs", begunAtMs);
    }

    /**
     * 기억의 조각 카드 뒤집기. 카드 심볼은 여기서만 알려 주고, 뒤집은 순서와 서버 시각을 시도 payload(_flips)에 기록한다.
     * 동시성: 다른 변경 경로와 같이 사용자 행 FOR UPDATE 락(lockUser) 안에서 읽고-수정-저장하므로 같은 사용자의
     * 동시 flip/submit 은 직렬화된다(낙관적 락 불필요). 비용은 시도 행 1건 UPDATE.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> flipCard(Long eventId, User authUser, String questKey, Long attemptId,
                                        int index, Integer seq) {
        Long uid = authUser.getId();
        lockUser(uid);

        Event event = getEventAndValidate(eventId);
        requireActive(event);

        TimeRoomAttempt attempt = loadOwnedAttempt(eventId, uid, attemptId);
        if (!"MEMORY_CARDS".equals(attempt.getQuestKey()) || !attempt.getQuestKey().equals(questKey)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "카드 뒤집기를 지원하지 않는 퀘스트예요.");
        }
        if (attempt.getSubmittedAt() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 제출된 시도예요.");
        }
        checkQuestOpen(event, attempt.getQuestKey(), authUser);

        Map<String, Object> payload = deserializePayload(attempt.getStartPayload());
        if (begunAtMsOf(payload) == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "게임을 먼저 시작해 주세요.");
        }
        long nowMs = System.currentTimeMillis();
        Object flipsBefore = payload.get("_flips");
        var res = com.vgc.service.timeroom.quest.MemoryCardsQuestHandler.applyFlip(payload, index, seq, nowMs);

        // 재시도 응답(기록 없음)이면 _flips 가 그대로라서 저장하지 않는다
        if (payload.get("_flips") != flipsBefore) {
            attempt.setStartPayload(serializePayload(payload));
            attemptRepository.save(attempt);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("index", res.index());
        out.put("symbol", res.symbol());
        out.put("seq", res.seq());
        out.put("matched", res.matched());
        return out;
    }

    /** 시도 제출 (1회만 인정, 재요청은 첫 결과 반환). */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomAttemptSubmitDto submitAttempt(Long eventId, User authUser, Long attemptId,
                                                  Map<String, Object> submission) {
        return submitAttempt(eventId, authUser, attemptId, submission, TimeRoomClientInfo.NONE);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomAttemptSubmitDto submitAttempt(Long eventId, User authUser, Long attemptId,
                                                  Map<String, Object> submission, TimeRoomClientInfo client) {
        Long uid = authUser.getId();
        lockUser(uid);

        Event event = getEventAndValidate(eventId);

        TimeRoomAttempt attempt = attemptRepository.findById(attemptId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "시도를 찾을 수 없습니다."));
        if (!attempt.getEventId().equals(eventId) || !attempt.getUser().getId().equals(uid)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "권한이 없습니다.");
        }

        if (attempt.getSubmittedAt() != null) {
            int best = bestRepository.findByEventIdAndUserIdAndQuestKey(eventId, uid, attempt.getQuestKey())
                .map(TimeRoomBest::getBestScore).orElse(0);
            return new TimeRoomAttemptSubmitDto(attempt.getScore(), best, false);
        }
        requireActive(event);
        checkQuestOpen(event, attempt.getQuestKey(), authUser);

        TimeRoomQuestHandler handler = questRegistry.get(attempt.getQuestKey());
        if (handler == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "핸들러를 찾을 수 없습니다.");
        }

        LocalDateTime now = AppTime.nowUtc();
        Map<String, Object> payload = deserializePayload(attempt.getStartPayload());
        Long begunAtMs = begunAtMsOf(payload);
        boolean begun = begunAtMs != null;
        LocalDateTime effectiveStart = begun ? fromEpochMs(begunAtMs) : attempt.getStartedAt();
        payload.put("_begun", begun);
        Map<String, Object> rawSubmission = submission == null ? new HashMap<>() : submission;
        TimeRoomAttemptContext scoreCtx = new TimeRoomAttemptContext(eventId, uid, attemptId, attempt.getAttemptNo(),
                                      effectiveStart, now, payload);
        int score = handler.score(scoreCtx, rawSubmission);
        score = Math.max(0, Math.min(score, TimeRoomPolicy.MAX_SCORE));

        // 부정 방지 근거 기록 (클라이언트에는 "_" 키가 내려가지 않는다)
        Map<String, Object> audit = new LinkedHashMap<>();
        // 서버가 따로 기록한 값으로 채점하는 퀘스트는 그 기준의 제출 본문을 남긴다(입력 로그 검토·동점 비교가 다시 읽는다)
        Map<String, Object> canonical = handler.canonicalSubmission(scoreCtx, rawSubmission);
        audit.put("submission", auditSubmission(canonical == null ? rawSubmission : canonical));
        audit.put("serverElapsedMs", java.time.Duration.between(effectiveStart, now).toMillis());
        audit.put("issuedToSubmitMs", java.time.Duration.between(attempt.getStartedAt(), now).toMillis());
        audit.put("begun", begun);
        audit.put("clientElapsedMs", rawSubmission.get("clientElapsedMs"));
        audit.put("score", score);
        payload.put("_audit", audit);
        attempt.setStartPayload(serializePayload(payload));

        attempt.setSubmittedAt(now);
        attempt.setSubmitIp(TimeRoomClientInfo.truncate(client.ip(), 64));
        attempt.setSubmitUserAgent(TimeRoomClientInfo.truncate(client.userAgent(), 300));
        attempt.setScore(score);
        attemptRepository.save(attempt);

        boolean improved = scoreService.recordScore(eventId, userRepository.getReferenceById(uid),
                                                    attempt.getQuestKey(), score, now);
        int best = bestRepository.findByEventIdAndUserIdAndQuestKey(eventId, uid, attempt.getQuestKey())
            .map(TimeRoomBest::getBestScore).orElse(score);
        return new TimeRoomAttemptSubmitDto(score, best, improved);
    }

    /**
     * 무료 순위 목록 조회 (페이지 형식, 1등 점수는 숨김).
     */
    @Transactional(readOnly = true)
    public TimeRoomRankingDto getRanking(Long eventId, User authUser, String questKey) {
        Event event = getEventAndValidate(eventId);
        validateRankKey(questKey);

        // 잠겨 있으면 빈 목록 반환
        boolean locked = !isQuestOpen(event, questKey, authUser);
        if (locked) {
            return new TimeRoomRankingDto(questKey, true, 0, List.of());
        }

        List<TimeRoomRankingService.RankRow> ranking = ranking(eventId, questKey);

        // 순위 항목의 닉네임 맵 준비
        // 한 번의 findAllById 로 일괄 조회 (행마다 조회하던 N+1 제거)
        Map<Long, String> userNicknames = new HashMap<>();
        List<Long> rankedIds = ranking.stream().map(TimeRoomRankingService.RankRow::userId).distinct().toList();
        if (!rankedIds.isEmpty()) {
            for (com.vgc.entity.User u : userRepository.findAllById(rankedIds)) {
                userNicknames.put(u.getId(), u.getNickname());
            }
        }

        // 순수 함수를 통해 마스킹된 항목 생성 (해제한 순위의 점수만 공개)
        Map<Integer, Long> unlocks = new java.util.TreeMap<>();
        Set<Integer> unlockedRanks;
        if (EventStatus.ACTIVE.equals(event.getStatus())) {
            for (int r = 1; r <= 3; r++) {
                Long until = activeUnlockUntilMs(eventId, authUser.getId(), questKey, r);
                if (until != null) unlocks.put(r, until);
            }
            unlockedRanks = unlocks.keySet();
        } else {
            // 이벤트 종료(ENDED/SCORED) 후에는 모든 점수를 공개한다
            unlockedRanks = Set.of(1, 2, 3);
        }
        List<TimeRoomRankingDto.RankEntry> entries =
            maskRankingEntries(ranking, authUser.getId(), userNicknames, unlockedRanks);
        if (!EventStatus.ACTIVE.equals(event.getStatus())) {
            unlocks.clear();
        }
        if ("GOOD_WORDS".equals(questKey)) {
            Map<Long, int[]> counts = rankingService.wishCounts(eventId);
            for (TimeRoomRankingDto.RankEntry e : entries) {
                int[] c = counts.getOrDefault(e.userId, new int[2]);
                e.sentCount = c[0];
                e.receivedCount = c[1];
            }
        }

        return new TimeRoomRankingDto(questKey, false, ranking.size(), entries).withUnlocks(unlocks);
    }

    /**
     * 순위별 점수 조회 (유료, 순위당 10 drops, 1분간 해제, Idempotency-Key 지원).
     * 요청한 순위(1~3) 한 개만 공개한다. 멱등 재요청은 과금 없이 현재 값을 돌려준다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomTopRankDto viewTopRank(Long eventId, User authUser, String questKey, int rank, String idempotencyKey) {
        if (rank < 1 || rank > 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "1~3위만 조회할 수 있어요.");
        }
        Long uid = authUser.getId();
        lockUser(uid);
        Event event = getEventAndValidate(eventId);
        validateRankKey(questKey);
        if (!EventStatus.ACTIVE.equals(event.getStatus())) {
            // 종료 후에는 getRanking 이 모든 점수를 공개하므로 유료 조회를 받지 않는다
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이벤트가 끝나 모든 점수가 공개됐어요.");
        }

        String key = scopedKey(uid, eventId, "RANKVIEW:" + questKey + ":" + rank, idempotencyKey);
        var prev = key == null ? java.util.Optional.<TimeRoomRankView>empty() : rankViewRepository.findByIdempotencyKey(key);

        // 퀘스트가 잠겨 있으면 403 반환
        checkQuestOpen(event, questKey, authUser);

        List<TimeRoomRankingService.RankRow> ranking = ranking(eventId, questKey);
        LocalDateTime now = AppTime.nowUtc();
        if (ranking.size() < rank) {
            // 해당 순위 참가자가 없으면 차감하지 않고 반환
            return new TimeRoomTopRankDto(questKey, List.of(), 0, userRepository.findTotalDrops(uid), now);
        }
        List<TimeRoomTopRankDto.Entry> top = topEntries(ranking, nicknamesOf(ranking)).subList(rank - 1, rank);

        if (prev.isPresent()) {
            return new TimeRoomTopRankDto(questKey, top, prev.get().getCostDrops(),
                                          userRepository.findTotalDrops(uid), prev.get().getViewedAt());
        }
        // 이미 잠금 해제 중(1분)이면 재과금 없이 그대로 돌려준다
        if (activeUnlockUntilMs(eventId, uid, questKey, rank) != null) {
            return new TimeRoomTopRankDto(questKey, top, 0, userRepository.findTotalDrops(uid), now);
        }

        int cost = TimeRoomPolicy.TOP_VIEW_COST;
        int balance = dropService.deductForTimeRoom(uid, cost, "시간의 방 " + rank + "위 점수 조회 '" + questKey + "'");
        if (balance < 0) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "물방울이 부족합니다.");
        }

        TimeRoomRankView rv = new TimeRoomRankView(eventId, uid, "RANK" + rank, questKey, cost, now);
        rv.setResultScore(top.get(0).score);
        rv.setResultTotal(ranking.size());
        rv.setIdempotencyKey(key);
        rankViewRepository.save(rv);
        return new TimeRoomTopRankDto(questKey, top, cost, balance, now);
    }

    /** 해당 순위 점수 잠금 해제 만료 시각(epoch ms). 해제 중이 아니면 null. */
    private Long activeUnlockUntilMs(Long eventId, Long uid, String questKey, int rank) {
        return rankViewRepository
            .findFirstByEventIdAndUserIdAndQuestKeyAndKindOrderByViewedAtDesc(eventId, uid, questKey, "RANK" + rank)
            .map(rv -> AppTime.toEpochMs(rv.getViewedAt())
                + TimeRoomPolicy.TOP_UNLOCK_SECONDS * 1000L)
            .filter(until -> until > System.currentTimeMillis())
            .orElse(null);
    }

    private java.util.Map<Long, String> nicknamesOf(List<TimeRoomRankingService.RankRow> ranking) {
        java.util.Map<Long, String> m = new java.util.HashMap<>();
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            Long id = ranking.get(i).userId();
            userRepository.findById(id).ifPresent(u -> m.put(id, u.getNickname()));
        }
        return m;
    }

    /** 상위 3명 (순수 함수). */
    public static List<TimeRoomTopRankDto.Entry> topEntries(List<TimeRoomRankingService.RankRow> ranking,
                                                             java.util.Map<Long, String> nicknames) {
        List<TimeRoomTopRankDto.Entry> out = new ArrayList<>();
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            TimeRoomRankingService.RankRow r = ranking.get(i);
            out.add(new TimeRoomTopRankDto.Entry(i + 1, nicknames.getOrDefault(r.userId(), "Unknown"), r.score()));
        }
        return out;
    }

    // ===== 헬퍼 메서드 =====

    private Event getEventAndValidate(Long eventId) {
        Event event = eventRepository.findById(eventId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));

        if (!"TIME_ROOM".equals(event.getType().toString())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트 타입이 맞지 않습니다.");
        }
        return event;
    }

    /** 사용자 행 잠금. 트랜잭션의 첫 문장으로 호출해야 한다. */
    private void lockUser(Long userId) {
        userRepository.lockRowById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."));
    }

    private void requireActive(Event event) {
        if (!EventStatus.ACTIVE.equals(event.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이벤트가 진행 중이 아닙니다.");
        }
    }

    private void validateRankKey(String questKey) {
        if (!"OVERALL".equals(questKey) && questRegistry.get(questKey) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "퀘스트를 찾을 수 없습니다.");
        }
    }

    private List<TimeRoomRankingService.RankRow> ranking(Long eventId, String questKey) {
        // 주의: 여기서 territoryService.syncScores 를 부르지 않는다(2026-11-30 제거).
        // 이 메서드는 이미 커넥션을 잡은 readOnly 트랜잭션 안에서 호출되는데, syncScores(REQUIRES_NEW)가
        // 커넥션을 하나 더 요구해 랭킹 동시 요청이 풀 크기에 닿으면 전 요청이 커넥션 대기로 멈췄다(dev 재현: 25건 동시 → 500/30초).
        // TERRITORY 점수는 TimeRoomTerritoryScheduler 가 15초마다 동기화하고, 시상/관리자 검토는 직전에 따로 동기화한다.
        // 관리자 검토(제외) 확정 전에는 원본 순위와 동일, 확정 후에는 조정 후 순위
        return rankingService.publicRanking(eventId, questKey);
    }

    /**
     * 퀘스트가 열렸는지 확인. 어드민은 항상 true(열림).
     * @return true if quest is open (or admin), false if locked
     */
    private boolean isQuestOpen(Event event, String questKey, User user) {
        if ("ADMIN".equals(user.getRole())) {
            return true;
        }
        LocalDateTime openAt = TimeRoomPolicy.questOpenAt(event.getEndAt(), questKey);
        if (openAt == null) {
            return true; // 오픈 시간이 없으면 항상 열림
        }
        LocalDateTime now = AppTime.nowUtc();
        return !now.isBefore(openAt);
    }

    /**
     * 퀘스트 오픈 시간을 epoch ms로 반환. 오픈 시간이 없으면 0.
     */
    private long getQuestOpenAtMs(Event event, String questKey) {
        LocalDateTime openAt = TimeRoomPolicy.questOpenAt(event.getEndAt(), questKey);
        if (openAt == null) {
            return 0;
        }
        return AppTime.toEpochMs(openAt);
    }

    /**
     * 퀘스트가 잠겨 있으면 403 에러를 던짐.
     */
    private void checkQuestOpen(Event event, String questKey, User user) {
        if (!isQuestOpen(event, questKey, user)) {
            Integer openHour = TimeRoomPolicy.QUEST_OPEN_HOURS.get(questKey);
            String message = String.format("아직 열리지 않은 퀘스트예요. %02d시에 열려요.", openHour);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }

    /**
     * Idempotency-Key 를 사용자·이벤트·용도(퀘스트 등)별로 분리해 저장한다. 다른 사용자/퀘스트/이벤트와 키가 겹쳐도 결과가 새지 않는다.
     * 컬럼 길이(100) 때문에 이벤트·용도·원본 키는 SHA-256 앞 32자리로 줄인다: "{userId}:{hash32}".
     */
    private String scopedKey(Long userId, Long eventId, String scope, String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        if (trimmed.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key 가 너무 깁니다.");
        }
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                .digest((eventId + "\n" + scope + "\n" + trimmed).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) hex.append(String.format("%02x", d[i]));
            return userId + ":" + hex;
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private TimeRoomAttemptStartDto buildAttemptStartDto(TimeRoomAttempt attempt) {
        Map<String, Object> payload = deserializePayload(attempt.getStartPayload());

        // 클라 비공개 "_" 항목 제거
        payload.entrySet().removeIf(e -> e.getKey().startsWith("_"));

        int currentDrops = userRepository.findTotalDrops(attempt.getUser().getId());

        return new TimeRoomAttemptStartDto(attempt.getId(), attempt.getQuestKey(), attempt.getAttemptNo(),
                                          attempt.getCostDrops(), currentDrops, attempt.getStartedAt(), payload);
    }

    /** 시도 조회 + 소유/이벤트 일치 검사 (403). */
    private TimeRoomAttempt loadOwnedAttempt(Long eventId, Long uid, Long attemptId) {
        TimeRoomAttempt attempt = attemptRepository.findById(attemptId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "시도를 찾을 수 없습니다."));
        if (!attempt.getEventId().equals(eventId) || !attempt.getUser().getId().equals(uid)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "권한이 없습니다.");
        }
        return attempt;
    }

    /** start payload 의 "_begunAtMs" (없으면 null). */
    private static Long begunAtMsOf(Map<String, Object> payload) {
        Object v = payload.get("_begunAtMs");
        return v instanceof Number n ? n.longValue() : null;
    }

    private boolean isBegun(TimeRoomAttempt attempt) {
        return begunAtMsOf(deserializePayload(attempt.getStartPayload())) != null;
    }

    private static LocalDateTime fromEpochMs(long epochMs) {
        return AppTime.fromEpochMs(epochMs);
    }

    /** 감사 로그용 제출 본문. 직렬화 결과가 4000자를 넘으면 본문 대신 크기만 남긴다. */
    private Object auditSubmission(Map<String, Object> submission) {
        String json = serializePayload(submission);
        if (json.length() > 4000) {
            // 입력 기록(inputs)만 먼저 떼어 낸다. 그래도 크면 기존처럼 크기만 남긴다.
            if (submission.containsKey("inputs")) {
                Map<String, Object> withoutInputs = new LinkedHashMap<>(submission);
                withoutInputs.remove("inputs");
                withoutInputs.put("inputsDropped", true);
                if (serializePayload(withoutInputs).length() <= 4000) {
                    return withoutInputs;
                }
            }
            return Map.of("truncated", true, "size", json.length());
        }
        return submission;
    }

    private String serializePayload(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new RuntimeException("Payload 직렬화 실패", e);
        }
    }

    private Map<String, Object> deserializePayload(String payloadJson) {
        // 비어 있는 payload 는 빈 맵. 파싱 오류(손상)는 "시작 전"으로 오인돼 공짜 재설정되지 않도록 500 으로 막는다.
        if (payloadJson == null || payloadJson.isBlank()) {
            return new HashMap<>();
        }
        try {
            return objectMapper.readValue(payloadJson, Map.class);
        } catch (Exception e) {
            log.error("시간의 방 시도 payload 파싱 실패", e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "시도 데이터를 읽을 수 없습니다.");
        }
    }

    /**
     * 순위 항목 마스킹 (1등 점수 숨김, me 플래그 추가). 순수 함수, 테스트 가능.
     * @param ranking 순위 행 목록
     * @param callerId 호출자 사용자 ID
     * @param userNicknames userId -> nickname 맵
     * @return 마스킹된 순위 항목 목록
     */
    public static List<TimeRoomRankingDto.RankEntry> maskRankingEntries(
            List<TimeRoomRankingService.RankRow> ranking,
            Long callerId,
            java.util.Map<Long, String> userNicknames) {
        return maskRankingEntries(ranking, callerId, userNicknames, java.util.Set.<Integer>of());
    }

    public static List<TimeRoomRankingDto.RankEntry> maskRankingEntries(
            List<TimeRoomRankingService.RankRow> ranking,
            Long callerId,
            java.util.Map<Long, String> userNicknames,
            java.util.Set<Integer> unlockedRanks) {
        List<TimeRoomRankingDto.RankEntry> entries = new ArrayList<>();

        for (int i = 0; i < ranking.size(); i++) {
            TimeRoomRankingService.RankRow row = ranking.get(i);
            Integer score = (i < 3 && !unlockedRanks.contains(i + 1)) ? null : row.score();  // 1~3등 점수는 해제 전 null
            boolean isMe = row.userId().equals(callerId);
            String nickname = userNicknames.getOrDefault(row.userId(), "Unknown");

            entries.add(new TimeRoomRankingDto.RankEntry(
                i + 1,
                row.userId(),
                nickname,
                score,
                isMe
            ));
        }

        return entries;
    }
}
