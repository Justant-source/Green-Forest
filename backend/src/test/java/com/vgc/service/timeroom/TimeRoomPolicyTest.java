package com.vgc.service.timeroom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomPolicyTest {

    @Test
    void testRetiryCostUpdated() {
        assertEquals(10, TimeRoomPolicy.RETRY_COST, "Retry cost should be 10 drops");
    }

    @Test
    void testFirstViewCost() {
        assertEquals(10, TimeRoomPolicy.FIRST_VIEW_COST, "First view cost should be 10 drops");
    }

    @Test
    void testQuestOpenHoursMapExists() {
        assertNotNull(TimeRoomPolicy.QUEST_OPEN_HOURS, "Quest open hours map should exist");
        assertFalse(TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty(), "Quest open hours map should not be empty");
    }

    @Test
    void testQuestOpenHoursMapping() {
        assertEquals(9, TimeRoomPolicy.QUEST_OPEN_HOURS.get("MEMORY_CARDS"), "MEMORY_CARDS should open at 09:00");
        assertEquals(11, TimeRoomPolicy.QUEST_OPEN_HOURS.get("STOP_WATCH"), "STOP_WATCH should open at 11:00");
        assertEquals(13, TimeRoomPolicy.QUEST_OPEN_HOURS.get("NUMBER_GRID"), "NUMBER_GRID should open at 13:00");
        assertEquals(15, TimeRoomPolicy.QUEST_OPEN_HOURS.get("TERRITORY"), "TERRITORY should open at 15:00");
        assertEquals(17, TimeRoomPolicy.QUEST_OPEN_HOURS.get("GOOD_WORDS"), "GOOD_WORDS should open at 17:00");
    }

    @Test
    void testQuestOpenHoursMapUnmodifiable() {
        // Map should be unmodifiable
        assertThrows(UnsupportedOperationException.class, () -> {
            TimeRoomPolicy.QUEST_OPEN_HOURS.put("TEST", 20);
        }, "Quest open hours map should be unmodifiable");
    }
}
