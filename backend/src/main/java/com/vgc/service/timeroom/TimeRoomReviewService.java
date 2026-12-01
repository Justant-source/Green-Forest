package com.vgc.service.timeroom;

import com.vgc.util.AppTime;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.timeroom.TimeRoomAttempt;
import com.vgc.entity.timeroom.TimeRoomAwardTier;
import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.entity.timeroom.TimeRoomExclusion;
import com.vgc.entity.timeroom.TimeRoomQuestConfirmation;
import com.vgc.repository.UserRepository;
import com.vgc.repository.timeroom.TimeRoomAttemptRepository;
import com.vgc.repository.timeroom.TimeRoomAwardRepository;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import com.vgc.repository.timeroom.TimeRoomCellHoldRepository;
import com.vgc.repository.timeroom.TimeRoomExclusionRepository;
import com.vgc.repository.timeroom.TimeRoomQuestConfirmationRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.service.timeroom.TimeRoomRankingService.RankRow;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 부정 의심 수동 검토: 제외(exclusion) 기록을 반영한 "조정 후" 순위와 퀘스트 1위 확정.
 *
 * 원본 time_room_bests / time_room_attempts 는 변경하지 않는다.
 * - 시도 퀘스트(MEMORY_CARDS, STOP_WATCH, NUMBER_GRID): 제외 시도가 있는 사용자만 제출 시도로 재계산.
 * - TERRITORY: 제외 사용자를 빼고 점령 시간으로 점수 재계산(achievedAt 은 bests 행 유지).
 * - GOOD_WORDS: 제외 대상이 아니다.
 * 제외가 하나도 없으면 원본 bests 기반 순위와 동일한 결과를 낸다.
 */
@Service
public class TimeRoomReviewService {

    /** 순위가 매겨지는 퀘스트 (고정 순서). */
    public static final List<String> RANKED_QUESTS = List.of("MEMORY_CARDS", "STOP_WATCH", "NUMBER_GRID", "TERRITORY");
    private static final String TERRITORY = "TERRITORY";
    private static final String GOOD_WORDS = "GOOD_WORDS";
    private static final String OVERALL = "OVERALL";

    /** 퀘스트 순위: 점수 desc, 동점이면 더 최근에 그 점수를 낸 사람이 위(achievedAt desc), userId asc. */
    private static final com.fasterxml.jackson.databind.ObjectMapper TIE_MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();

    private static final Comparator<RankRow> QUEST_ORDER = (a, b) -> {
        int c = Integer.compare(b.score(), a.score());
        if (c != 0) return c;
        c = b.achievedAt().compareTo(a.achievedAt());
        if (c != 0) return c;
        return Long.compare(a.userId(), b.userId());
    };

    private final EventRepository eventRepository;
    private final EntityManager entityManager;
    private final UserRepository userRepository;
    private final TimeRoomBestRepository bestRepository;
    private final TimeRoomAttemptRepository attemptRepository;
    private final TimeRoomAwardRepository awardRepository;
    private final TimeRoomCellHoldRepository holdRepository;
    private final TimeRoomExclusionRepository exclusionRepository;
    private final TimeRoomQuestConfirmationRepository confirmationRepository;
    private final TimeRoomQuestRegistry questRegistry;
    private final TimeRoomTerritoryService territoryService;

    /**
     * 자기 프록시. 점령전 점수 동기화(syncScores = REQUIRES_NEW)를 트랜잭션 시작 전에 끝내기 위해,
     * 비트랜잭션 진입 메서드가 동기화 후 이 프록시로 트랜잭션 메서드를 호출한다(자기 호출은 프록시를 안 거치므로).
     * 단위 테스트(new 로 생성)에서는 null → this 로 폴백.
     */
    @Autowired
    @Lazy
    private TimeRoomReviewService self;

    private TimeRoomReviewService proxy() {
        return self != null ? self : this;
    }

    public TimeRoomReviewService(EventRepository eventRepository,
                                 EntityManager entityManager,
                                 UserRepository userRepository,
                                 TimeRoomBestRepository bestRepository,
                                 TimeRoomAttemptRepository attemptRepository,
                                 TimeRoomAwardRepository awardRepository,
                                 TimeRoomCellHoldRepository holdRepository,
                                 TimeRoomExclusionRepository exclusionRepository,
                                 TimeRoomQuestConfirmationRepository confirmationRepository,
                                 TimeRoomQuestRegistry questRegistry,
                                 TimeRoomTerritoryService territoryService) {
        this.eventRepository = eventRepository;
        this.entityManager = entityManager;
        this.userRepository = userRepository;
        this.bestRepository = bestRepository;
        this.attemptRepository = attemptRepository;
        this.awardRepository = awardRepository;
        this.holdRepository = holdRepository;
        this.exclusionRepository = exclusionRepository;
        this.confirmationRepository = confirmationRepository;
        this.questRegistry = questRegistry;
        this.territoryService = territoryService;
    }

