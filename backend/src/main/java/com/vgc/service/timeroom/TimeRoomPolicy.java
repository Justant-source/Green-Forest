package com.vgc.service.timeroom;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 시간의 방 물방울 경제 정책 (상수 모음).
 */
public class TimeRoomPolicy {
    // 물방울 비용
    public static final int RETRY_COST = 10;           // 재도전 비용
    public static final int TOP_VIEW_COST = 10;        // 1~3등 점수 잠금 해제 비용
    public static final int TOP_UNLOCK_SECONDS = 60;   // 잠금 해제 유지 시간

    // 점수
    public static final int MAX_SCORE = 1000;

    // 안내 문구
    public static final String RANKING_NOTE =
        "랭킹은 실시간으로 변합니다. 다시 확인하려면 물방울이 다시 필요합니다.";

    // 환경변수 TIME_ROOM_OPEN_ALL=true 이면 오픈 시각 제한 없음 (dev 전용 테스트용; 미설정이 기본).
    // 활성 Spring 프로필이 dev 일 때만 효력이 있다(TimeRoomPolicyProfileInit 이 기동 시 허용 여부를 넣는다). prod 에서는 무시된다.
    private static final boolean OPEN_ALL_ENV = "true".equalsIgnoreCase(System.getenv("TIME_ROOM_OPEN_ALL"));
    private static volatile boolean openAllAllowed = false;

    /** 프로필 판정 결과를 넣는다(dev 면 true). 기본값 false 라서 초기화 전에는 항상 오픈 시각 제한이 적용된다. */
    static void setOpenAllAllowed(boolean allowed) {
        openAllAllowed = allowed;
    }

    /** 오픈 시각 제한을 끌지 여부: 환경변수가 켜져 있고 dev 프로필일 때만 true. */
    public static boolean isOpenAll() {
        return OPEN_ALL_ENV && openAllAllowed;
    }

    // 퀘스트별 KST 오픈 시간 (hour of day, 0-23). 이 표가 오픈 시각의 유일한 출처다.
    // 주의: 2026-11-30 이벤트(09/11/13/15/17시) 기준 하드코딩이다. 다음 이벤트를 열기 전에 반드시 다시 검토할 것.
    // OPEN_ALL 일 때는 questOpenAt 이 null 을 돌려줘 모든 퀘스트가 열린 것으로 취급한다(이 표는 비우지 않는다).
    public static final Map<String, Integer> QUEST_OPEN_HOURS = Collections.unmodifiableMap(new HashMap<String, Integer>() {{
        put("MEMORY_CARDS", 9);
        put("STOP_WATCH", 11);
        put("NUMBER_GRID", 13);
        put("GOOD_WORDS", 15);   // 2026-11-30 순서 변경: 감사 15시 → 점령전 17시
        put("TERRITORY", 17);
    }});

    /**
     * 퀘스트 오픈 시각(UTC 벽시계). 오픈 "시"는 KST 업무 규칙이라 endAt(UTC)을 KST 로 바꿔 날짜를 잡고,
     * 그 날 {@code QUEST_OPEN_HOURS} 시(KST)를 다시 UTC 로 돌려준다. 오픈 시간이 없으면(dev 의 OPEN_ALL 포함) null.
     * 기준 날짜는 "종료 시각 1초 전"의 날짜다. 종료를 11/30 23:59 로 넣든 12/01 00:00 으로 넣든 11/30 에 열린다.
     * (예전에는 endAt 날짜를 그대로 써서 12/01 00:00 종료 이벤트의 퀘스트가 12/01 에 열리는 문제가 있었다.)
     */
    public static java.time.LocalDateTime questOpenAt(java.time.LocalDateTime endAt, String questKey) {
        if (isOpenAll()) return null;
        Integer hour = QUEST_OPEN_HOURS.get(questKey);
        if (hour == null || endAt == null) return null;
        java.time.LocalDate kstDay = com.vgc.util.AppTime.toKstWall(endAt.minusSeconds(1)).toLocalDate();
        return com.vgc.util.AppTime.fromKstWall(kstDay.atTime(hour, 0));
    }

    private TimeRoomPolicy() {}
}
