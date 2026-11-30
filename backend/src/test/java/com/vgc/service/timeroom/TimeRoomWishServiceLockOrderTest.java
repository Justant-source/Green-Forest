package com.vgc.service.timeroom;

import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 덕담 전송 데드락 방지: 보내는 사람/받는 사람 users 행을 id 오름차순으로 잠근다.
 * (A→B, B→A 동시 전송 시 INSERT FK 검사의 S 락과 서로의 X 락이 엇갈려 데드락이 나던 문제)
 */
class TimeRoomWishServiceLockOrderTest {

    private static final Long EVENT_ID = 3L;

    private final UserRepository userRepository = mock(UserRepository.class);
    private final EventRepository eventRepository = mock(EventRepository.class);

    private final TimeRoomWishService service = new TimeRoomWishService(
            mock(TimeRoomWishRepository.class), mock(TimeRoomEntryRepository.class), eventRepository,
            userRepository, mock(TimeRoomScoreService.class), mock(ApplicationEventPublisher.class));

    private void sendAndStopAfterLocks(Long from, Long to) {
        when(userRepository.lockRowById(anyLong())).thenAnswer(inv -> Optional.of(inv.getArgument(0)));
        // 락 다음 단계(이벤트 조회)에서 멈추게 한다.
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> service.sendWish(EVENT_ID, from, to, "덕담"));
    }

    @Test
    void locksLowerIdFirst_whenSenderHasHigherId() {
        sendAndStopAfterLocks(9L, 3L);

        InOrder order = inOrder(userRepository);
        order.verify(userRepository).lockRowById(3L);
        order.verify(userRepository).lockRowById(9L);
    }

    @Test
    void locksLowerIdFirst_whenSenderHasLowerId() {
        sendAndStopAfterLocks(3L, 9L);

        InOrder order = inOrder(userRepository);
        order.verify(userRepository).lockRowById(3L);
        order.verify(userRepository).lockRowById(9L);
    }

    @Test
    void selfSend_locksOnce() {
        sendAndStopAfterLocks(5L, 5L);

        verify(userRepository, times(1)).lockRowById(5L);
    }

    @Test
    void missingSender_failsBeforeEventLookup() {
        when(userRepository.lockRowById(3L)).thenReturn(Optional.of(3L));
        when(userRepository.lockRowById(9L)).thenReturn(Optional.empty());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.sendWish(EVENT_ID, 9L, 3L, "덕담"));
        assertEquals("From user not found", e.getMessage());
        verifyNoInteractions(eventRepository);
    }
}
