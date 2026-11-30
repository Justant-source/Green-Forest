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

    @BeforeEach
    void setUp() {
        eventRepository = mock(EventRepository.class);
        awardRepository = mock(TimeRoomAwardRepository.class);
        territoryService = mock(TimeRoomTerritoryService.class);
        entityManager = mock(EntityManager.class);
        reviewService = mock(TimeRoomReviewService.class);
        service = new TimeRoomAwardService(
                eventRepository,
                mock(TimeRoomEntryRepository.class),
                mock(TimeRoomBestRepository.class),
                awardRepository,
                mock(TimeRoomQuestRegistry.class),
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
        givenEventEndingAt(LocalDateTime.now(KST).plusDays(1));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, false));
        assertConflict(e, "이벤트 종료 후에 확정할 수 있어요.");
        verifyNoInteractions(territoryService, awardRepository);
    }

    @Test
    void finalize_forceBeforeEventEnd_alsoRejected() {
        givenEventEndingAt(LocalDateTime.now(KST).plusHours(2));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, true));
        assertConflict(e, "이벤트 종료 후에 확정할 수 있어요.");
        verify(awardRepository, never()).deleteAll(any());
    }

    @Test
    void force_withDeliveredAward_rejectedAndNothingDeleted() {
        givenEventEndingAt(LocalDateTime.now(KST).minusHours(1));
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(2L);
        when(awardRepository.findByEventId(EVENT_ID))
                .thenReturn(List.of(award(false), award(true)));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.finalize(EVENT_ID, true));
        assertConflict(e, "이미 지급 처리된 상이 있어 재계산할 수 없어요.");
        verify(awardRepository, never()).deleteAll(any());
        verify(awardRepository, never()).flush();
    }

    @Test
    void nonForce_afterEnd_returnsExistingWithoutRecalc() {
        givenEventEndingAt(LocalDateTime.now(KST).minusHours(1));
        when(awardRepository.countByEventIdAndTierIn(eq(EVENT_ID), any())).thenReturn(3L);
        List<TimeRoomAward> existing = List.of(award(true));
        when(awardRepository.findByEventIdWithUser(EVENT_ID)).thenReturn(existing);

        assertSame(existing, service.finalize(EVENT_ID, false));
        verify(awardRepository, never()).deleteAll(any());
    }

    @Test
    void finalize_notAllQuestsConfirmed_rejectedWith409AndNothingDeleted() {
        givenEventEndingAt(LocalDateTime.now(KST).minusHours(1));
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
        givenEventEndingAt(LocalDateTime.now(KST).minusHours(1));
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
        givenEventEndingAt(LocalDateTime.now(KST).minusHours(1));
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
