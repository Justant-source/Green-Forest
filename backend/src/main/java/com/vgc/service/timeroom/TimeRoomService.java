package com.vgc.service.timeroom;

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

    /** 입장 (멱등). 사용자 락 안에서 확인 후 저장하므로 중복키 예외가 발생하지 않는다. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomEntry enter(Long eventId, User authUser) {
        lockUser(authUser.getId());
        getEventAndValidate(eventId);
        return entryRepository.findByEventIdAndUserId(eventId, authUser.getId())
            .orElseGet(() -> entryRepository.save(
                new TimeRoomEntry(eventId, userRepository.getReferenceById(authUser.getId()), LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")))));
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
            int nextAttemptCost = (!handler.retryable() || attempts == 0) ? 0 : TimeRoomPolicy.RETRY_COST;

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
            LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")),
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
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomAttemptStartDto startAttempt(Long eventId, User authUser, String questKey, String idempotencyKey) {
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

        String key = scopedKey(uid, idempotencyKey);
        if (key != null) {
            var byKey = attemptRepository.findByIdempotencyKey(key);
            if (byKey.isPresent()) {
                return buildAttemptStartDto(byKey.get());
            }
        }

        var unsubmitted = attemptRepository
            .findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(eventId, uid, questKey);
        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
        if (unsubmitted.isPresent()
                && unsubmitted.get().getStartedAt().isAfter(now.minusSeconds(DUPLICATE_START_WINDOW_SECONDS))) {
            TimeRoomAttempt dup = unsubmitted.get();
            if (key != null && dup.getIdempotencyKey() == null) {
                dup.setIdempotencyKey(key);
                attemptRepository.save(dup);
            }
            return buildAttemptStartDto(dup);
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
        return buildAttemptStartDto(attemptRepository.save(attempt));
    }

    /** 시도 제출 (1회만 인정, 재요청은 첫 결과 반환). */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TimeRoomAttemptSubmitDto submitAttempt(Long eventId, User authUser, Long attemptId,
                                                  Map<String, Object> submission) {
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

        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
        int score = handler.score(
            new TimeRoomAttemptContext(eventId, uid, attemptId, attempt.getAttemptNo(),
                                      attempt.getStartedAt(), now, deserializePayload(attempt.getStartPayload())),
            submission == null ? new HashMap<>() : submission);
        score = Math.max(0, Math.min(score, TimeRoomPolicy.MAX_SCORE));

        attempt.setSubmittedAt(now);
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
        Map<Long, String> userNicknames = new HashMap<>();
        for (TimeRoomRankingService.RankRow row : ranking) {
            com.vgc.entity.User user = userRepository.getReferenceById(row.userId());
            userNicknames.put(row.userId(), user.getNickname());
        }

        // 순수 함수를 통해 마스킹된 항목 생성 (해제한 순위의 점수만 공개)
        Map<Integer, Long> unlocks = new java.util.TreeMap<>();
        for (int r = 1; r <= 3; r++) {
            Long until = activeUnlockUntilMs(eventId, authUser.getId(), questKey, r);
            if (until != null) unlocks.put(r, until);
        }
        List<TimeRoomRankingDto.RankEntry> entries =
            maskRankingEntries(ranking, authUser.getId(), userNicknames, unlocks.keySet());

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

        String key = scopedKey(uid, idempotencyKey);
        var prev = key == null ? java.util.Optional.<TimeRoomRankView>empty() : rankViewRepository.findByIdempotencyKey(key);

        // 퀘스트가 잠겨 있으면 403 반환
        checkQuestOpen(event, questKey, authUser);

        List<TimeRoomRankingService.RankRow> ranking = ranking(eventId, questKey);
        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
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
            .map(rv -> rv.getViewedAt().atZone(java.time.ZoneId.of("Asia/Seoul")).toInstant().toEpochMilli()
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
        // TERRITORY 또는 OVERALL 순위 조회 시 먼저 점수를 동기화한다 (syncScores는 REQUIRES_NEW).
        if ("TERRITORY".equals(questKey) || "OVERALL".equals(questKey)) {
            territoryService.syncScores(eventId);
        }
        return "OVERALL".equals(questKey) ? rankingService.overallRanking(eventId)
                                          : rankingService.questRanking(eventId, questKey);
    }

    /**
     * 퀘스트가 열렸는지 확인. 어드민은 항상 true(열림).
     * @return true if quest is open (or admin), false if locked
     */
    private boolean isQuestOpen(Event event, String questKey, User user) {
        if ("ADMIN".equals(user.getRole())) {
            return true;
        }
        Integer openHour = TimeRoomPolicy.QUEST_OPEN_HOURS.get(questKey);
        if (openHour == null) {
            return true; // 오픈 시간이 없으면 항상 열림
        }
        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
        LocalDateTime openAt = event.getEndAt().withHour(openHour).withMinute(0).withSecond(0);
        return !now.isBefore(openAt);
    }

    /**
     * 퀘스트 오픈 시간을 epoch ms로 반환.
     */
    private long getQuestOpenAtMs(Event event, String questKey) {
        Integer openHour = TimeRoomPolicy.QUEST_OPEN_HOURS.get(questKey);
        if (openHour == null) {
            return 0; // 오픈 시간이 없으면 0
        }
        LocalDateTime openAt = event.getEndAt().withHour(openHour).withMinute(0).withSecond(0);
        return openAt.atZone(java.time.ZoneId.of("Asia/Seoul")).toInstant().toEpochMilli();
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

    /** Idempotency-Key 를 사용자별로 분리해 저장한다(다른 사용자와 키가 겹쳐도 결과가 새지 않음). */
    private String scopedKey(Long userId, String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        if (trimmed.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key 가 너무 깁니다.");
        }
        return userId + ":" + trimmed;
    }

    private TimeRoomAttemptStartDto buildAttemptStartDto(TimeRoomAttempt attempt) {
        Map<String, Object> payload = deserializePayload(attempt.getStartPayload());

        // 클라 비공개 "_" 항목 제거
        payload.entrySet().removeIf(e -> e.getKey().startsWith("_"));

        int currentDrops = userRepository.findTotalDrops(attempt.getUser().getId());

        return new TimeRoomAttemptStartDto(attempt.getId(), attempt.getQuestKey(), attempt.getAttemptNo(),
                                          attempt.getCostDrops(), currentDrops, attempt.getStartedAt(), payload);
    }

    private String serializePayload(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new RuntimeException("Payload 직렬화 실패", e);
        }
    }

    private Map<String, Object> deserializePayload(String payloadJson) {
        try {
            return objectMapper.readValue(payloadJson, Map.class);
        } catch (Exception e) {
            return new HashMap<>();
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
