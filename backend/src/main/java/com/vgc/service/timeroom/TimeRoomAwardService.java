package com.vgc.service.timeroom;

import com.vgc.util.AppTime;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vgc.entity.timeroom.TimeRoomAttempt;
import com.vgc.entity.timeroom.TimeRoomAward;
import com.vgc.entity.timeroom.TimeRoomAwardTier;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomAttemptRepository;
import com.vgc.repository.timeroom.TimeRoomAwardRepository;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 시간의 방 시상 산정·확정 서비스.
 * 계획서 §2 시상 규칙 구현:
 * 1. 종합 1위 → FIRST (숙박권)
 * 2. 각 퀘스트 1위(고정 순서, 감사 포함 5개) → SECOND (텀블러, FIRST 및 이미 SECOND 수상자 제외, 1인 1개).
 *    감사(GOOD_WORDS)는 저장 점수 순위에서 사용자 단위 제외자(점령전 제외)를 뺀 1위.
 * 3. 한 번이라도 참여한 사람(관리자 제외) → PARTICIPANT(3등 트리, 1·2등 포함)
 *
 * 1·2등은 관리자가 "시상 확정"을 해야 수령 대상이 된다. 3등은 참여 즉시 수령 대상(syncParticipantAwards).
 */
@Service
public class TimeRoomAwardService {

    private final EventRepository eventRepository;
    private final TimeRoomEntryRepository entryRepository;
    private final TimeRoomBestRepository bestRepository;
    private final TimeRoomAwardRepository awardRepository;
    private final TimeRoomQuestRegistry questRegistry;
    private final EntityManager entityManager;
    private final TimeRoomTerritoryService territoryService;
    private final TimeRoomAttemptRepository attemptRepository;
    private final TimeRoomReviewService reviewService;

    /**
     * 자기 프록시. 점령전 점수 동기화(syncScores = REQUIRES_NEW)를 트랜잭션 시작 전에 끝내기 위해,
     * 비트랜잭션 진입 메서드가 동기화 후 이 프록시로 트랜잭션 메서드를 호출한다(자기 호출은 프록시를 안 거치므로).
     * 단위 테스트(new 로 생성)에서는 null → this 로 폴백.
     */
    @Autowired
    @Lazy
    private TimeRoomAwardService self;

