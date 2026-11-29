package com.vgc.service.timeroom;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomPolicyOpenAtTest {

    @Test
    void endAt_2359_opensSameDayAt0900() {
        LocalDateTime end = LocalDateTime.of(2026, 11, 30, 23, 59);
        // dev 기본(TIME_ROOM_OPEN_ALL 미설정)에서만 오픈 시각이 존재한다.
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return;
        assertEquals(LocalDateTime.of(2026, 11, 30, 9, 0),
                TimeRoomPolicy.questOpenAt(end, "MEMORY_CARDS"));
    }

    @Test
    void endAt_nextDayMidnight_opensPreviousDay() {
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return;
        LocalDateTime end = LocalDateTime.of(2026, 12, 1, 0, 0);
        assertEquals(LocalDateTime.of(2026, 11, 30, 9, 0),
                TimeRoomPolicy.questOpenAt(end, "MEMORY_CARDS"));
        assertEquals(LocalDateTime.of(2026, 11, 30, 17, 0),
                TimeRoomPolicy.questOpenAt(end, "GOOD_WORDS"));
    }

    @Test
    void unknownKey_returnsNull() {
        assertNull(TimeRoomPolicy.questOpenAt(LocalDateTime.of(2026, 11, 30, 23, 59), "NO_SUCH_QUEST"));
    }

    @Test
    void nullEndAt_returnsNull() {
        assertNull(TimeRoomPolicy.questOpenAt(null, "MEMORY_CARDS"));
    }
}
