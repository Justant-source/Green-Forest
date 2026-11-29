package com.vgc.service.timeroom;

import com.vgc.dto.timeroom.TimeRoomAttemptStartDto;
import com.vgc.dto.timeroom.TimeRoomAttemptSubmitDto;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.entity.event.EventType;
import com.vgc.entity.timeroom.TimeRoomAttempt;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomAttemptRepository;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.repository.timeroom.TimeRoomRankViewRepository;
import com.vgc.service.DropService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * TimeRoomService 시도 흐름 단위 테스트 (begin / 무료 재진입 / 채점 컨텍스트 / 감사 로그).
 * DB 없이 Mockito 로 저장소를 대체한다.
 */
class TimeRoomServiceAttemptTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final Long EVENT_ID = 10L;
    private static final Long UID = 1L;
    private static final Long ATTEMPT_ID = 5L;
    private static final String QUEST = "STOP_WATCH";

    private EventRepository eventRepository;
    private TimeRoomAttemptRepository attemptRepository;
    private TimeRoomBestRepository bestRepository;
    private UserRepository userRepository;
    private DropService dropService;
    private TimeRoomQuestRegistry registry;
    private TimeRoomScoreService scoreService;
    private TimeRoomQuestHandler handler;
    private TimeRoomService service;

    private User user;
    private Event event;

    @BeforeEach
    void setUp() {
        eventRepository = mock(EventRepository.class);
        TimeRoomEntryRepository entryRepository = mock(TimeRoomEntryRepository.class);
        attemptRepository = mock(TimeRoomAttemptRepository.class);
        bestRepository = mock(TimeRoomBestRepository.class);
        TimeRoomRankViewRepository rankViewRepository = mock(TimeRoomRankViewRepository.class);
        userRepository = mock(UserRepository.class);
        dropService = mock(DropService.class);
        registry = mock(TimeRoomQuestRegistry.class);
        scoreService = mock(TimeRoomScoreService.class);
        TimeRoomRankingService rankingService = mock(TimeRoomRankingService.class);
        TimeRoomTerritoryService territoryService = mock(TimeRoomTerritoryService.class);
        handler = mock(TimeRoomQuestHandler.class);

        service = new TimeRoomService(eventRepository, entryRepository, attemptRepository, bestRepository,
            rankViewRepository, userRepository, dropService, registry, scoreService, rankingService, territoryService);

        // ADMIN 은 퀘스트 오픈 시각 검사를 건너뛴다 (시간 의존 제거)
        user = new User();
        user.setId(UID);
        user.setRole("ADMIN");

        event = new Event();
        event.setId(EVENT_ID);
        event.setType(EventType.TIME_ROOM);
        event.setStatus(EventStatus.ACTIVE);
        event.setEndAt(LocalDateTime.now(KST).plusDays(1));

        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(userRepository.lockRowById(UID)).thenReturn(Optional.of(UID));
        when(userRepository.getReferenceById(UID)).thenReturn(user);
        when(userRepository.findTotalDrops(UID)).thenReturn(90);
        when(registry.get(QUEST)).thenReturn(handler);
        when(registry.all()).thenReturn(List.of(handler));
        when(handler.key()).thenReturn(QUEST);
        when(handler.retryable()).thenReturn(true);
        when(handler.type()).thenReturn("MINIGAME");
        when(attemptRepository.save(any(TimeRoomAttempt.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private TimeRoomAttempt attempt(String payloadJson, LocalDateTime startedAt, User owner) {
        TimeRoomAttempt a = new TimeRoomAttempt(EVENT_ID, owner, QUEST, 1, 0, payloadJson, startedAt);
        a.setId(ATTEMPT_ID);
        return a;
    }

    private static User otherUser() {
        User u = new User();
        u.setId(99L);
        u.setRole("USER");
        return u;
    }

    @Test
    void begin_setsBegunAtMsOnce_andKeepsFirstValue() {
        TimeRoomAttempt a = attempt("{}", LocalDateTime.now(KST), user);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));

        Map<String, Object> first = service.beginAttempt(EVENT_ID, user, ATTEMPT_ID);
        long begunAt = ((Number) first.get("begunAtMs")).longValue();
        long nowMs = LocalDateTime.now(KST).atZone(KST).toInstant().toEpochMilli();
        assertTrue(Math.abs(nowMs - begunAt) < 5_000, "begunAtMs 는 KST 현재 시각 기준이어야 한다");
        assertTrue(a.getStartPayload().contains("\"_begunAtMs\""));

        // 두 번째 호출은 처음 값을 유지하고 저장하지 않는다
        TimeRoomAttempt again = attempt("{\"_begunAtMs\":12345}", LocalDateTime.now(KST), user);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(again));
        clearInvocations(attemptRepository);
        Map<String, Object> second = service.beginAttempt(EVENT_ID, user, ATTEMPT_ID);
        assertEquals(12345L, ((Number) second.get("begunAtMs")).longValue());
        verify(attemptRepository, never()).save(any());
    }

    @Test
    void begin_otherUser_forbidden() {
        TimeRoomAttempt a = attempt("{}", LocalDateTime.now(KST), otherUser());
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.beginAttempt(EVENT_ID, user, ATTEMPT_ID));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void begin_alreadySubmitted_conflict() {
        TimeRoomAttempt a = attempt("{}", LocalDateTime.now(KST), user);
        a.setSubmittedAt(LocalDateTime.now(KST));
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.beginAttempt(EVENT_ID, user, ATTEMPT_ID));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("이미 제출된 시도예요.", ex.getReason());
    }

    @Test
    void startAttempt_unbegunUnsubmitted_resetsForFree() {
        TimeRoomAttempt old = attempt("{\"seed\":1}", LocalDateTime.now(KST).minusSeconds(60), user);
        when(attemptRepository.findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(
            EVENT_ID, UID, QUEST)).thenReturn(Optional.of(old));
        when(handler.start(any(TimeRoomAttemptContext.class))).thenReturn(Map.of("seed", 2));

        TimeRoomAttemptStartDto dto = service.startAttempt(EVENT_ID, user, QUEST, null);

        verify(dropService, never()).deductForTimeRoom(anyLong(), anyInt(), anyString());
        assertEquals(ATTEMPT_ID, dto.attemptId);
        assertEquals(1, dto.attemptNo);
        assertEquals(0, dto.cost, "재설정은 원래 비용(0)을 그대로 둔다");
        assertEquals(2, ((Number) dto.payload.get("seed")).intValue(), "새 payload 로 교체");
        assertTrue(old.getStartedAt().isAfter(LocalDateTime.now(KST).minusSeconds(5)), "startedAt 이 now 로 갱신");
    }

    @Test
    void startAttempt_begunAbandoned_chargesRetry() {
        TimeRoomAttempt begun = attempt("{\"_begunAtMs\":1700000000000}", LocalDateTime.now(KST).minusSeconds(60), user);
        when(attemptRepository.findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(
            EVENT_ID, UID, QUEST)).thenReturn(Optional.of(begun));
        when(attemptRepository.countByEventIdAndUserIdAndQuestKey(EVENT_ID, UID, QUEST)).thenReturn(1);
        when(dropService.deductForTimeRoom(eq(UID), eq(TimeRoomPolicy.RETRY_COST), anyString())).thenReturn(80);
        when(handler.start(any(TimeRoomAttemptContext.class))).thenReturn(new HashMap<>());

        TimeRoomAttemptStartDto dto = service.startAttempt(EVENT_ID, user, QUEST, null);

        verify(dropService).deductForTimeRoom(eq(UID), eq(TimeRoomPolicy.RETRY_COST), anyString());
        assertEquals(2, dto.attemptNo);
        assertEquals(TimeRoomPolicy.RETRY_COST, dto.cost);
    }

    @Test
    void submit_begunAttempt_scoresFromBegunAt_andWritesAudit() throws Exception {
        long begunMs = LocalDateTime.now(KST).minusSeconds(10).atZone(KST).toInstant().toEpochMilli();
        TimeRoomAttempt a = attempt("{\"_begunAtMs\":" + begunMs + "}", LocalDateTime.now(KST).minusSeconds(60), user);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));
        when(handler.score(any(TimeRoomAttemptContext.class), any())).thenReturn(500);

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 9_800);
        TimeRoomAttemptSubmitDto dto = service.submitAttempt(EVENT_ID, user, ATTEMPT_ID, submission);
        assertEquals(500, dto.score);

        ArgumentCaptor<TimeRoomAttemptContext> ctx = ArgumentCaptor.forClass(TimeRoomAttemptContext.class);
        verify(handler).score(ctx.capture(), any());
        LocalDateTime expectedStart = LocalDateTime.now(KST).minusSeconds(10);
        assertTrue(Math.abs(Duration.between(expectedStart, ctx.getValue().startedAt()).toMillis()) < 5_000);
        assertEquals(Boolean.TRUE, ctx.getValue().startPayload().get("_begun"));

        var audit = new ObjectMapper().readTree(a.getStartPayload()).get("_audit");
        assertTrue(audit.get("begun").asBoolean());
        assertEquals(500, audit.get("score").asInt());
        assertEquals(9_800, audit.get("clientElapsedMs").asInt());
        assertTrue(audit.has("serverElapsedMs"));
        assertTrue(audit.has("issuedToSubmitMs"));
    }

    @Test
    void submit_unbegunAttempt_scoresFromStartedAt() throws Exception {
        LocalDateTime started = LocalDateTime.now(KST).minusSeconds(30);
        TimeRoomAttempt a = attempt("{}", started, user);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));
        when(handler.score(any(TimeRoomAttemptContext.class), any())).thenReturn(120);

        service.submitAttempt(EVENT_ID, user, ATTEMPT_ID, null);

        ArgumentCaptor<TimeRoomAttemptContext> ctx = ArgumentCaptor.forClass(TimeRoomAttemptContext.class);
        verify(handler).score(ctx.capture(), any());
        assertEquals(started, ctx.getValue().startedAt());
        assertEquals(Boolean.FALSE, ctx.getValue().startPayload().get("_begun"));
        assertFalse(new ObjectMapper().readTree(a.getStartPayload()).get("_audit").get("begun").asBoolean());
    }
}