    private TimeRoomAwardService proxy() {
        return self != null ? self : this;
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final double CLIENT_GAP_LIMIT_MS = 1500.0;

    public TimeRoomAwardService(EventRepository eventRepository,
                               TimeRoomEntryRepository entryRepository,
                               TimeRoomBestRepository bestRepository,
                               TimeRoomAwardRepository awardRepository,
                               TimeRoomQuestRegistry questRegistry,
                               EntityManager entityManager,
                               TimeRoomTerritoryService territoryService,
                               TimeRoomAttemptRepository attemptRepository,
                               TimeRoomReviewService reviewService) {
        this.eventRepository = eventRepository;
        this.entryRepository = entryRepository;
        this.bestRepository = bestRepository;
        this.awardRepository = awardRepository;
        this.questRegistry = questRegistry;
        this.entityManager = entityManager;
        this.territoryService = territoryService;
        this.attemptRepository = attemptRepository;
        this.reviewService = reviewService;
    }

    private static LocalDateTime nowUtc() {
        return AppTime.nowUtc();
    }

    /**
     * 관리자 감사: 퀘스트별 제출 시도 목록 (점수 desc, 제출 asc). raw submission 제외.
     */
    @Transactional(readOnly = true)
    public List<AttemptAuditRow> listAuditAttempts(Long eventId, String questKey, int limit) {
        int size = Math.max(1, Math.min(limit, 200));
        return attemptRepository.findSubmittedForAudit(eventId, questKey, PageRequest.of(0, size))
                .stream()
                .map(a -> {
                    JsonNode audit = parseAudit(a.getStartPayload());
                    AuditFields f = AuditFields.from(audit);
                    return new AttemptAuditRow(
                            a.getId(),
                            a.getUser().getId(),
                            a.getUser().getNickname(),
                            a.getAttemptNo(),
                            a.getScore(),
                            a.getStartedAt() != null ? AppTime.isoUtc(a.getStartedAt()) : null,
                            a.getSubmittedAt() != null ? AppTime.isoUtc(a.getSubmittedAt()) : null,
                            f.serverElapsedMs(),
                            f.clientElapsedMs(),
                            f.begun(),
                            f.issuedToSubmitMs(),
                            computeFlags(audit));
                })
                .toList();
    }

    /**
     * 관리자 감사: 단일 시도의 전체 _audit (submission 포함).
     */
    @Transactional(readOnly = true)
    public AttemptAuditDetail getAuditAttempt(Long eventId, Long attemptId) {
        TimeRoomAttempt a = attemptRepository.findById(attemptId)
                .filter(x -> eventId.equals(x.getEventId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "시도를 찾을 수 없습니다."));
        JsonNode audit = parseAudit(a.getStartPayload());
        return new AttemptAuditDetail(
                a.getId(),
                a.getUser().getId(),
                a.getUser().getNickname(),
                a.getQuestKey(),
                a.getAttemptNo(),
                a.getScore(),
                a.getStartedAt() != null ? AppTime.isoUtc(a.getStartedAt()) : null,
                a.getSubmittedAt() != null ? AppTime.isoUtc(a.getSubmittedAt()) : null,
                audit,
                computeFlags(audit));
    }

    /** start_payload 에서 "_audit" 객체를 꺼낸다. 없거나 깨진 JSON이면 null (예외 없음). */
    static JsonNode parseAudit(String startPayload) {
        if (startPayload == null || startPayload.isBlank()) return null;
        try {
            JsonNode root = MAPPER.readTree(startPayload);
            JsonNode audit = root == null ? null : root.get("_audit");
            return (audit != null && audit.isObject()) ? audit : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 플래그 계산. audit == null 이면 NO_AUDIT 단독. */
    static List<String> computeFlags(JsonNode audit) {
        List<String> flags = new ArrayList<>();
        if (audit == null) {
            flags.add("NO_AUDIT");
            return flags;
        }
        JsonNode begun = audit.get("begun");
        if (begun != null && begun.isBoolean() && !begun.booleanValue()) {
            flags.add("NOT_BEGUN");
        }
        AuditFields f = AuditFields.from(audit);
        if (f.serverElapsedMs() != null && f.clientElapsedMs() != null
                && (f.serverElapsedMs() - f.clientElapsedMs()) > CLIENT_GAP_LIMIT_MS) {
            flags.add("CLIENT_GAP>1.5s");
        }
        return flags;
    }

    record AuditFields(Long serverElapsedMs, Double clientElapsedMs, Boolean begun, Long issuedToSubmitMs) {
        static AuditFields from(JsonNode audit) {
            if (audit == null) return new AuditFields(null, null, null, null);
            return new AuditFields(
                    longOrNull(audit.get("serverElapsedMs")),
                    doubleOrNull(audit.get("clientElapsedMs")),
                    audit.get("begun") != null && audit.get("begun").isBoolean() ? audit.get("begun").booleanValue() : null,
                    longOrNull(audit.get("issuedToSubmitMs")));
        }

        private static Long longOrNull(JsonNode n) {
            return (n != null && n.isNumber()) ? n.longValue() : null;
        }

        private static Double doubleOrNull(JsonNode n) {
            return (n != null && n.isNumber()) ? n.doubleValue() : null;
        }
    }

    public record AttemptAuditRow(
            Long attemptId,
            Long userId,
            String nickname,
            int attemptNo,
            Integer score,
            String startedAt,
            String submittedAt,
            Long serverElapsedMs,
            Double clientElapsedMs,
            Boolean begun,
            Long issuedToSubmitMs,
            List<String> flags
    ) {}

    public record AttemptAuditDetail(
            Long attemptId,
            Long userId,
            String nickname,
            String questKey,
            int attemptNo,
            Integer score,
            String startedAt,
            String submittedAt,
            JsonNode audit,
            List<String> flags
    ) {}

    /**
     * 시상 미리보기 (저장 안 함).
     * 멱등성: 같은 eventId로 여러 번 호출해도 같은 결과.
     * 점령전 동기화(REQUIRES_NEW)를 읽기 트랜잭션 시작 전에 끝낸다(커넥션 이중 점유 방지).
     */
    public List<TimeRoomAward> preview(Long eventId) {
        territoryService.syncScores(eventId);
        return proxy().previewTx(eventId);
    }

    @Transactional(readOnly = true)
    public List<TimeRoomAward> previewTx(Long eventId) {
        eventRepository.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));

        return calculateAwards(eventId);
    }

    /**
     * 시상 확정 (비관적 락으로 직렬화).
     * 멱등성: 이미 확정되어 있으면 기존 결과 반환. force=true면 재계산.
     *
     * 트랜잭션 밖에서 종료 시각을 확인하고 점령전 점수를 동기화(REQUIRES_NEW)한 뒤, 프록시로 트랜잭션 구간을 연다.
     * 트랜잭션 안에서 syncScores 를 부르면 한 요청이 커넥션 2개를 잡아 풀 고갈로 멈춘 적이 있다.
     */
    public List<TimeRoomAward> finalize(Long eventId, boolean force) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));

        // 종료 전 확정 금지: territory 1등 점수 등이 종료 시점에 확정되므로 종료 전 확정하면 잘못된 결과가 고정된다.
        if (event.getEndAt() != null && nowUtc().isBefore(event.getEndAt())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이벤트 종료 후에 확정할 수 있어요.");
        }

        territoryService.syncScores(eventId); // 점령전 점수를 최신으로(별도 트랜잭션, 이후 읽기보다 먼저)

        return proxy().finalizeTx(eventId, force);
    }

    /**
     * 시상 확정 트랜잭션 구간. 1·2등 상 전체(FIRST + 퀘스트별 SECOND)를 하나의 트랜잭션에서 all-or-nothing 으로 저장한다.
     * - 기존 1·2등 행이 기대 집합과 같으면 그대로 반환(멱등).
     * - 기대 집합의 진부분집합이면(과거 부분 저장) 빠진 행만 채운다.
     * - 기대 집합과 어긋나면 409. force 면 지급 기록이 없을 때만 지우고 다시 계산한다.
     * 유니크 키 (event_id,user_id,tier,quest_key): FIRST 는 quest_key=NULL 이라 MySQL 이 NULL 을 서로 다른 값으로 취급해
     * DB 가 중복을 막지 못한다. 그래서 event 행 락 + 아래 키 비교로 막는다.
     */
    @Transactional
    public List<TimeRoomAward> finalizeTx(Long eventId, boolean force) {
        // event 행 FOR UPDATE로 락 (직렬화)
        entityManager.find(Event.class, eventId, LockModeType.PESSIMISTIC_WRITE);

        List<TimeRoomAward> existing = awardRepository.findByEventId(eventId).stream()
                .filter(a -> RANKED_TIERS.contains(a.getTier()))
                .toList();

        if (!existing.isEmpty() && !force) {
            List<TimeRoomAward> expected = calculateAwards(eventId).stream()
                    .filter(a -> RANKED_TIERS.contains(a.getTier()))
                    .toList();
            Set<String> have = existing.stream().map(TimeRoomAwardService::awardKey).collect(Collectors.toSet());
            Set<String> want = expected.stream().map(TimeRoomAwardService::awardKey).collect(Collectors.toSet());
            if (have.equals(want)) {
                // 이미 확정됨 - 기존 결과 반환
                syncParticipantAwards(eventId);
                return awardRepository.findByEventIdWithUser(eventId);
            }
            if (want.containsAll(have)) {
                // 과거 부분 저장: 빠진 행만 채운다(기존 행·지급 기록은 건드리지 않음)
                reviewService.requireReadyForAwards(eventId);
                List<TimeRoomAward> missing = expected.stream()
                        .filter(a -> !have.contains(awardKey(a)))
                        .toList();
                awardRepository.saveAll(missing);
                syncParticipantAwards(eventId);
                return awardRepository.findByEventIdWithUser(eventId);
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "이미 확정된 시상이 현재 계산 결과와 달라요. 확인 후 강제 재계산(force)으로 다시 확정해 주세요.");
        }

        // 지급 기록 보호: 1·2등 중 한 건이라도 지급 완료면 재계산하지 않는다. (force 로 기존 1·2등을 지우는 경우만 해당)
        if (existing.stream().anyMatch(TimeRoomAward::isDelivered)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 지급 처리된 상이 있어 재계산할 수 없어요.");
        }

        // 검토 확정 검증: 4개 퀘스트 1위 확정 + 확정 이후 1위 변동 없음
        reviewService.requireReadyForAwards(eventId);

        if (!existing.isEmpty()) {
            // 기존 1·2등 상을 삭제하고 재계산 (force 모드). 3등(참여) 상과 그 수령 기록은 건드리지 않는다.
            awardRepository.deleteAll(existing);
            // 같은 (event,user,tier,quest) 키를 재삽입하므로 DELETE를 먼저 반영 (Hibernate는 INSERT를 DELETE보다 먼저 flush)
            awardRepository.flush();
        }

        List<TimeRoomAward> ranked = calculateAwards(eventId).stream()
                .filter(a -> RANKED_TIERS.contains(a.getTier()))
                .toList();
        awardRepository.saveAll(ranked);
        syncParticipantAwards(eventId);
        return awardRepository.findByEventIdWithUser(eventId);
    }

    /** 시상 행 식별 키: tier|userId|questKey (questKey NULL 은 빈 문자열). */
    private static String awardKey(TimeRoomAward a) {
        return a.getTier().name() + "|" + a.getUser().getId() + "|" + (a.getQuestKey() == null ? "" : a.getQuestKey());
    }

    private static final Set<TimeRoomAwardTier> RANKED_TIERS = EnumSet.of(TimeRoomAwardTier.FIRST, TimeRoomAwardTier.SECOND);

    /** 한 번이라도 참여한 사람(관리자 제외) userId 목록. */
    private List<Long> participantUserIds(Long eventId) {
        return awardRepository.findParticipantUserIds(eventId).stream().map(Number::longValue).toList();
    }

    /**
     * 참여자에게 3등(PARTICIPANT) 상을 만든다. 이미 있으면 건너뛴다(멱등). 이벤트 진행 중에도 호출 가능.
     * 동시 호출로 같은 키가 겹치면 UNIQUE 제약이 막으므로, 호출부는 단일 관리자 요청 흐름에서만 쓴다.
     */
    @Transactional
    public void syncParticipantAwards(Long eventId) {
        Set<Long> have = awardRepository.findByEventIdAndTierWithUser(eventId, TimeRoomAwardTier.PARTICIPANT).stream()
                .map(a -> a.getUser().getId())
                .collect(Collectors.toSet());
        List<TimeRoomAward> add = new ArrayList<>();
        for (Long userId : participantUserIds(eventId)) {
            if (have.contains(userId)) continue;
            add.add(new TimeRoomAward(eventId, entityManager.getReference(User.class, userId), TimeRoomAwardTier.PARTICIPANT, null));
        }
        if (!add.isEmpty()) awardRepository.saveAll(add);
    }

    /**
     * 시상 계산 (저장 안 함).
     */
    private List<TimeRoomAward> calculateAwards(Long eventId) {
        List<TimeRoomAward> awards = new ArrayList<>();

        // 1. 한 번이라도 참여한 사람 조회
        List<Long> entryUserIds = participantUserIds(eventId);

        if (entryUserIds.isEmpty()) {
            return awards;
        }

        // 2. 종합 1위 계산 (관리자 검토 제외를 반영한 조정 후 순위)
        List<Long> overallRankUserIds = reviewService.adjustedOverallRanking(eventId).stream()
                .map(TimeRoomRankingService.RankRow::userId)
                .toList();
        Long firstPlaceUserId = !overallRankUserIds.isEmpty() ? overallRankUserIds.get(0) : null;

        if (firstPlaceUserId != null) {
            User firstPlaceUser = entityManager.getReference(User.class, firstPlaceUserId);
            awards.add(new TimeRoomAward(eventId, firstPlaceUser, TimeRoomAwardTier.FIRST, null));
        }

        // 3. 각 퀘스트 1위 → SECOND (고정 순서, 1인 1개)
        Set<Long> secondPlaceUsers = new HashSet<>();
        for (TimeRoomQuestHandler handler : questRegistry.all()) {
            String questKey = handler.key();
            // 감사(GOOD_WORDS)는 검토 제외·확정 대상이 아니므로 저장 점수 순위에서 사용자 단위 제외자만 빼고 1위를 고른다
            List<TimeRoomRankingService.RankRow> ranking = "GOOD_WORDS".equals(questKey)
                    ? reviewService.goodWordsAwardRanking(eventId)
                    : reviewService.adjustedQuestRanking(eventId, questKey);

            // 1위 찾기 (FIRST 및 이미 SECOND 수상자 제외)
            for (TimeRoomRankingService.RankRow row : ranking) {
                Long candidateUserId = row.userId();
                if (!candidateUserId.equals(firstPlaceUserId) && !secondPlaceUsers.contains(candidateUserId)) {
                    User secondPlaceUser = entityManager.getReference(User.class, candidateUserId);
                    awards.add(new TimeRoomAward(eventId, secondPlaceUser, TimeRoomAwardTier.SECOND, questKey));
                    secondPlaceUsers.add(candidateUserId);
                    break;
                }
            }
        }

        // 4. 모든 참여자 → PARTICIPANT (3등)
        for (Long userId : entryUserIds) {
            User user = entityManager.getReference(User.class, userId);
            awards.add(new TimeRoomAward(eventId, user, TimeRoomAwardTier.PARTICIPANT, null));
        }

        return awards;
    }

    /**
     * 현재 확정된 시상 목록 조회 (N+1 방지).
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAward> getAwards(Long eventId) {
        return awardRepository.findByEventIdWithUser(eventId);
    }

    /**
     * 특정 계층별 시상 조회.
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAward> getAwardsByTier(Long eventId, TimeRoomAwardTier tier) {
        return awardRepository.findByEventIdAndTierWithUser(eventId, tier);
    }

    /**
     * 특정 퀘스트의 2등 시상 조회.
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAward> getSecondPlaceAwardsByQuest(Long eventId, String questKey) {
        return awardRepository.findByEventIdTierAndQuestKeyWithUser(eventId, TimeRoomAwardTier.SECOND, questKey);
    }

    /**
     * 수령 완료 처리 (뽑기 수령 관리와 동일: 한 방향, 메모 선택). 이미 수령 완료면 그대로 반환(멱등).
     */
    @Transactional
    public TimeRoomAward markDelivered(Long eventId, Long awardId, String memo) {
        TimeRoomAward award = awardRepository.findById(awardId)
                .filter(a -> eventId.equals(a.getEventId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상을 찾을 수 없습니다."));
        if (award.isDelivered()) return award;
        award.setDelivered(true);
        award.setDeliveredAt(nowUtc());
        if (memo != null && !memo.isBlank()) {
            String m = memo.trim();
            award.setDeliveryMemo(m.length() > 255 ? m.substring(0, 255) : m);
        }
        return awardRepository.save(award);
    }

    /**
     * 수령 관리 목록. 먼저 참여자 3등 상을 동기화한 뒤 상태별로 돌려준다.
     * 정렬: 1등 → 2등(퀘스트 고정 순서) → 3등(닉네임). 수령 완료는 최근 수령 순.
     * @param delivered null 이면 전체
     */
    @Transactional
    public List<TimeRoomAwardDto> listDeliveries(Long eventId, Boolean delivered) {
        syncParticipantAwards(eventId);
        List<String> questOrder = questRegistry.all().stream().map(TimeRoomQuestHandler::key).toList();
        Comparator<TimeRoomAward> order = Comparator
                .comparing((TimeRoomAward a) -> a.getTier().ordinal())
                .thenComparing(a -> a.getQuestKey() == null ? -1 : questOrder.indexOf(a.getQuestKey()))
                .thenComparing(a -> Objects.toString(a.getUser().getNickname(), ""));
        if (Boolean.TRUE.equals(delivered)) {
            order = Comparator.comparing(TimeRoomAward::getDeliveredAt, Comparator.nullsLast(Comparator.reverseOrder()));
        }
        return awardRepository.findByEventIdWithUser(eventId).stream()
                .filter(a -> delivered == null || a.isDelivered() == delivered)
                .sorted(order)
                .map(TimeRoomAwardDto::from)
                .toList();
    }

    public record TimeRoomAwardDto(
            Long id,
            Long userId,
            String userNickname,
            String userName,
            String tier,
            String tierLabel,
            String prizeName,
            String questKey,
            boolean delivered,
            LocalDateTime deliveredAt,
            String deliveryMemo
    ) {
        public static TimeRoomAwardDto from(TimeRoomAward a) {
            return new TimeRoomAwardDto(
                    a.getId(),
                    a.getUser().getId(),
                    a.getUser().getNickname(),
                    a.getUser().getName(),
                    a.getTier().name(),
                    a.getTier().getLabel(),
                    a.getTier().getPrizeName(),
                    a.getQuestKey(),
                    a.isDelivered(),
                    a.getDeliveredAt(),
                    a.getDeliveryMemo());
        }
    }
}
