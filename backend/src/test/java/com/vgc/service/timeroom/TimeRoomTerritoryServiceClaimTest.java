package com.vgc.service.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.entity.event.EventType;
import com.vgc.entity.timeroom.TimeRoomCell;
import com.vgc.entity.timeroom.TimeRoomCellHold;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomCellHoldRepository;
import com.vgc.repository.timeroom.TimeRoomCellRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 점령전 claimCell: 정상 점령, 쿨다운, 종료 후 거절, 내 칸 재점령. 리포지토리는 목 (단위 테스트, DB 없음). */
class TimeRoomTerritoryServiceClaimTest {

    private static final long EVENT_ID = 5L;
    private static final long UID = 21L;
    private static final int CELL = 3;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private EventRepository eventRepository;
    private TimeRoomEntryRepository entryRepository;
    private TimeRoomCellRepository cellRepository;
    private TimeRoomCellHoldRepository holdRepository;
    private UserRepository userRepository;
    private TimeRoomTerritoryBroadcaster broadcaster;
    private TimeRoomTerritoryService service;
    private User user;
    private TimeRoomCell cell;

    @BeforeEach
    void setUp() {
        eventRepository = mock(EventRepository.class);
        entryRepository = mock(TimeRoomEntryRepository.class);
        cellRepository = mock(TimeRoomCellRepository.class);
        holdRepository = mock(TimeRoomCellHoldRepository.class);
        userRepository = mock(UserRepository.class);
        broadcaster = mock(TimeRoomTerritoryBroadcaster.class);
        service = new TimeRoomTerritoryService(eventRepository, entryRepository, cellRepository, holdRepository,
                userRepository, mock(TimeRoomScoreService.class), broadcaster);

        user = new User();
        user.setId(UID);
        user.setRole("ADMIN"); // 퀘스트 오픈 시각 검사 우회(이 테스트의 관심사 아님)

        when(userRepository.lockRowById(UID)).thenReturn(Optional.of(UID));
        when(entryRepository.findByEventIdAndUserId(EVENT_ID, UID)).thenReturn(Optional.of(mock(TimeRoomEntry.class)));
        when(cellRepository.countByEventId(EVENT_ID)).thenReturn((long) TimeRoomTerritoryService.BOARD_SIZE);
        cell = new TimeRoomCell(EVENT_ID, CELL);
        when(cellRepository.findForUpdateByEventIdAndCellIndex(EVENT_ID, CELL)).thenReturn(Optional.of(cell));
        when(cellRepository.findByEventId(EVENT_ID)).thenReturn(List.of(cell));
        when(holdRepository.findMostRecentHeldFrom(EVENT_ID, UID)).thenReturn(null);
        when(holdRepository.countOpenHolds(EVENT_ID, UID)).thenReturn(0);
        when(holdRepository.sumMillisForUser(eq(EVENT_ID), eq(UID), any())).thenReturn(0L);
    }

    private void givenEventEndingAt(LocalDateTime endAt, EventStatus status) {
        Event event = new Event();
        event.setId(EVENT_ID);
        event.setType(EventType.TIME_ROOM);
        event.setStatus(status);
        event.setStartAt(endAt.minusHours(8));
        event.setEndAt(endAt);
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
    }

    private static void assertStatus(HttpStatus expected, ResponseStatusException e) {
        assertEquals(expected, e.getStatusCode());
    }

