package com.vgc.service.timeroom;

/**
 * 시간의 방 물방울 경제 정책 (상수 모음).
 */
public class TimeRoomPolicy {
    // 물방울 비용
    public static final int RETRY_COST = 30;           // 재도전 비용
    public static final int SECOND_VIEW_COST = 20;     // 2등 점수 조회 비용
    public static final int SELF_VIEW_COST = 10;       // 내 순위 조회 비용

    // 점수
    public static final int MAX_SCORE = 1000;

    // 안내 문구
    public static final String RANKING_NOTE =
        "랭킹은 실시간으로 변합니다. 다시 확인하려면 물방울이 다시 필요합니다.";

    private TimeRoomPolicy() {}
}
