package com.vgc.service.timeroom;

import org.junit.jupiter.api.Test;

import com.vgc.util.AppTime;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomPolicyOpenAtTest {

    @Test
    void endAt_2359_opensSameDayAt0900() {
        LocalDateTime end = AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 23, 59)); // endAt 은 UTC 벽시계
        // dev 기본(TIME_ROOM_OPEN_ALL 미설정)에서만 오픈 시각이 존재한다.
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return;
        assertEquals(AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 9, 0)),
                TimeRoomPolicy.questOpenAt(end, "MEMORY_CARDS"));
    }

    @Test
    void endAt_nextDayMidnight_opensPreviousDay() {
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return;
        LocalDateTime end = AppTime.fromKstWall(LocalDateTime.of(2026, 12, 1, 0, 0)); // = 2026-11-30T15:00Z
        assertEquals(AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 9, 0)),
                TimeRoomPolicy.questOpenAt(end, "MEMORY_CARDS"));
        assertEquals(AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 15, 0)),
                TimeRoomPolicy.questOpenAt(end, "GOOD_WORDS"));
    }

    @Test
    void utcEndAt1500Z_isKstMidnight_opensKstPreviousDay_returnsUtc() {
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return;
        // 2026-11-30T15:00Z == 2026-12-01 00:00 KST -> 기준일은 11/30(KST), MEMORY_CARDS 09시 KST == 2026-11-30T00:00Z
        assertEquals(LocalDateTime.of(2026, 11, 30, 0, 0),
                TimeRoomPolicy.questOpenAt(LocalDateTime.of(2026, 11, 30, 15, 0), "MEMORY_CARDS"));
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