    // ===== 공개 순위 / 시상 계산용 조회 =====

    /**
     * 공개 순위. 퀘스트(또는 OVERALL)에 확정이 있을 때만 조정 후 순위를 쓰고, 없으면 원본 순위를 쓴다.
     * OVERALL 은 순위 대상 4개 퀘스트가 모두 확정됐을 때만 조정 후 순위를 쓴다.
     */
    @Transactional(readOnly = true)
    public List<RankRow> publicRanking(Long eventId, String questKey) {
        // 덕담은 시상·검토(제외) 대상이 아니므로 확정 여부와 무관하게 저장된 점수 그대로 공개 순위를 매긴다
        if (GOOD_WORDS.equals(questKey)) return bestRows(eventId, questKey);
        if (OVERALL.equals(questKey)) {
            return allConfirmed(eventId) ? adjustedOverallRanking(eventId) : originalOverallRanking(eventId);
        }
        if (confirmationRepository.findByEventIdAndQuestKey(eventId, questKey).isPresent()) {
            return adjustedQuestRanking(eventId, questKey);
        }
        return originalQuestRanking(eventId, questKey);
    }

    /** 조정 후 퀘스트 순위 (점수 desc, achievedAt desc). GOOD_WORDS 는 빈 목록. */
    @Transactional(readOnly = true)
    public List<RankRow> adjustedQuestRanking(Long eventId, String questKey) {
        if (GOOD_WORDS.equals(questKey)) return List.of();
        return questRows(eventId, questKey, activeExclusions(eventId));
    }

    /**
     * 감사(GOOD_WORDS) 2등 시상 후보 순위. 저장 점수 순위(공개 순위와 같음)에서
     * 사용자 단위로 제외된 사람(점령전 사용자 제외 = 부정 판정)을 뺀다. 감사 점수 자체는 제외 대상이 아니다.
     */
    @Transactional(readOnly = true)
    public List<RankRow> goodWordsAwardRanking(Long eventId) {
        Set<Long> disqualified = activeExclusions(eventId).stream()
                .filter(x -> x.getAttemptId() == null)
                .map(TimeRoomExclusion::getUserId)
                .collect(Collectors.toSet());
        return bestRows(eventId, GOOD_WORDS).stream()
                .filter(r -> !disqualified.contains(r.userId()))
                .toList();
    }

    /** 조정 후 종합 순위 (퀘스트별 조정 점수 합 desc, 마지막 달성 asc). 제외가 없으면 원본 순위와 같다. */
    @Transactional(readOnly = true)
    public List<RankRow> adjustedOverallRanking(Long eventId) {
        List<TimeRoomExclusion> active = activeExclusions(eventId);
        if (active.isEmpty()) return originalOverallRanking(eventId);

        Map<Long, long[]> sums = new HashMap<>();              // userId -> [sum]
        Map<Long, LocalDateTime> maxAt = new HashMap<>();      // userId -> max achievedAt
        for (var handler : questRegistry.all()) {
            for (RankRow r : questRows(eventId, handler.key(), active)) {
                sums.computeIfAbsent(r.userId(), k -> new long[1])[0] += r.score();
                maxAt.merge(r.userId(), r.achievedAt(), (x, y) -> x.isAfter(y) ? x : y);
            }
        }
        return sums.entrySet().stream()
                .map(e -> new RankRow(e.getKey(), (int) e.getValue()[0], maxAt.get(e.getKey())))
                .sorted((a, b) -> {
                    int c = Long.compare(b.score(), a.score());
                    if (c != 0) return c;
                    c = a.achievedAt().compareTo(b.achievedAt());
                    if (c != 0) return c;
                    return Long.compare(a.userId(), b.userId());
                })
                .toList();
    }

