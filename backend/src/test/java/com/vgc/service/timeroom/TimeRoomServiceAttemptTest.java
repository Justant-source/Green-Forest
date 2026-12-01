package com.vgc.service.timeroom;

import com.vgc.dto.timeroom.TimeRoomAttemptStartDto;
import com.vgc.dto.timeroom.TimeRoomAttemptSubmitDto;
import com.vgc.dto.timeroom.TimeRoomClientInfo;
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
        event.setEndAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusDays(1));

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
        TimeRoomAttempt a = attempt("{}", LocalDateTime.now(java.time.ZoneOffset.UTC), user);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));

        Map<String, Object> first = service.beginAttempt(EVENT_ID, user, ATTEMPT_ID);
        long begunAt = ((Number) first.get("begunAtMs")).longValue();
        long nowMs = System.currentTimeMillis();
        assertTrue(Math.abs(nowMs - begunAt) < 5_000, "begunAtMs 는 epoch ms 기준이어야 한다");
        assertTrue(a.getStartPayload().contains("\"_begunAtMs\""));

        // 두 번째 호출은 처음 값을 유지하고 저장하지 않는다
        TimeRoomAttempt again = attempt("{\"_begunAtMs\":12345}", LocalDateTime.now(java.time.ZoneOffset.UTC), user);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(again));
        clearInvocations(attemptRepository);
        Map<String, Object> second = service.beginAttempt(EVENT_ID, user, ATTEMPT_ID);
        assertEquals(12345L, ((Number) second.get("begunAtMs")).longValue());
        verify(attemptRepository, never()).save(any());
    }

    @Test
    void begin_otherUser_forbidden() {
        TimeRoomAttempt a = attempt("{}", LocalDateTime.now(java.time.ZoneOffset.UTC), otherUser());
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.beginAttempt(EVENT_ID, user, ATTEMPT_ID));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void begin_alreadySubmitted_conflict() {
        TimeRoomAttempt a = attempt("{}", LocalDateTime.now(java.time.ZoneOffset.UTC), user);
        a.setSubmittedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.beginAttempt(EVENT_ID, user, ATTEMPT_ID));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("이미 제출된 시도예요.", ex.getReason());
    }

    @Test
    void startAttempt_unbegunUnsubmitted_resetsForFree() {
        TimeRoomAttempt old = attempt("{\"seed\":1}", LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(60), user);
        when(attemptRepository.findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(
            EVENT_ID, UID, QUEST)).thenReturn(Optional.of(old));

        TimeRoomAttemptStartDto dto = service.startAttempt(EVENT_ID, user, QUEST, null);

        verify(dropService, never()).deductForTimeRoom(anyLong(), anyInt(), anyString());
        assertEquals(ATTEMPT_ID, dto.attemptId);
        assertEquals(1, dto.attemptNo);
        assertEquals(0, dto.cost, "재설정은 원래 비용(0)을 그대로 둔다");
        assertEquals(1, ((Number) dto.payload.get("seed")).intValue(), "기존 payload(배치)를 그대로 재사용 - 새 배치를 뽑지 않는다");
        verify(handler, never()).start(any(TimeRoomAttemptContext.class));
        assertTrue(old.getStartedAt().isAfter(LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(5)), "startedAt 이 now 로 갱신");
    }

    @Test
    void startAttempt_begunAbandoned_chargesRetry() {
        TimeRoomAttempt begun = attempt("{\"_begunAtMs\":1700000000000}", LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(60), user);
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
    void startAttempt_begunRecently_conflictNoNewAttempt() {
        long begunMs = LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(30).toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
        TimeRoomAttempt begun = attempt("{\"_begunAtMs\":" + begunMs + "}", LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(40), user);
        when(attemptRepository.findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(
            EVENT_ID, UID, QUEST)).thenReturn(Optional.of(begun));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.startAttempt(EVENT_ID, user, QUEST, null));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(dropService, never()).deductForTimeRoom(anyLong(), anyInt(), anyString());
        verify(attemptRepository, never()).save(any());
    }

    @Test
    void startAttempt_idempotencyKeyIsScopedByQuest() {
        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        when(attemptRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(handler.start(any(TimeRoomAttemptContext.class))).thenReturn(new HashMap<>());
        TimeRoomQuestHandler other = mock(TimeRoomQuestHandler.class);
        when(registry.get("NUMBER_GRID")).thenReturn(other);
        when(other.retryable()).thenReturn(true);
        when(other.start(any(TimeRoomAttemptContext.class))).thenReturn(new HashMap<>());

        service.startAttempt(EVENT_ID, user, QUEST, "same-key");
        service.startAttempt(EVENT_ID, user, "NUMBER_GRID", "same-key");

        verify(attemptRepository, times(2)).findByIdempotencyKey(keys.capture());
        assertNotEquals(keys.getAllValues().get(0), keys.getAllValues().get(1));
        assertTrue(keys.getAllValues().get(0).startsWith(UID + ":"));
        assertTrue(keys.getAllValues().get(0).length() <= 100);
    }

    @Test
    void startAttempt_savesClientInfoTruncated() {
        when(handler.start(any(TimeRoomAttemptContext.class))).thenReturn(new HashMap<>());
        String longUa = "u".repeat(500);

        service.startAttempt(EVENT_ID, user, QUEST, null, new TimeRoomClientInfo("1.2.3.4", longUa));

        ArgumentCaptor<TimeRoomAttempt> saved = ArgumentCaptor.forClass(TimeRoomAttempt.class);
        verify(attemptRepository).save(saved.capture());
        assertEquals("1.2.3.4", saved.getValue().getStartIp());
        assertEquals(300, saved.getValue().getStartUserAgent().length());
    }

    @Test
    void corruptPayload_isServerErrorNotFreeReset() {
        TimeRoomAttempt bad = attempt("{not json", LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(60), user);
        when(attemptRepository.findFirstByEventIdAndUserIdAndQuestKeyAndSubmittedAtIsNullOrderByAttemptNoDesc(
            EVENT_ID, UID, QUEST)).thenReturn(Optional.of(bad));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.startAttempt(EVENT_ID, user, QUEST, null));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, ex.getStatusCode());
    }

    @Test
    void flipCard_requiresBegun_ownership_andRecordsFlip() {
        String payload = "{\"_shuffledSymbols\":[0,0,1,1,2,2,3,3,4,4,5,5,6,6,7,7],\"_flips\":[]}";
        TimeRoomAttempt a = new TimeRoomAttempt(EVENT_ID, user, "MEMORY_CARDS", 1, 0, payload, LocalDateTime.now(java.time.ZoneOffset.UTC));
        a.setId(ATTEMPT_ID);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));

        // begin 전에는 409
        ResponseStatusException notBegun = assertThrows(ResponseStatusException.class,
            () -> service.flipCard(EVENT_ID, user, "MEMORY_CARDS", ATTEMPT_ID, 2, 0));
        assertEquals(HttpStatus.CONFLICT, notBegun.getStatusCode());

        service.beginAttempt(EVENT_ID, user, ATTEMPT_ID);
        Map<String, Object> res = service.flipCard(EVENT_ID, user, "MEMORY_CARDS", ATTEMPT_ID, 2, 0);
        assertEquals(1, res.get("symbol"));
        assertTrue(a.getStartPayload().contains("\"_flips\":[[2,"));

        // 다른 사용자는 403
        TimeRoomAttempt others = new TimeRoomAttempt(EVENT_ID, otherUser(), "MEMORY_CARDS", 1, 0, payload, LocalDateTime.now(java.time.ZoneOffset.UTC));
        others.setId(77L);
        when(attemptRepository.findById(77L)).thenReturn(Optional.of(others));
        ResponseStatusException forbidden = assertThrows(ResponseStatusException.class,
            () -> service.flipCard(EVENT_ID, user, "MEMORY_CARDS", 77L, 2, 0));
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());

        // 제출된 시도는 409
        a.setSubmittedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
        ResponseStatusException submitted = assertThrows(ResponseStatusException.class,
            () -> service.flipCard(EVENT_ID, user, "MEMORY_CARDS", ATTEMPT_ID, 3, 1));
        assertEquals(HttpStatus.CONFLICT, submitted.getStatusCode());
    }

    @Test
    void submit_begunAttempt_scoresFromBegunAt_andWritesAudit() throws Exception {
        long begunMs = LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(10).toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
        TimeRoomAttempt a = attempt("{\"_begunAtMs\":" + begunMs + "}", LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(60), user);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(a));
        when(handler.score(any(TimeRoomAttemptContext.class), any())).thenReturn(500);

        Map<String, Object> submission = new HashMap<>();
        submission.put("clientElapsedMs", 9_800);
        TimeRoomAttemptSubmitDto dto = service.submitAttempt(EVENT_ID, user, ATTEMPT_ID, submission);
        assertEquals(500, dto.score);

        ArgumentCaptor<TimeRoomAttemptContext> ctx = ArgumentCaptor.forClass(TimeRoomAttemptContext.class);
        verify(handler).score(ctx.capture(), any());
        LocalDateTime expectedStart = LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(10);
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
        LocalDateTime started = LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(30);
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
