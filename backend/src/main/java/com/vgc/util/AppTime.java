package com.vgc.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 시간의 단일 출처.
 *
 * <p>정책: <b>DB 와 백엔드 내부의 모든 {@link LocalDateTime} 은 UTC 벽시계</b>다.
 * JVM(-Duser.timezone=UTC) · JDBC(connectionTimeZone=UTC) · Hibernate(jdbc.time_zone=UTC) 가 모두 UTC 라 변환이 없다.
 * 화면은 KST 로 표시한다(프론트). 일·주·월 경계, 출석 시간대(06~11시), 날짜 키(checkin_date, week_*, period_key)처럼
 * 업무 규칙이 KST 인 것만 이 클래스의 KST 헬퍼로 계산하고, 결과는 UTC 인스턴트(벽시계)로 바꿔 비교·저장한다.
 *
 * <p>이 클래스 밖에서 {@code LocalDateTime.now(...)} / {@code ZoneId.of("Asia/Seoul")} 를 쓰지 않는다.
 */
public final class AppTime {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    public static final ZoneId UTC = ZoneOffset.UTC;

    private static final DateTimeFormatter ISO_UTC_MS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");

    private AppTime() {}

    // ───────── 현재 시각 ─────────

    /** 지금(UTC 벽시계). 영속·비교하는 모든 타임스탬프는 이 값을 쓴다. */
    public static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    /** 지금의 KST 벽시계. 저장·비교 금지 — 시각대(06~11시) 같은 KST 업무 규칙 판정 전용. */
    public static LocalDateTime nowKstWall() {
        return LocalDateTime.now(KST);
    }

    /** 지금의 KST ZonedDateTime (출석 시간대/요일 판정용). */
    public static ZonedDateTime nowKstZoned() {
        return ZonedDateTime.now(KST);
    }

    public static LocalDate todayKst() {
        return LocalDate.now(KST);
    }

    public static YearMonth currentMonthKst() {
        return YearMonth.now(KST);
    }

    // ───────── KST 경계 → UTC 범위 [start, end) ─────────

    /** KST 달력일 [00:00, +1일) 을 UTC 벽시계 범위로. 예: 2026-12-01(KST) → [2026-11-30T15:00, 2026-12-01T15:00). */
    public static LocalDateTime[] kstDayRangeUtc(LocalDate kstDate) {
        LocalDateTime start = fromKstWall(kstDate.atStartOfDay());
        return new LocalDateTime[]{start, fromKstWall(kstDate.plusDays(1).atStartOfDay())};
    }

    public static LocalDateTime[] todayKstDayRangeUtc() {
        return kstDayRangeUtc(todayKst());
    }

    /** KST 달력일 firstDay ~ lastDay(포함) 를 UTC 범위 [start, end) 로. 주간 리포트용. */
    public static LocalDateTime[] kstDateSpanRangeUtc(LocalDate firstDay, LocalDate lastDayInclusive) {
        return new LocalDateTime[]{
                fromKstWall(firstDay.atStartOfDay()),
                fromKstWall(lastDayInclusive.plusDays(1).atStartOfDay())};
    }

    /** KST 달력월 [1일 00:00, 다음달 1일 00:00) 을 UTC 범위로. */
    public static LocalDateTime[] kstMonthRangeUtc(YearMonth month) {
        return new LocalDateTime[]{
                fromKstWall(month.atDay(1).atStartOfDay()),
                fromKstWall(month.plusMonths(1).atDay(1).atStartOfDay())};
    }

    // ───────── 변환 ─────────

    /** UTC 벽시계 → KST 벽시계 (표시·업무 규칙 판정용). */
    public static LocalDateTime toKstWall(LocalDateTime utcWall) {
        return utcWall == null ? null : utcWall.atOffset(ZoneOffset.UTC).atZoneSameInstant(KST).toLocalDateTime();
    }

    /** KST 벽시계(관리자가 입력한 값 등) → UTC 벽시계. */
    public static LocalDateTime fromKstWall(LocalDateTime kstWall) {
        return kstWall == null ? null : kstWall.atZone(KST).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    public static long toEpochMs(LocalDateTime utcWall) {
        return utcWall.toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    public static LocalDateTime fromEpochMs(long epochMs) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneOffset.UTC);
    }

    // ───────── 직렬화 ─────────

    /** UTC 벽시계 → {@code 2026-12-01T02:00:00.123Z}. null 이면 null. */
    public static String isoUtc(LocalDateTime utcWall) {
        return utcWall == null ? null : ISO_UTC_MS.format(utcWall);
    }

    /**
     * 외부 polling 소비자(/api/bot, outbound payload) 호환용. 2026-12-01 이전과 같은 문자열:
     * KST 벽시계, 오프셋 없음 ({@code LocalDateTime.toString()} 형식). 소비자 수정 전까지 형식 변경 금지.
     */
    public static String legacyKstWall(LocalDateTime utcWall) {
        if (utcWall == null) return null;
        return toKstWall(utcWall).toString();
    }

    /**
     * 외부 polling 소비자(/api/notify/events createdAt, GACHA_WIN drawnAt) 호환용. 2026-12-01 이전과 같은 문자열:
     * UTC 벽시계, 오프셋 없음. 소비자 수정 전까지 형식 변경 금지.
     */
    public static String legacyUtcWall(LocalDateTime utcWall) {
        return utcWall == null ? null : utcWall.toString();
    }

    /** 요청 값 파싱: 오프셋(Z, +09:00)이 있으면 UTC 로 변환, 없는 naive 값은 UTC 로 해석한다. */
    public static LocalDateTime parseToUtc(String text) {
        if (text == null) return null;
        String s = text.trim();
        if (s.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(s).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignore) {
            // naive
        }
        if (s.length() == 16 && s.charAt(10) == 'T') s = s + ":00"; // yyyy-MM-ddTHH:mm
        return LocalDateTime.parse(s);
    }
}
