package com.vgc.service.timeroom;

import com.vgc.repository.timeroom.TimeRoomCellRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** ensure: 최초 1회만 DB 확인/삽입, 이후는 락·쿼리 없는 빠른 경로. */
class TimeRoomBoardInitializerTest {

    @Test
    void ensure_firstCallInitialises_laterCallsSkipDb() {
        TimeRoomCellRepository cells = mock(TimeRoomCellRepository.class);
        when(cells.countByEventId(5L)).thenReturn(0L);
        TimeRoomBoardInitializer init = new TimeRoomBoardInitializer(cells, mock(PlatformTransactionManager.class));

        assertFalse(init.isReady(5L));
        init.ensure(5L);
        init.ensure(5L);
        init.ensure(5L);

        assertTrue(init.isReady(5L));
        verify(cells, times(1)).countByEventId(5L);
        verify(cells, times(TimeRoomTerritoryService.BOARD_SIZE)).insertIgnore(eq(5L), anyInt());
    }

    @Test
    void ensure_existingBoard_marksReadyWithoutInsert() {
        TimeRoomCellRepository cells = mock(TimeRoomCellRepository.class);
        when(cells.countByEventId(6L)).thenReturn((long) TimeRoomTerritoryService.BOARD_SIZE);
        TimeRoomBoardInitializer init = new TimeRoomBoardInitializer(cells, mock(PlatformTransactionManager.class));

        init.ensure(6L);
        init.ensure(6L);

        verify(cells, never()).insertIgnore(anyLong(), anyInt());
        verify(cells, times(1)).countByEventId(6L);
        assertFalse(init.isReady(7L)); // 다른 이벤트는 영향 없음
    }
}
