package com.vgc.service.timeroom;

import com.vgc.entity.event.Event;
import com.vgc.entity.timeroom.TimeRoomAward;
import com.vgc.entity.timeroom.TimeRoomAwardTier;
import com.vgc.entity.User;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomAttemptRepository;
import com.vgc.repository.timeroom.TimeRoomAwardRepository;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.service.timeroom.TimeRoomReviewService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TimeRoomAwardFinalizeGuardTest {

    private static final long EVENT_ID = 7L;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private EventRepository eventRepository;
    private TimeRoomAwardRepository awardRepository;
    private TimeRoomTerritoryService territoryService;
    private EntityManager entityManager;
    private TimeRoomAwardService service;
    private TimeRoomReviewService reviewService;
    private TimeRoomQuestRegistry questRegistry;

    @BeforeEach
    void setUp() {
        eventRepository = mock(EventRepository.class);
        awardRepository = mock(TimeRoomAwardRepository.class);
        territoryService = mock(TimeRoomTerritoryService.class);
        entityManager = mock(EntityManager.class);
        reviewService = mock(TimeRoomReviewService.class);
        questRegistry = mock(TimeRoomQuestRegistry.class);
        service = new TimeRoomAwardService(
                eventRepository,
                mock(TimeRoomEntryRepository.class),
                mock(TimeRoomBestRepository.class),
                awardRepository,
                questRegistry,
                entityManager,
                territoryService,
                mock(TimeRoomAttemptRepository.class),
                reviewService);
    }

    private void givenEventEndingAt(LocalDateTime endAt) {
        Event event = new Event();
        event.setId(EVENT_ID);
        event.setEndAt(endAt);
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
    }

    private static TimeRoomAward award(boolean delivered) {
        return award(TimeRoomAwardTier.SECOND, delivered, 1L);
    }

    private static TimeRoomAward award(TimeRoomAwardTier tier, boolean delivered, Long userId) {
        User user = new User();
        user.setId(userId);
        TimeRoomAward a = new TimeRoomAward(EVENT_ID, user, tier, null);
        a.setDelivered(delivered);
        return a;
    }

    private static void assertConflict(ResponseStatusException e, String reason) {
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals(reason, e.getReason());
    }

    @Test
    void finalize_beforeEventEnd_rejectedWith409() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusDays(1));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, false));
        assertConflict(e, "이벤트 종료 후에 확정할 수 있어요.");
        verifyNoInteractions(territoryService, awardRepository);
    }

    @Test
    void finalize_forceBeforeEventEnd_alsoRejected() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(2));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, true));
        assertConflict(e, "이벤트 종료 후에 확정할 수 있어요.");
        verify(awardRepository, never()).deleteAll(any());
    }

    @Test
    void force_withDeliveredAward_rejectedAndNothingDeleted() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(2L);
        when(awardRepository.findByEventId(EVENT_ID))
                .thenReturn(List.of(award(false), award(true)));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, true));
        assertConflict(e, "이미 지급 처리된 상이 있어 재계산할 수 없어요.");
        verify(awardRepository, never()).deleteAll(any());
        verify(awardRepository, never()).flush();
    }

    /** 기대 시상: 종합 1위 user 10, MEMORY_CARDS 1위 user 11 (SECOND). 참여자 10, 11. */
    private TimeRoomQuestRegistry givenExpectedAwards() {
        LocalDateTime t = LocalDateTime.now(java.time.ZoneOffset.UTC);
        when(awardRepository.findParticipantUserIds(EVENT_ID)).thenReturn(List.of(10L, 11L));
        when(entityManager.getReference(eq(User.class), any())).thenAnswer(inv -> {
            User u = new User();
            u.setId(inv.getArgument(1));
            return u;
        });
        when(reviewService.adjustedOverallRanking(EVENT_ID))
                .thenReturn(List.of(new TimeRoomRankingService.RankRow(10L, 900, t)));
        TimeRoomQuestHandler handler = mock(TimeRoomQuestHandler.class);
        when(handler.key()).thenReturn("MEMORY_CARDS");
        when(questRegistry.all()).thenReturn(List.of(handler));
        when(reviewService.adjustedQuestRanking(EVENT_ID, "MEMORY_CARDS"))
                .thenReturn(List.of(new TimeRoomRankingService.RankRow(10L, 800, t), new TimeRoomRankingService.RankRow(11L, 700, t)));
        return questRegistry;
    }

    private static TimeRoomAward second(Long userId, String questKey) {
        User user = new User();
        user.setId(userId);
        return new TimeRoomAward(EVENT_ID, user, TimeRoomAwardTier.SECOND, questKey);
    }

    @Test
    void nonForce_afterEnd_complete_returnsExistingWithoutRecalc() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        givenExpectedAwards();
        List<TimeRoomAward> existing = List.of(award(TimeRoomAwardTier.FIRST, false, 10L), second(11L, "MEMORY_CARDS"));
        when(awardRepository.findByEventId(EVENT_ID)).thenReturn(existing);
        List<TimeRoomAward> withUser = List.of(award(true));
        when(awardRepository.findByEventIdWithUser(EVENT_ID)).thenReturn(withUser);

        assertSame(withUser, service.finalize(EVENT_ID, false));
        verify(awardRepository, never()).deleteAll(any());
        verify(awardRepository, never()).saveAll(argThat((List<TimeRoomAward> l) -> l.stream().anyMatch(a -> a.getTier() != TimeRoomAwardTier.PARTICIPANT)));
        verify(reviewService, never()).requireReadyForAwards(EVENT_ID); // 이미 확정된 결과를 돌려줄 뿐
    }

    @Test
    void nonForce_partialPreviousResult_insertsOnlyMissing() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        givenExpectedAwards();
        // 과거에 FIRST 만 저장되고 SECOND 가 빠진 상태
        when(awardRepository.findByEventId(EVENT_ID)).thenReturn(List.of(award(TimeRoomAwardTier.FIRST, false, 10L)));

        service.finalize(EVENT_ID, false);

        verify(reviewService).requireReadyForAwards(EVENT_ID);
        verify(awardRepository, never()).deleteAll(any());
        verify(awardRepository).saveAll(argThat((List<TimeRoomAward> l) ->
                l.size() == 1 && l.get(0).getTier() == TimeRoomAwardTier.SECOND
                        && l.get(0).getUser().getId() == 11L && "MEMORY_CARDS".equals(l.get(0).getQuestKey())));
    }

    @Test
    void nonForce_conflictingExisting_409WithoutChanges() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        givenExpectedAwards();
        // 기대(FIRST=10, SECOND MEMORY_CARDS=11)와 다른 사람이 FIRST 로 저장돼 있음
        when(awardRepository.findByEventId(EVENT_ID)).thenReturn(List.of(award(TimeRoomAwardTier.FIRST, false, 99L)));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, false));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(awardRepository, never()).deleteAll(any());
        verify(awardRepository, never()).saveAll(any());
    }

    @Test
    void finalize_notAllQuestsConfirmed_rejectedWith409AndNothingDeleted() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(0L);
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "모든 퀘스트 1위를 먼저 확정해 주세요."))
                .when(reviewService).requireReadyForAwards(EVENT_ID);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, false));
        assertConflict(e, "모든 퀘스트 1위를 먼저 확정해 주세요.");
        verify(awardRepository, never()).saveAll(any());
    }

    @Test
    void finalize_staleConfirmation_rejectedWith409() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(0L);
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "확정 이후 순위가 바뀐 퀘스트가 있어요. 다시 확정해 주세요."))
                .when(reviewService).requireReadyForAwards(EVENT_ID);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, false));
        assertConflict(e, "확정 이후 순위가 바뀐 퀘스트가 있어요. 다시 확정해 주세요.");
        verify(awardRepository, never()).saveAll(any());
    }

    @Test
    void force_deliveredParticipantOnly_recalculatesRankedAndKeepsParticipants() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(1L);
        TimeRoomAward oldSecond = award(TimeRoomAwardTier.SECOND, false, 1L);
        TimeRoomAward deliveredTree = award(TimeRoomAwardTier.PARTICIPANT, true, 2L);
        when(awardRepository.findByEventId(EVENT_ID)).thenReturn(List.of(oldSecond, deliveredTree));
        when(awardRepository.findParticipantUserIds(EVENT_ID)).thenReturn(List.of());

        service.finalize(EVENT_ID, true);

        verify(awardRepository).deleteAll(List.of(oldSecond)); // 3등(수령 완료)은 삭제 대상 아님
    }

    @Test
    void syncParticipantAwards_addsOnlyMissingParticipants() {
        when(awardRepository.findByEventIdAndTierWithUser(EVENT_ID, TimeRoomAwardTier.PARTICIPANT))
                .thenReturn(List.of(award(TimeRoomAwardTier.PARTICIPANT, false, 10L)));
        when(awardRepository.findParticipantUserIds(EVENT_ID)).thenReturn(List.of(10L, 11L));
        when(entityManager.getReference(User.class, 11L)).thenAnswer(inv -> { User u = new User(); u.setId(11L); return u; });

        service.syncParticipantAwards(EVENT_ID);

        verify(awardRepository).saveAll(argThat((List<TimeRoomAward> l) ->
                l.size() == 1 && l.get(0).getUser().getId() == 11L && l.get(0).getTier() == TimeRoomAwardTier.PARTICIPANT));
    }

    @Test
    void markDelivered_setsMemoAndIsOneWay() {
        TimeRoomAward a = award(TimeRoomAwardTier.PARTICIPANT, false, 5L);
        when(awardRepository.findById(99L)).thenReturn(Optional.of(a));
        when(awardRepository.save(a)).thenReturn(a);

        service.markDelivered(EVENT_ID, 99L, "  1층 로비 ");
        assertTrue(a.isDelivered());
        assertEquals("1층 로비", a.getDeliveryMemo());
        assertNotNull(a.getDeliveredAt());

        service.markDelivered(EVENT_ID, 99L, null); // 다시 눌러도 미수령으로 되돌아가지 않는다
        assertTrue(a.isDelivered());
        verify(awardRepository, times(1)).save(a);
    }
}