    /** 현재 조정 후 1위 (없으면 null). */
    @Transactional(readOnly = true)
    public RankRow adjustedFirst(Long eventId, String questKey) {
        List<RankRow> rows = adjustedQuestRanking(eventId, questKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 시상 확정 전 검증. 4개 퀘스트 모두 확정돼 있고, 확정 이후 1위가 바뀌지 않았어야 한다.
     */
    @Transactional(readOnly = true)
    public void requireReadyForAwards(Long eventId) {
        Map<String, TimeRoomQuestConfirmation> confs = confirmationsByQuest(eventId);
        for (String key : RANKED_QUESTS) {
            if (!confs.containsKey(key)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "모든 퀘스트 1위를 먼저 확정해 주세요.");
            }
        }
        for (String key : RANKED_QUESTS) {
            RankRow first = adjustedFirst(eventId, key);
            Long currentFirst = first == null ? null : first.userId();
            if (!Objects.equals(currentFirst, confs.get(key).getFirstUserId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "확정 이후 순위가 바뀐 퀘스트가 있어요. 다시 확정해 주세요.");
            }
        }
    }

    // ===== 관리자 조회 =====

    /**
     * 점령전 점수를 먼저 동기화(REQUIRES_NEW)한 뒤 읽기 트랜잭션을 연다.
     * 트랜잭션 안에서 부르면 요청이 커넥션을 2개 잡아 풀 고갈로 멈출 수 있다(TimeRoomService.ranking 주석 참고).
     */
    public ReviewView review(Long eventId) {
        territoryService.syncScores(eventId);
        return proxy().reviewTx(eventId);
    }

    @Transactional
    public ReviewView reviewTx(Long eventId) {
        Event event = loadEvent(eventId);

        List<TimeRoomExclusion> active = activeExclusions(eventId);
        Map<String, TimeRoomQuestConfirmation> confs = confirmationsByQuest(eventId);
        LocalDateTime now = nowUtc();
        boolean ended = !now.isBefore(event.getEndAt());

        // 화면에 나올 사용자 전원을 한 번에 로드
        Set<Long> userIds = new HashSet<>();
        for (var handler : questRegistry.all()) {
            for (TimeRoomBest b : bestRepository.findQuestRanking(eventId, handler.key())) userIds.add(b.getUser().getId());
        }
        for (TimeRoomQuestConfirmation c : confs.values()) if (c.getFirstUserId() != null) userIds.add(c.getFirstUserId());
        for (TimeRoomExclusion e : active) userIds.add(e.getUserId());
        Map<Long, User> users = loadUsers(userIds);

        List<QuestView> quests = new ArrayList<>();
        for (String key : RANKED_QUESTS) {
            List<TimeRoomBest> bests = bestRepository.findQuestRanking(eventId, key);
            Map<Long, TimeRoomBest> origByUser = new HashMap<>();
            for (TimeRoomBest b : bests) origByUser.put(b.getUser().getId(), b);

            List<RankRow> adjusted = questRows(eventId, key, active);
            Set<Long> adjustedUsers = adjusted.stream().map(RankRow::userId).collect(Collectors.toSet());
            Set<Long> userExcluded = new HashSet<>();
            Map<Long, Integer> attemptExcluded = new HashMap<>();
            for (TimeRoomExclusion e : active) {
                if (!key.equals(e.getQuestKey())) continue;
                if (e.getAttemptId() == null) userExcluded.add(e.getUserId());
                else attemptExcluded.merge(e.getUserId(), 1, Integer::sum);
            }

            List<RankLine> ranking = new ArrayList<>();
            int rank = 0;
            for (RankRow r : adjusted) {
                TimeRoomBest orig = origByUser.get(r.userId());
                ranking.add(new RankLine(++rank, r.userId(), nick(users, r.userId()), name(users, r.userId()),
                        orig == null ? null : orig.getBestScore(), r.score(),
                        userExcluded.contains(r.userId()), attemptExcluded.getOrDefault(r.userId(), 0)));
            }
            // 조정 후 사라진 사용자(제외로 기록이 전부 빠진 경우)는 맨 뒤에 순위 없이 표시
            for (TimeRoomBest b : bests) {
                Long uid = b.getUser().getId();
                if (adjustedUsers.contains(uid)) continue;
                ranking.add(new RankLine(null, uid, nick(users, uid), name(users, uid),
                        b.getBestScore(), null,
                        userExcluded.contains(uid), attemptExcluded.getOrDefault(uid, 0)));
            }

            TimeRoomQuestConfirmation conf = confs.get(key);
            ConfirmedView confirmed = null;
            if (conf != null) {
                Long currentFirst = adjusted.isEmpty() ? null : adjusted.get(0).userId();
                confirmed = new ConfirmedView(conf.getFirstUserId(), nick(users, conf.getFirstUserId()),
                        name(users, conf.getFirstUserId()), conf.getFirstScore(),
                        AppTime.isoUtc(conf.getConfirmedAt()), conf.getConfirmedBy(),
                        !Objects.equals(currentFirst, conf.getFirstUserId()));
            }
            quests.add(new QuestView(key, questTitle(key), TERRITORY.equals(key) ? "USER" : "ATTEMPT",
                    confirmed, ranking));
        }

        // 종합: 조정 후 순위 + 원본 합계
        Map<Long, Integer> originalTotals = new HashMap<>();
        for (var handler : questRegistry.all()) {
            for (TimeRoomBest b : bestRepository.findQuestRanking(eventId, handler.key())) {
                originalTotals.merge(b.getUser().getId(), b.getBestScore(), Integer::sum);
            }
        }
        List<RankRow> overall = adjustedOverallRanking(eventId);
        Set<Long> overallUsers = overall.stream().map(RankRow::userId).collect(Collectors.toSet());
        List<OverallLine> overallLines = new ArrayList<>();
        int orank = 0;
        for (RankRow r : overall) {
            overallLines.add(new OverallLine(++orank, r.userId(), nick(users, r.userId()), name(users, r.userId()),
                    originalTotals.getOrDefault(r.userId(), 0), r.score()));
        }
        for (Map.Entry<Long, Integer> e : originalTotals.entrySet()) {
            if (overallUsers.contains(e.getKey())) continue;
            overallLines.add(new OverallLine(null, e.getKey(), nick(users, e.getKey()), name(users, e.getKey()),
                    e.getValue(), null));
        }

        List<ExclusionView> exclusions = active.stream()
                .map(e -> exclusionView(e, users))
                .toList();

        boolean allConfirmed = confs.keySet().containsAll(RANKED_QUESTS);
        boolean awardsFinalized = rankedAwardsExist(eventId);
        return new ReviewView(ended, allConfirmed, awardsFinalized, quests, overallLines, exclusions);
    }

    // ===== 관리자 변경 (이벤트 행 잠금으로 직렬화) =====

    /** 제외 추가. 동일한 활성 제외가 있으면 기존 행을 돌려준다(멱등). */
    @Transactional
    public ExclusionView addExclusion(Long eventId, Long adminId, ExclusionRequest req) {
        String questKey = req.questKey() == null ? "" : req.questKey().trim();
        if (!RANKED_QUESTS.contains(questKey)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제외할 수 없는 퀘스트예요.");
        }
        String reason = req.reason() == null ? "" : req.reason().trim();
        if (reason.isEmpty() || reason.length() > 300) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사유는 1~300자로 입력해 주세요.");
        }
        if (req.userId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사용자를 지정해 주세요.");
        }
        boolean territory = TERRITORY.equals(questKey);
        if (territory && req.attemptId() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "점령전은 사용자 단위로만 제외할 수 있어요.");
        }
        if (!territory && req.attemptId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제외할 시도를 지정해 주세요.");
        }

