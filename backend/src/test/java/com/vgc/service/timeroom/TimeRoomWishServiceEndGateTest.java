package com.vgc.service.timeroom;

import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.entity.event.EventType;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** sendWish 는 이벤트 상태(ACTIVE)뿐 아니라 endAt/startAt 시각도 KST 기준으로 검사한다. */
class TimeRoomWishServiceEndGateTest {

    private static final Long EVENT_ID = 3L;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final UserRepository userRepository = mock(UserRepository.class);
    private final EventRepository eventRepository = mock(EventRepository.class);
    private final TimeRoomWishRepository wishRepository = mock(TimeRoomWishRepository.class);
    private TimeRoomWishService service;

    @BeforeEach
    void setUp() {
        service = new TimeRoomWishService(wishRepository, mock(TimeRoomEntryRepository.class), eventRepository,
                userRepository, mock(TimeRoomScoreService.class), mock(ApplicationEventPublisher.class));
        when(userRepository.lockRowById(anyLong())).thenAnswer(inv -> Optional.of(inv.getArgument(0)));
    }

    private void givenEvent(LocalDateTime startAt, LocalDateTime endAt, EventStatus status) {
        Event event = new Event();
        event.setId(EVENT_ID);
        event.setType(EventType.TIME_ROOM);
        event.setStatus(status);
        event.setStartAt(startAt);
        event.setEndAt(endAt);
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
    }

    @Test
    void sendWish_afterEndAt_rejectedEvenIfStatusStillActive() {
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        givenEvent(now.minusHours(8), now.minusSeconds(3), EventStatus.ACTIVE);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.sendWish(EVENT_ID, 1L, 2L, "고마워요"));
        assertEquals("Event has ended", e.getMessage());
        verify(wishRepository, never()).save(any());
        verify(userRepository, never()).findById(anyLong()); // 이후 단계로 진행하지 않는다
    }

    @Test
    void sendWish_beforeStartAt_rejected() {
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        givenEvent(now.plusMinutes(5), now.plusHours(8), EventStatus.ACTIVE);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.sendWish(EVENT_ID, 1L, 2L, "고마워요"));
        assertEquals("Event has not started", e.getMessage());
    }

    @Test
    void sendWish_statusNotActive_rejectedAsBefore() {
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        givenEvent(now.minusHours(8), now.plusHours(1), EventStatus.ENDED);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.sendWish(EVENT_ID, 1L, 2L, "고마워요"));
        assertEquals("Event is not ACTIVE", e.getMessage());
    }
}
