package com.vgc.service.timeroom;

import java.util.Map;

/**
 * 시간의 방 퀘스트 1종의 서버 측 로직. 구현체는 @Component 로 등록하면 코어가 key 로 수집한다.
 * 점수는 항상 서버가 판정한다(0~1000). 클라이언트가 보낸 점수는 신뢰하지 않는다.
 */
public interface TimeRoomQuestHandler {

    /** 퀘스트 식별자 (MEMORY_CARDS, STOP_WATCH, NUMBER_GRID, TERRITORY, GOOD_WORDS). */
    String key();

    String title();

    String description();

    /** MINIGAME(재도전 가능) | ACTIVITY(재도전 없음, 별도 API로 점수 반영). */
    String type();

    default boolean retryable() { return "MINIGAME".equals(type()); }

    /** 시도 시작 시 클라이언트에 줄 payload(예: 카드 배치 seed, 문제 목록). 정답은 넣지 않는다. */
    Map<String, Object> start(TimeRoomAttemptContext ctx);

    /** 제출 판정. 0~1000. ctx.startPayload() 로 시작 시 발급한 값(정답 포함 가능)을 다시 읽는다. */
    int score(TimeRoomAttemptContext ctx, Map<String, Object> submission);

    /**
     * 동점 비교용 원기록 감점(낮을수록 잘함). 같은 점수끼리 이 값으로 승자를 가린다(예: 숫자판 1000점끼리는 더 빠른 사람).
     * 점수 상한(1000)·반올림·무감점 구간에 가려진 차이를 그대로 드러낸 값이다. 비교할 수 없으면 null.
     */
    default Double tieBreakPenalty(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        return null;
    }
}