        lockEvent(eventId);
        requireNoAwards(eventId);
        requireNotConfirmed(eventId, questKey);

        User user = userRepository.findById(req.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."));

        if (territory) {
            Optional<TimeRoomExclusion> existing = exclusionRepository.findActiveUserLevel(eventId, questKey, user.getId());
            if (existing.isPresent()) return exclusionView(existing.get(), loadUsers(List.of(user.getId())));
        } else {
            TimeRoomAttempt attempt = attemptRepository.findById(req.attemptId())
                    .filter(a -> eventId.equals(a.getEventId()) && questKey.equals(a.getQuestKey())
                            && a.getUser().getId().equals(user.getId()) && a.getSubmittedAt() != null)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "해당 사용자의 제출된 시도가 아니에요."));
            Optional<TimeRoomExclusion> existing = exclusionRepository
                    .findFirstByEventIdAndQuestKeyAndUserIdAndAttemptIdAndRevokedAtIsNull(
                            eventId, questKey, user.getId(), attempt.getId());
            if (existing.isPresent()) return exclusionView(existing.get(), loadUsers(List.of(user.getId())));
        }

        TimeRoomExclusion saved = exclusionRepository.save(new TimeRoomExclusion(
                eventId, questKey, user.getId(), territory ? null : req.attemptId(),
                reason, adminId, nowUtc()));
        return exclusionView(saved, Map.of(user.getId(), user));
    }

    /** 제외 취소(소프트 삭제). 이미 취소된 행이면 현재 상태를 그대로 돌려준다(멱등). */
    @Transactional
    public ExclusionView revokeExclusion(Long eventId, Long adminId, Long exclusionId) {
        lockEvent(eventId);
        TimeRoomExclusion e = exclusionRepository.findById(exclusionId)
                .filter(x -> eventId.equals(x.getEventId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "제외 기록을 찾을 수 없어요."));
        if (e.getRevokedAt() != null) {
            return exclusionView(e, loadUsers(List.of(e.getUserId())));
        }
        requireNoAwards(eventId);
        requireNotConfirmed(eventId, e.getQuestKey());
        e.setRevokedAt(nowUtc());
        e.setRevokedBy(adminId);
        exclusionRepository.save(e);
        return exclusionView(e, loadUsers(List.of(e.getUserId())));
    }

    /** 퀘스트 1위 확정. 조정 후 현재 1위를 저장한다(재확정은 덮어쓰기). 이벤트 종료 후에만 가능. */
    public ConfirmedView confirm(Long eventId, Long adminId, String questKey) {
        requireRankedQuest(questKey);
        // 점령전 점수를 먼저 동기화(REQUIRES_NEW). 트랜잭션 안에서 부르면 커넥션을 2개 잡는다.
        territoryService.syncScores(eventId);
        return proxy().confirmTx(eventId, adminId, questKey);
    }

    @Transactional
    public ConfirmedView confirmTx(Long eventId, Long adminId, String questKey) {
        requireRankedQuest(questKey);
        Event event = lockEvent(eventId);
        LocalDateTime now = nowUtc();
        if (now.isBefore(event.getEndAt())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이벤트 종료 후에 확정할 수 있어요.");
        }
        requireNoAwards(eventId); // 시상 확정 후 재확정 금지 (확정 기록과 시상 결과가 어긋나지 않게)

        RankRow first = adjustedFirst(eventId, questKey);
        Long firstUserId = first == null ? null : first.userId();
        Integer firstScore = first == null ? null : first.score();

        TimeRoomQuestConfirmation conf = confirmationRepository.findByEventIdAndQuestKey(eventId, questKey)
                .orElseGet(() -> new TimeRoomQuestConfirmation(eventId, questKey, null, null, adminId, now));
        conf.setFirstUserId(firstUserId);
        conf.setFirstScore(firstScore);
        conf.setConfirmedBy(adminId);
        conf.setConfirmedAt(now);
        confirmationRepository.save(conf);

        Map<Long, User> users = loadUsers(firstUserId == null ? List.of() : List.of(firstUserId));
        return new ConfirmedView(firstUserId, nick(users, firstUserId), name(users, firstUserId), firstScore,
                now.toString(), adminId, false);
    }

    /** 퀘스트 1위 확정 취소. 시상 확정 후에는 409. */
    @Transactional
    public void unconfirm(Long eventId, String questKey) {
        requireRankedQuest(questKey);
        lockEvent(eventId);
        requireNoAwards(eventId);
        confirmationRepository.findByEventIdAndQuestKey(eventId, questKey)
                .ifPresent(confirmationRepository::delete);
    }

    // ===== 내부 구현 =====

    /** 퀘스트 한 개의 조정 후 행 (점수 desc, 동점은 원기록 감점 asc → achievedAt desc → userId asc). */
    private List<RankRow> questRows(Long eventId, String questKey, List<TimeRoomExclusion> active) {
        List<TimeRoomBest> bests = bestRepository.findQuestRanking(eventId, questKey);
        List<TimeRoomExclusion> mine = active.stream().filter(e -> questKey.equals(e.getQuestKey())).toList();
        if (mine.isEmpty()) {
            return withTieBreak(eventId, questKey,
                    bests.stream().map(b -> new RankRow(b.getUser().getId(), b.getBestScore(), b.getAchievedAt())).toList(),
                    Set.of());
        }
        if (TERRITORY.equals(questKey)) {
            return territoryRows(eventId, bests, mine);
        }
        return attemptRows(eventId, questKey, bests, mine);
    }

    private List<RankRow> attemptRows(Long eventId, String questKey, List<TimeRoomBest> bests, List<TimeRoomExclusion> mine) {
        Map<Long, Set<Long>> excludedByUser = new HashMap<>();
        for (TimeRoomExclusion e : mine) {
            if (e.getAttemptId() != null) {
                excludedByUser.computeIfAbsent(e.getUserId(), k -> new HashSet<>()).add(e.getAttemptId());
            }
        }
        List<RankRow> rows = new ArrayList<>();
        for (TimeRoomBest b : bests) {
            Long uid = b.getUser().getId();
            Set<Long> excluded = excludedByUser.get(uid);
            if (excluded == null) {
                rows.add(new RankRow(uid, b.getBestScore(), b.getAchievedAt()));
                continue;
            }
            bestOfRemainingAttempts(eventId, uid, questKey, excluded).ifPresent(rows::add);
        }
        rows.sort(QUEST_ORDER);
        Set<Long> excludedAttemptIds = new HashSet<>();
        excludedByUser.values().forEach(excludedAttemptIds::addAll);
        return withTieBreak(eventId, questKey, rows, excludedAttemptIds);
    }

    /** 제외되지 않은 제출 시도 중 최고 점수(동점은 가장 최근 제출). 남은 시도가 없으면 empty. */
    @SuppressWarnings("unchecked")
    private Optional<RankRow> bestOfRemainingAttempts(Long eventId, Long userId, String questKey, Set<Long> excludedIds) {
        List<Object[]> rows = entityManager.createQuery(
                        "SELECT a.id, a.score, a.submittedAt FROM TimeRoomAttempt a " +
                        "WHERE a.eventId = :eventId AND a.user.id = :userId AND a.questKey = :questKey " +
                        "AND a.submittedAt IS NOT NULL AND a.score IS NOT NULL", Object[].class)
                .setParameter("eventId", eventId)
                .setParameter("userId", userId)
                .setParameter("questKey", questKey)
                .getResultList();
        int bestScore = -1;
        LocalDateTime at = null;
        for (Object[] r : rows) {
            if (excludedIds.contains((Long) r[0])) continue;
            int score = ((Number) r[1]).intValue();
            LocalDateTime submitted = (LocalDateTime) r[2];
            if (score > bestScore) {
                bestScore = score;
                at = submitted;
            } else if (score == bestScore && submitted.isAfter(at)) {
                at = submitted;
            }
        }
        return bestScore < 0 ? Optional.empty() : Optional.of(new RankRow(userId, bestScore, at));
    }

    /** TERRITORY: 제외 사용자를 뺀 점령 시간으로 점수 재계산. achievedAt 은 bests 행 유지. */
    private List<RankRow> territoryRows(Long eventId, List<TimeRoomBest> bests, List<TimeRoomExclusion> mine) {
        Set<Long> excludedUsers = mine.stream().map(TimeRoomExclusion::getUserId).collect(Collectors.toSet());
        Event event = loadEvent(eventId);
        LocalDateTime now = nowUtc();
        LocalDateTime endAt = event.getEndAt();
        LocalDateTime cap = now.isAfter(endAt) ? endAt : now;

        Map<Long, Long> millis = new HashMap<>();
        for (Object[] r : holdRepository.sumMillisByUser(eventId, cap)) {
            long uid = ((Number) r[0]).longValue();
            if (excludedUsers.contains(uid)) continue;
            millis.put(uid, ((Number) r[1]).longValue());
        }
        Map<Long, Integer> scores = TimeRoomTerritoryScoring.scores(millis, !now.isBefore(endAt));

        Map<Long, TimeRoomBest> byUser = new HashMap<>();
        for (TimeRoomBest b : bests) byUser.put(b.getUser().getId(), b);
        List<RankRow> rows = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : scores.entrySet()) {
            TimeRoomBest b = byUser.get(e.getKey());
            if (b == null) continue; // bests 행이 없으면 달성 시각을 알 수 없어 제외 (원본 순위에도 없음)
            rows.add(new RankRow(e.getKey(), e.getValue(), b.getAchievedAt()));
        }
        rows.sort(QUEST_ORDER);
        return rows;
    }

    private List<RankRow> originalQuestRanking(Long eventId, String questKey) {
        if (GOOD_WORDS.equals(questKey)) return List.of();
        return withTieBreak(eventId, questKey, bestRows(eventId, questKey), Set.of());
    }

    /**
     * 동점 재정렬. 같은 점수끼리는 그 점수를 낸 시도의 원기록 감점(handler.tieBreakPenalty, 낮을수록 위)으로 가린다
     * (예: 숫자판 1000점 공동이면 더 빠른 사람이 1위). 감점을 알 수 없으면 뒤로, 그래도 같으면 기존 규칙(QUEST_ORDER).
     * 같은 점수 시도가 여럿이면 그중 가장 좋은 원기록을 쓴다. 제외된 시도는 보지 않는다. TERRITORY·GOOD_WORDS 는 그대로.
     */
    private List<RankRow> withTieBreak(Long eventId, String questKey, List<RankRow> rows, Set<Long> excludedAttemptIds) {
        if (rows.size() < 2 || TERRITORY.equals(questKey) || GOOD_WORDS.equals(questKey)) return rows;
        TimeRoomQuestHandler handler = questRegistry.get(questKey);
        if (handler == null) return rows;

        Map<Integer, Long> countByScore = rows.stream()
                .collect(Collectors.groupingBy(RankRow::score, Collectors.counting()));
        Map<Long, Integer> tiedScoreByUser = new HashMap<>();
        for (RankRow r : rows) {
            if (countByScore.get(r.score()) > 1) tiedScoreByUser.put(r.userId(), r.score());
        }
        if (tiedScoreByUser.isEmpty()) return rows;

        List<TimeRoomAttempt> attempts = entityManager.createQuery(
                        "SELECT a FROM TimeRoomAttempt a WHERE a.eventId = :eventId AND a.questKey = :questKey " +
                        "AND a.user.id IN :userIds AND a.submittedAt IS NOT NULL AND a.score IS NOT NULL",
                        TimeRoomAttempt.class)
                .setParameter("eventId", eventId)
                .setParameter("questKey", questKey)
                .setParameter("userIds", tiedScoreByUser.keySet())
                .getResultList();
        Map<Long, Double> penaltyByUser = new HashMap<>();
        for (TimeRoomAttempt a : attempts) {
            Long uid = a.getUser().getId();
            if (excludedAttemptIds.contains(a.getId()) || !tiedScoreByUser.get(uid).equals(a.getScore())) continue;
            Double p = tieBreakPenaltyOf(handler, eventId, a);
            if (p != null) penaltyByUser.merge(uid, p, Math::min);
        }

        Comparator<RankRow> order = Comparator.comparingInt(RankRow::score).reversed()
                .thenComparing(r -> penaltyByUser.get(r.userId()), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(QUEST_ORDER);
        List<RankRow> sorted = new ArrayList<>(rows);
        sorted.sort(order);
        return sorted;
    }

    /** 제출 때 저장한 _audit(제출 본문·서버 경과시간)로 판정 맥락을 복원해 원기록 감점을 구한다. 기록이 없으면 null. */
    @SuppressWarnings("unchecked")
    private Double tieBreakPenaltyOf(TimeRoomQuestHandler handler, Long eventId, TimeRoomAttempt a) {
        try {
            Map<String, Object> payload = TIE_MAPPER.readValue(a.getStartPayload(), Map.class);
            if (!(payload.get("_audit") instanceof Map<?, ?> audit)
                    || !(audit.get("submission") instanceof Map<?, ?> submission)
                    || !(audit.get("serverElapsedMs") instanceof Number serverMs)) {
                return null;
            }
            LocalDateTime end = a.getSubmittedAt();
            LocalDateTime start = end.minus(java.time.Duration.ofMillis(serverMs.longValue()));
            TimeRoomAttemptContext ctx = new TimeRoomAttemptContext(eventId, a.getUser().getId(), a.getId(),
                    a.getAttemptNo(), start, end, payload);
            return handler.tieBreakPenalty(ctx, (Map<String, Object>) submission);
        } catch (Exception e) {
            return null;
        }
    }

    private List<RankRow> bestRows(Long eventId, String questKey) {
        return bestRepository.findQuestRanking(eventId, questKey).stream()
                .map(b -> new RankRow(b.getUser().getId(), b.getBestScore(), b.getAchievedAt()))
                .toList();
    }

    /** 제외가 없을 때와 같은 방식의 원본 종합 순위 (TimeRoomRankingService.overallRanking 과 동일 규칙). */
    private List<RankRow> originalOverallRanking(Long eventId) {
        List<Long> ids = bestRepository.findOverallRankingUserIds(eventId);
        return ids.stream().map(uid -> {
            List<TimeRoomBest> bests = bestRepository.findAllByEventIdAndUserId(eventId, uid);
            int total = bests.stream().mapToInt(TimeRoomBest::getBestScore).sum();
            LocalDateTime latest = bests.stream().map(TimeRoomBest::getAchievedAt)
                    .max(LocalDateTime::compareTo).orElse(nowUtc());
            return new RankRow(uid, total, latest);
        }).toList();
    }

    private List<TimeRoomExclusion> activeExclusions(Long eventId) {
        return exclusionRepository.findByEventIdAndRevokedAtIsNullOrderByIdAsc(eventId);
    }

    private Map<String, TimeRoomQuestConfirmation> confirmationsByQuest(Long eventId) {
        Map<String, TimeRoomQuestConfirmation> m = new HashMap<>();
        for (TimeRoomQuestConfirmation c : confirmationRepository.findByEventId(eventId)) m.put(c.getQuestKey(), c);
        return m;
    }

    private boolean allConfirmed(Long eventId) {
        return confirmationsByQuest(eventId).keySet().containsAll(RANKED_QUESTS);
    }

    private Event loadEvent(Long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));
    }

    private Event lockEvent(Long eventId) {
        Event event = entityManager.find(Event.class, eventId, LockModeType.PESSIMISTIC_WRITE);
        if (event == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다.");
        }
        return event;
    }

    private void requireRankedQuest(String questKey) {
        if (questKey == null || !RANKED_QUESTS.contains(questKey)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제외·확정할 수 없는 퀘스트예요.");
        }
    }

    /** 1·2등 상이 저장됐는지. 3등(참여) 상은 참여 즉시 생기므로 '시상 확정' 판단에서 뺀다. */
    private boolean rankedAwardsExist(Long eventId) {
        return awardRepository.countByEventIdAndTierIn(eventId,
                EnumSet.of(TimeRoomAwardTier.FIRST, TimeRoomAwardTier.SECOND)) > 0;
    }

    private void requireNoAwards(Long eventId) {
        if (rankedAwardsExist(eventId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "시상이 이미 확정됐어요.");
        }
    }

    private void requireNotConfirmed(Long eventId, String questKey) {
        if (confirmationRepository.findByEventIdAndQuestKey(eventId, questKey).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "확정을 취소한 뒤 변경해 주세요.");
        }
    }

    private Map<Long, User> loadUsers(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, User> m = new HashMap<>();
        for (User u : userRepository.findAllById(ids)) m.put(u.getId(), u);
        return m;
    }

    private ExclusionView exclusionView(TimeRoomExclusion e, Map<Long, User> users) {
        Integer attemptScore = e.getAttemptId() == null ? null
                : attemptRepository.findById(e.getAttemptId()).map(TimeRoomAttempt::getScore).orElse(null);
        return new ExclusionView(e.getId(), e.getQuestKey(), e.getUserId(), nick(users, e.getUserId()),
                name(users, e.getUserId()), e.getAttemptId(), attemptScore, e.getReason(),
                e.getCreatedAt() == null ? null : AppTime.isoUtc(e.getCreatedAt()));
    }

    private static String nick(Map<Long, User> users, Long id) {
        User u = id == null ? null : users.get(id);
        return u == null ? null : u.getNickname();
    }

    private static String name(Map<Long, User> users, Long id) {
        User u = id == null ? null : users.get(id);
        return u == null ? null : u.getName();
    }

    private String questTitle(String key) {
        var h = questRegistry.get(key);
        return h == null ? key : h.title();
    }

    private static LocalDateTime nowUtc() {
        return AppTime.nowUtc();
    }

    // ===== DTO =====

    /** 관리자 제외 추가 요청. attemptId 는 시도 퀘스트에서만, 사유는 trim 후 1~300자. */
    public record ExclusionRequest(String questKey, Long userId, Long attemptId, String reason) {}

    public record ReviewView(boolean eventEnded, boolean allConfirmed, boolean awardsFinalized,
                             List<QuestView> quests, List<OverallLine> overall, List<ExclusionView> exclusions) {}

    public record QuestView(String questKey, String title, String exclusionMode,
                            ConfirmedView confirmed, List<RankLine> ranking) {}

    public record ConfirmedView(Long firstUserId, String firstNickname, String firstName, Integer firstScore,
                                String confirmedAt, Long confirmedBy, boolean stale) {}

    /** rank 가 null 이면 조정 후 순위에서 빠진 사용자(adjustedScore 도 null). */
    public record RankLine(Integer rank, Long userId, String nickname, String name,
                           Integer originalScore, Integer adjustedScore,
                           boolean userExcluded, int excludedAttempts) {}

    /** rank 가 null 이면 조정 후 종합 순위에서 빠진 사용자(adjustedTotal 도 null). */
    public record OverallLine(Integer rank, Long userId, String nickname, String name,
                              int originalTotal, Integer adjustedTotal) {}

    public record ExclusionView(Long id, String questKey, Long userId, String nickname, String name,
                                Long attemptId, Integer attemptScore, String reason, String createdAt) {}
}