    @Test
    void claim_emptyCell_opensHoldAndLocksCell() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ACTIVE);

        TimeRoomTerritoryService.TimeRoomTerritoryBoardDto board = service.claimCell(EVENT_ID, user, CELL);

        assertNotNull(board);
        assertEquals(UID, cell.getOwnerUserId());
        assertNotNull(cell.getOwnedSince());
        assertTrue(cell.getLockedUntil().isAfter(cell.getOwnedSince()));
        verify(holdRepository).save(argThat((TimeRoomCellHold h) ->
                h.getUserId() == UID && h.getCellIndex() == CELL && h.getHeldTo() == null));
        verify(cellRepository).save(cell);
        verify(broadcaster).requestPublish(EVENT_ID); // 트랜잭션 동기화가 없으면 즉시 실행
    }

    @Test
    void claim_takesCellFromOtherOwner_closesPreviousHold() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ACTIVE);
        cell.setOwnerUserId(99L);
        cell.setOwnedSince(LocalDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(5));
        cell.setLockedUntil(LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(30)); // 잠금 끝남
        TimeRoomCellHold prev = new TimeRoomCellHold(EVENT_ID, CELL, 99L, LocalDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(5));
        when(holdRepository.findOpenHoldByEventIdAndCellIndex(EVENT_ID, CELL)).thenReturn(Optional.of(prev));

        service.claimCell(EVENT_ID, user, CELL);

        assertNotNull(prev.getHeldTo(), "이전 소유자의 열린 hold 가 닫혀야 한다");
        assertEquals(UID, cell.getOwnerUserId());
    }

    @Test
    void claim_cooldown_409AndNothingWritten() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ACTIVE);
        // 방금(1초 전) 점령 → 쿨다운 3초 중
        when(holdRepository.findMostRecentHeldFrom(EVENT_ID, UID)).thenReturn(LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(1));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.claimCell(EVENT_ID, user, CELL));
        assertStatus(HttpStatus.CONFLICT, e);
        verify(holdRepository, never()).save(any());
        verify(cellRepository, never()).save(any());
        assertNull(cell.getOwnerUserId());
    }

    @Test
    void claim_afterEndAt_400BeforeAnyWrite_evenIfStatusStillActive() {
        // 스케줄러가 아직 ENDED 로 바꾸기 전: 상태는 ACTIVE 지만 endAt 이 지났다
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(5), EventStatus.ACTIVE);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.claimCell(EVENT_ID, user, CELL));
        assertStatus(HttpStatus.BAD_REQUEST, e);
        verify(holdRepository, never()).save(any());
        verify(cellRepository, never()).save(any());
        verify(broadcaster, never()).requestPublish(anyLong());
    }

    @Test
    void claim_eventNotActive_400() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ENDED);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.claimCell(EVENT_ID, user, CELL));
        assertStatus(HttpStatus.BAD_REQUEST, e);
        verify(holdRepository, never()).save(any());
    }

    @Test
    void claim_ownCell_400() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ACTIVE);
        cell.setOwnerUserId(UID);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.claimCell(EVENT_ID, user, CELL));
        assertStatus(HttpStatus.BAD_REQUEST, e);
        verify(holdRepository, never()).save(any());
    }

    @Test
    void claim_lockedCell_409() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ACTIVE);
        cell.setOwnerUserId(99L);
        cell.setLockedUntil(LocalDateTime.now(java.time.ZoneOffset.UTC).plusSeconds(8));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.claimCell(EVENT_ID, user, CELL));
        assertStatus(HttpStatus.CONFLICT, e);
        verify(holdRepository, never()).save(any());
    }

    @Test
    void claim_invalidCellIndex_400() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ACTIVE);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.claimCell(EVENT_ID, user, TimeRoomTerritoryService.BOARD_SIZE));
        assertStatus(HttpStatus.BAD_REQUEST, e);
        verify(cellRepository, never()).findForUpdateByEventIdAndCellIndex(anyLong(), anyInt());
    }

    @Test
    void claim_maxHoldsReached_409() {
        givenEventEndingAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1), EventStatus.ACTIVE);
        when(holdRepository.countOpenHolds(EVENT_ID, UID)).thenReturn(TimeRoomTerritoryService.MAX_CELLS_PER_USER);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.claimCell(EVENT_ID, user, CELL));
        assertStatus(HttpStatus.CONFLICT, e);
    }
}
