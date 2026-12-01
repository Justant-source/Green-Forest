package com.vgc.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.*;

class AppTimeTest {

    @Test
    void kstDayMapsToUtcRangeStartingAt1500ZPreviousDay() {
        LocalDateTime[] r = AppTime.kstDayRangeUtc(LocalDate.of(2026, 12, 1));
        assertEquals(LocalDateTime.of(2026, 11, 30, 15, 0), r[0]);
        assertEquals(LocalDateTime.of(2026, 12, 1, 15, 0), r[1]);
    }

    @Test
    void kstDayBoundaryIsExactlyAt1500Z() {
        LocalDateTime[] r = AppTime.kstDayRangeUtc(LocalDate.of(2026, 12, 1));
        LocalDateTime justBefore = LocalDateTime.of(2026, 11, 30, 14, 59, 59, 999_000_000); // 23:59:59.999 KST on 11-30
        LocalDateTime at = LocalDateTime.of(2026, 11, 30, 15, 0);                           // 00:00 KST on 12-01
        assertTrue(justBefore.isBefore(r[0]));
        assertFalse(at.isBefore(r[0]));
        assertTrue(at.isBefore(r[1]));
        // 08:46 KST (= 23:46Z the day before) belongs to 12-01 KST, not to 11-30
        assertFalse(LocalDateTime.of(2026, 11, 30, 23, 46).isBefore(r[0]));
    }

    @Test
    void monthAndWeekRanges() {
        LocalDateTime[] m = AppTime.kstMonthRangeUtc(YearMonth.of(2026, 12));
        assertEquals(LocalDateTime.of(2026, 11, 30, 15, 0), m[0]);
        assertEquals(LocalDateTime.of(2026, 12, 31, 15, 0), m[1]);
        // KST Mon 2026-11-23 .. Sun 2026-11-29 inclusive
        LocalDateTime[] w = AppTime.kstDateSpanRangeUtc(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29));
        assertEquals(LocalDateTime.of(2026, 11, 22, 15, 0), w[0]);
        assertEquals(LocalDateTime.of(2026, 11, 29, 15, 0), w[1]);
    }

    @Test
    void kstWallConversionsRoundTrip() {
        LocalDateTime utc = LocalDateTime.of(2026, 12, 1, 2, 0, 0);
        assertEquals(LocalDateTime.of(2026, 12, 1, 11, 0, 0), AppTime.toKstWall(utc));
        assertEquals(utc, AppTime.fromKstWall(AppTime.toKstWall(utc)));
        assertNull(AppTime.toKstWall(null));
        assertNull(AppTime.fromKstWall(null));
    }

    @Test
    void epochMsRoundTrip() {
        LocalDateTime utc = LocalDateTime.of(2026, 12, 1, 0, 0, 0);
        long ms = AppTime.toEpochMs(utc);
        assertEquals(1796083200000L, ms);
        assertEquals(utc, AppTime.fromEpochMs(ms));
    }

    @Test
    void isoUtcHasMillisAndZ() {
        assertEquals("2026-12-01T02:00:00.123Z", AppTime.isoUtc(LocalDateTime.of(2026, 12, 1, 2, 0, 0, 123_456_000)));
        assertEquals("2026-12-01T02:00:00.000Z", AppTime.isoUtc(LocalDateTime.of(2026, 12, 1, 2, 0)));
        assertNull(AppTime.isoUtc(null));
    }

    @Test
    void legacyStringsKeepPre20261201Format() {
        assertEquals("2026-12-01T11:00", AppTime.legacyKstWall(LocalDateTime.of(2026, 12, 1, 2, 0, 0)));
        assertEquals("2026-12-01T11:00:00.038", AppTime.legacyKstWall(LocalDateTime.of(2026, 12, 1, 2, 0, 0, 38_000_000)));
        assertEquals("2026-12-01T02:00:00.038", AppTime.legacyUtcWall(LocalDateTime.of(2026, 12, 1, 2, 0, 0, 38_000_000)));
        assertNull(AppTime.legacyKstWall(null));
        assertNull(AppTime.legacyUtcWall(null));
    }

    @Test
    void parseToUtcHandlesOffsetsAndNaive() {
        LocalDateTime expect = LocalDateTime.of(2026, 12, 1, 2, 0, 0);
        assertEquals(expect, AppTime.parseToUtc("2026-12-01T02:00:00Z"));
        assertEquals(expect, AppTime.parseToUtc("2026-12-01T11:00:00+09:00"));
        assertEquals(expect, AppTime.parseToUtc("2026-12-01T02:00:00"));      // naive = UTC
        assertEquals(expect, AppTime.parseToUtc("2026-12-01T02:00"));
        assertEquals(LocalDateTime.of(2026, 12, 1, 2, 0, 0, 123_000_000), AppTime.parseToUtc("2026-12-01T02:00:00.123Z"));
        assertNull(AppTime.parseToUtc("  "));
    }

    @Test
    void nowUtcIsCloseToSystemUtc() {
        long diff = Math.abs(AppTime.toEpochMs(AppTime.nowUtc()) - System.currentTimeMillis());
        assertTrue(diff < 2000, "nowUtc must be UTC wall, diff ms=" + diff);
    }
}
