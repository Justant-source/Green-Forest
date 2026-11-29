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

    // 환경변수 TIME_ROOM_OPEN_ALL=true 이면 오픈 시각 제한 없음 (dev 전용 테스트용; 미설정이 기본)
    private static final boolean OPEN_ALL = "true".equalsIgnoreCase(System.getenv("TIME_ROOM_OPEN_ALL"));

    // 퀘스트별 KST 오픈 시간 (hour of day, 0-23). OPEN_ALL 이면 비어 있어 모든 퀘스트가 열린 것으로 취급.
    public static final Map<String, Integer> QUEST_OPEN_HOURS = Collections.unmodifiableMap(new HashMap<String, Integer>() {{
        if (!OPEN_ALL) {
            put("MEMORY_CARDS", 9);
            put("STOP_WATCH", 11);
            put("NUMBER_GRID", 13);
            put("TERRITORY", 15);
            put("GOOD_WORDS", 17);
        }
    }});

    private TimeRoomPolicy() {}
}
