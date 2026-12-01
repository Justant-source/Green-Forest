package com.vgc.service.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.timeroom.TimeRoomAttempt;
import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.entity.timeroom.TimeRoomExclusion;
import com.vgc.entity.timeroom.TimeRoomQuestConfirmation;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.*;
import com.vgc.service.timeroom.TimeRoomRankingService.RankRow;
import com.vgc.service.timeroom.TimeRoomReviewService.ExclusionRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TimeRoomReviewServiceTest {

    private static final long EVENT_ID = 3L;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final List<String> KEYS = List.of("MEMORY_CARDS", "STOP_WATCH", "NUMBER_GRID", "TERRITORY", "GOOD_WORDS");

    private EventRepository eventRepository;
    private EntityManager entityManager;
    private TimeRoomBestRepository bestRepository;
    private TimeRoomAttemptRepository attemptRepository;
    private TimeRoomAwardRepository awardRepository;
    private TimeRoomCellHoldRepository holdRepository;
    private TimeRoomExclusionRepository exclusionRepository;
    private TimeRoomQuestConfirmationRepository confirmationRepository;
    private TimeRoomReviewService service;
    private UserRepository userRepository;

    private final Map<Long, User> users = new HashMap<>();
    private TimeRoomQuestRegistry registry;

    @BeforeEach
    void setUp() {
        eventRepository = mock(EventRepository.class);
        entityManager = mock(EntityManager.class);
        bestRepository = mock(TimeRoomBestRepository.class);
        attemptRepository = mock(TimeRoomAttemptRepository.class);
        awardRepository = mock(TimeRoomAwardRepository.class);
        holdRepository = mock(TimeRoomCellHoldRepository.class);
        exclusionRepository = mock(TimeRoomExclusionRepository.class);
        confirmationRepository = mock(TimeRoomQuestConfirmationRepository.class);
        userRepository = mock(UserRepository.class);

        registry = mock(TimeRoomQuestRegistry.class);
        List<TimeRoomQuestHandler> handlers = new ArrayList<>();
        for (String k : KEYS) {
            TimeRoomQuestHandler h = mock(TimeRoomQuestHandler.class);
            when(h.key()).thenReturn(k);
            when(h.title()).thenReturn(k);
            handlers.add(h);
        }
        when(registry.all()).thenReturn(handlers);

        service = new TimeRoomReviewService(eventRepository, entityManager, userRepository, bestRepository,
                attemptRepository, awardRepository, holdRepository, exclusionRepository, confirmationRepository,
                registry, mock(TimeRoomTerritoryService.class));

        when(exclusionRepository.findByEventIdAndRevokedAtIsNullOrderByIdAsc(EVENT_ID)).thenReturn(List.of());
        when(confirmationRepository.findByEventId(EVENT_ID)).thenReturn(List.of());
    }

    private User user(long id) {
        User u = new User();
        u.setId(id);
        u.setNickname("u" + id);
        users.put(id, u);
        return u;
    }

    private TimeRoomBest best(long uid, String quest, int score, LocalDateTime at) {
        return new TimeRoomBest(EVENT_ID, user(uid), quest, score, at, 1);
    }

    private static LocalDateTime t(int minute) {
        return LocalDateTime.of(2026, 11, 29, 12, 0).plusMinutes(minute);
    }

    private void givenBests(String quest, TimeRoomBest... rows) {
        when(bestRepository.findQuestRanking(EVENT_ID, quest)).thenReturn(List.of(rows));
    }

    private void givenExclusions(TimeRoomExclusion... rows) {
        when(exclusionRepository.findByEventIdAndRevokedAtIsNullOrderByIdAsc(EVENT_ID)).thenReturn(List.of(rows));
    }

    private static TimeRoomExclusion attemptExclusion(long id, String quest, long uid, long attemptId) {
        TimeRoomExclusion e = new TimeRoomExclusion(EVENT_ID, quest, uid, attemptId, "test", 99L, LocalDateTime.now());
        e.setId(id);
        return e;
    }

    private static Event event(LocalDateTime endAt) {
        Event e = new Event();
        e.setId(EVENT_ID);
        e.setEndAt(endAt);
        return e;
    }

    @SuppressWarnings("unchecked")
    private void givenRemainingAttempts(long uid, String quest, Object[]... rows) {
        TypedQuery<Object[]> q = mock(TypedQuery.class);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getResultList()).thenReturn(List.of(rows));
        when(entityManager.createQuery(contains("TimeRoomAttempt"), eq(Object[].class))).thenReturn(q);
    }

    // ===== 회귀: 제외가 없으면 원본 순위와 동일 =====

    @Test
    void noExclusions_adjustedQuestRanking_equalsRepositoryRanking() {
        givenBests("MEMORY_CARDS", best(1, "MEMORY_CARDS", 900, t(1)), best(2, "MEMORY_CARDS", 800, t(2)),
                best(3, "MEMORY_CARDS", 800, t(3)));

        List<RankRow> adjusted = service.adjustedQuestRanking(EVENT_ID, "MEMORY_CARDS");

        assertEquals(List.of(1L, 2L, 3L), adjusted.stream().map(RankRow::userId).toList());
        assertEquals(List.of(900, 800, 800), adjusted.stream().map(RankRow::score).toList());
        assertEquals(List.of(t(1), t(2), t(3)), adjusted.stream().map(RankRow::achievedAt).toList());
    }

    @Test
    void noExclusions_adjustedOverall_equalsRepositoryOverall() {
        givenBests("MEMORY_CARDS", best(1, "MEMORY_CARDS", 500, t(5)), best(2, "MEMORY_CARDS", 400, t(1)));
        givenBests("STOP_WATCH", best(2, "STOP_WATCH", 700, t(9)));
        when(bestRepository.findOverallRankingUserIds(EVENT_ID)).thenReturn(List.of(2L, 1L));
        when(bestRepository.findAllByEventIdAndUserId(EVENT_ID, 2L))
                .thenReturn(List.of(best(2, "MEMORY_CARDS", 400, t(1)), best(2, "STOP_WATCH", 700, t(9))));
        when(bestRepository.findAllByEventIdAndUserId(EVENT_ID, 1L))
                .thenReturn(List.of(best(1, "MEMORY_CARDS", 500, t(5))));

        List<RankRow> overall = service.adjustedOverallRanking(EVENT_ID);

        assertEquals(List.of(2L, 1L), overall.stream().map(RankRow::userId).toList());
        assertEquals(List.of(1100, 500), overall.stream().map(RankRow::score).toList());
        assertEquals(List.of(t(9), t(5)), overall.stream().map(RankRow::achievedAt).toList());
    }

    // ===== 감사 2등 후보: 사용자 단위 제외자만 빠진다 =====

    @Test
    void goodWordsAwardRanking_dropsUserLevelExcludedOnly() {
        givenBests("GOOD_WORDS", best(1, "GOOD_WORDS", 889, t(1)), best(2, "GOOD_WORDS", 873, t(2)),
                best(3, "GOOD_WORDS", 869, t(3)));
        TimeRoomExclusion territoryUser = new TimeRoomExclusion(EVENT_ID, "TERRITORY", 1L, null, "bot", 99L, LocalDateTime.now());
        territoryUser.setId(1L);
        givenExclusions(territoryUser, attemptExclusion(2L, "MEMORY_CARDS", 2L, 500L));

        List<RankRow> rows = service.goodWordsAwardRanking(EVENT_ID);

        // 1번은 사용자 단위(점령전) 제외라 빠지고, 2번은 시도 하나만 제외됐으므로 남는다
        assertEquals(List.of(2L, 3L), rows.stream().map(RankRow::userId).toList());
    }

    // ===== 시도 제외 =====

    @Test
    void attemptExclusion_recomputesOnlyThatUser() {
        givenBests("MEMORY_CARDS", best(1, "MEMORY_CARDS", 900, t(1)), best(2, "MEMORY_CARDS", 800, t(3)));
        givenExclusions(attemptExclusion(1L, "MEMORY_CARDS", 1L, 10L));
        givenRemainingAttempts(1L, "MEMORY_CARDS",
                new Object[]{10L, 900, t(1)},
                new Object[]{11L, 700, t(2)});

        List<RankRow> adjusted = service.adjustedQuestRanking(EVENT_ID, "MEMORY_CARDS");

        assertEquals(List.of(2L, 1L), adjusted.stream().map(RankRow::userId).toList());
        assertEquals(List.of(800, 700), adjusted.stream().map(RankRow::score).toList());
        assertEquals(t(2), adjusted.get(1).achievedAt());
    }

    @Test
    void attemptExclusion_allAttemptsExcluded_userDropped() {
        givenBests("STOP_WATCH", best(1, "STOP_WATCH", 900, t(1)), best(2, "STOP_WATCH", 800, t(3)));
        givenExclusions(attemptExclusion(1L, "STOP_WATCH", 1L, 10L));
        givenRemainingAttempts(1L, "STOP_WATCH", new Object[]{10L, 900, t(1)});

        List<RankRow> adjusted = service.adjustedQuestRanking(EVENT_ID, "STOP_WATCH");

        assertEquals(List.of(2L), adjusted.stream().map(RankRow::userId).toList());
    }

    @Test
    void attemptExclusion_sameScoreTie_usesLatestRemainingSubmission() {
        givenBests("NUMBER_GRID", best(1, "NUMBER_GRID", 900, t(1)));
        givenExclusions(attemptExclusion(1L, "NUMBER_GRID", 1L, 10L));
        givenRemainingAttempts(1L, "NUMBER_GRID",
                new Object[]{10L, 900, t(1)},
                new Object[]{11L, 900, t(7)},
                new Object[]{12L, 900, t(4)});

        RankRow row = service.adjustedQuestRanking(EVENT_ID, "NUMBER_GRID").get(0);

        assertEquals(900, row.score());
        assertEquals(t(7), row.achievedAt());
    }

    @Test
    void attemptExclusion_tieBetweenUsers_latestAchieverRanksHigher() {
        // 1: 900 @t1 (제외 후에도 900 @t1), 2: 900 @t5 -> 동점이면 더 최근(2)이 위
        givenBests("STOP_WATCH", best(2, "STOP_WATCH", 900, t(5)), best(1, "STOP_WATCH", 950, t(1)));
        givenExclusions(attemptExclusion(1L, "STOP_WATCH", 1L, 10L));
        givenRemainingAttempts(1L, "STOP_WATCH",
                new Object[]{10L, 950, t(1)},
                new Object[]{11L, 900, t(2)});

        List<RankRow> adjusted = service.adjustedQuestRanking(EVENT_ID, "STOP_WATCH");

        assertEquals(List.of(2L, 1L), adjusted.stream().map(RankRow::userId).toList());
        assertEquals(List.of(900, 900), adjusted.stream().map(RankRow::score).toList());
    }

    // ===== 동점: 원기록으로 승자 결정 =====

    /** 숫자판 시도. 오답 없이 완주, 서버가 elapsedMs 걸렸다고 기록한 제출. */
    private static TimeRoomAttempt gridAttempt(long id, User u, int score, long elapsedMs, LocalDateTime submittedAt) {
        List<Integer> taps = new ArrayList<>();
        for (int i = 1; i <= 25; i++) taps.add(i);
        TimeRoomAttempt a = new TimeRoomAttempt();
        a.setId(id);
        a.setUser(u);
        a.setEventId(EVENT_ID);
        a.setQuestKey("NUMBER_GRID");
        a.setScore(score);
        a.setSubmittedAt(submittedAt);
        a.setStartPayload("{\"_begun\":false,\"_audit\":{\"submission\":{\"taps\":" + taps
                + "},\"serverElapsedMs\":" + elapsedMs + "}}");
        return a;
    }

    @SuppressWarnings("unchecked")
    private void givenAttempts(TimeRoomAttempt... rows) {
        TypedQuery<TimeRoomAttempt> q = mock(TypedQuery.class);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getResultList()).thenReturn(List.of(rows));
        when(entityManager.createQuery(anyString(), eq(TimeRoomAttempt.class))).thenReturn(q);
    }

    @Test
    void tie_sameTopScore_fasterRecordWins() {
        when(registry.get("NUMBER_GRID")).thenReturn(new com.vgc.service.timeroom.quest.NumberGridQuestHandler());
        // 셋 다 1000점. 기존 규칙(더 최근이 위)이면 3 → 2 → 1. 원기록: 1=12.0초, 2=9.5초, 3=11.0초
        givenBests("NUMBER_GRID", best(3, "NUMBER_GRID", 1000, t(9)), best(2, "NUMBER_GRID", 1000, t(5)),
                best(1, "NUMBER_GRID", 1000, t(1)), best(4, "NUMBER_GRID", 990, t(2)));
        givenAttempts(
                gridAttempt(10, users.get(1L), 1000, 12000, t(1)),
                gridAttempt(11, users.get(2L), 1000, 9500, t(5)),
                gridAttempt(12, users.get(2L), 1000, 12500, t(4)),   // 같은 1000점 중 더 좋은 기록(9.5초)을 쓴다
                gridAttempt(13, users.get(3L), 1000, 11000, t(9)),
                gridAttempt(14, users.get(3L), 980, 8000, t(8)));    // 점수가 다른 시도는 보지 않는다

        List<RankRow> adjusted = service.adjustedQuestRanking(EVENT_ID, "NUMBER_GRID");

        assertEquals(List.of(2L, 3L, 1L, 4L), adjusted.stream().map(RankRow::userId).toList());
        assertEquals(2L, service.adjustedFirst(EVENT_ID, "NUMBER_GRID").userId());
        assertEquals(List.of(2L, 3L, 1L, 4L),
                service.publicRanking(EVENT_ID, "NUMBER_GRID").stream().map(RankRow::userId).toList());
    }

    @Test
    void tie_noRecordedAudit_fallsBackToLatestAchiever() {
        when(registry.get("NUMBER_GRID")).thenReturn(new com.vgc.service.timeroom.quest.NumberGridQuestHandler());
        givenBests("NUMBER_GRID", best(2, "NUMBER_GRID", 1000, t(5)), best(1, "NUMBER_GRID", 1000, t(1)));
        TimeRoomAttempt old = gridAttempt(10, users.get(1L), 1000, 9000, t(1));
        old.setStartPayload("{}"); // 감사 기록 없음 → 비교 불가 → 뒤로
        givenAttempts(old, gridAttempt(11, users.get(2L), 1000, 12000, t(5)));

        List<RankRow> adjusted = service.adjustedQuestRanking(EVENT_ID, "NUMBER_GRID");

        assertEquals(List.of(2L, 1L), adjusted.stream().map(RankRow::userId).toList());
    }

    // ===== 점령전 사용자 제외 =====

    @Test
    void territoryExclusion_rescoresWithoutExcludedUser() {
        givenBests("TERRITORY", best(1, "TERRITORY", 1000, t(1)), best(2, "TERRITORY", 600, t(2)));
        givenExclusions(new TimeRoomExclusion(EVENT_ID, "TERRITORY", 1L, null, "test", 99L, LocalDateTime.now()));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1))));
        when(holdRepository.sumMillisByUser(eq(EVENT_ID), any())).thenReturn(List.of(
                new Object[]{1L, 1000L}, new Object[]{2L, 500L}));

        List<RankRow> adjusted = service.adjustedQuestRanking(EVENT_ID, "TERRITORY");

        assertEquals(1, adjusted.size());
        assertEquals(2L, adjusted.get(0).userId());
        assertEquals(1000, adjusted.get(0).score()); // 제외 후 유일한 점령자 = 1위(확정 1000점)
        assertEquals(t(2), adjusted.get(0).achievedAt()); // achievedAt 은 bests 행 유지
    }

    // ===== 확정 검증 =====

    @Test
    void requireReadyForAwards_missingConfirmation_409() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.requireReadyForAwards(EVENT_ID));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals("모든 퀘스트 1위를 먼저 확정해 주세요.", e.getReason());
    }

    @Test
    void requireReadyForAwards_firstChangedAfterConfirm_409() {
        for (String k : List.of("MEMORY_CARDS", "STOP_WATCH", "NUMBER_GRID", "TERRITORY")) {
            when(confirmationRepository.findByEventIdAndQuestKey(EVENT_ID, k))
                    .thenReturn(Optional.of(new TimeRoomQuestConfirmation(EVENT_ID, k, 1L, 900, 99L, t(0))));
        }
        when(confirmationRepository.findByEventId(EVENT_ID)).thenReturn(List.of(
                new TimeRoomQuestConfirmation(EVENT_ID, "MEMORY_CARDS", 1L, 900, 99L, t(0)),
                new TimeRoomQuestConfirmation(EVENT_ID, "STOP_WATCH", 1L, 900, 99L, t(0)),
                new TimeRoomQuestConfirmation(EVENT_ID, "NUMBER_GRID", 1L, 900, 99L, t(0)),
                new TimeRoomQuestConfirmation(EVENT_ID, "TERRITORY", 1L, 900, 99L, t(0))));
        // 현재 1위가 2번으로 바뀜
        givenBests("MEMORY_CARDS", best(2, "MEMORY_CARDS", 950, t(1)), best(1, "MEMORY_CARDS", 900, t(0)));
        givenBests("STOP_WATCH", best(1, "STOP_WATCH", 900, t(0)));
        givenBests("NUMBER_GRID", best(1, "NUMBER_GRID", 900, t(0)));
        givenBests("TERRITORY", best(1, "TERRITORY", 900, t(0)));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.requireReadyForAwards(EVENT_ID));
        assertEquals("확정 이후 순위가 바뀐 퀘스트가 있어요. 다시 확정해 주세요.", e.getReason());
    }

    // ===== 입력 검증 =====

    @Test
    void addExclusion_goodWords_400() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.addExclusion(EVENT_ID, 99L, new ExclusionRequest("GOOD_WORDS", 1L, 5L, "x")));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void addExclusion_blankReason_400() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.addExclusion(EVENT_ID, 99L, new ExclusionRequest("STOP_WATCH", 1L, 5L, "   ")));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void addExclusion_territoryWithAttempt_400() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.addExclusion(EVENT_ID, 99L, new ExclusionRequest("TERRITORY", 1L, 5L, "x")));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void addExclusion_onlyParticipantAwards_allowed() {
        when(entityManager.find(eq(Event.class), eq(EVENT_ID), any(jakarta.persistence.LockModeType.class)))
                .thenReturn(event(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1)));
        when(awardRepository.countByEventId(EVENT_ID)).thenReturn(30L); // 3등(참여)만 있음
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(0L);
        when(userRepository.findById(1L)).thenReturn(java.util.Optional.of(user(1)));
        when(exclusionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var view = service.addExclusion(EVENT_ID, 99L, new ExclusionRequest("TERRITORY", 1L, null, "bot"));

        assertEquals(1L, view.userId());
    }

    @Test
    void addExclusion_rankedAwardsFinalized_409() {
        when(entityManager.find(eq(Event.class), eq(EVENT_ID), any(jakarta.persistence.LockModeType.class)))
                .thenReturn(event(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1)));
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(1L);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.addExclusion(EVENT_ID, 99L, new ExclusionRequest("TERRITORY", 1L, null, "bot")));
        assertEquals("시상이 이미 확정됐어요.", e.getReason());
    }

    @Test
    void confirm_beforeEventEnd_409() {
        when(entityManager.find(eq(Event.class), eq(EVENT_ID), any(jakarta.persistence.LockModeType.class))).thenReturn(event(LocalDateTime.now(java.time.ZoneOffset.UTC).plusDays(1)));
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.confirm(EVENT_ID, 99L, "STOP_WATCH"));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals("이벤트 종료 후에 확정할 수 있어요.", e.getReason());
    }
}
