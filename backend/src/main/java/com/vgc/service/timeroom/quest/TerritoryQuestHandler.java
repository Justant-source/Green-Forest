package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 시간 조각 점령전(TERRITORY) 퀘스트 핸들러.
 * ACTIVITY 타입이므로 start/score는 사용되지 않음.
 * 점수 반영은 TimeRoomTerritoryScheduler에서 직접 처리.
 */
@Component
public class TerritoryQuestHandler implements TimeRoomQuestHandler {

    @Override
    public String key() {
        return "TERRITORY";
    }

    @Override
    public String title() {
        return "시간 조각 점령전";
    }

    @Override
    public String description() {
        return "5x5 보드에서 셀을 점유하고 다른 사람의 셀을 뺏어 보세요!";
    }

    @Override
    public String type() {
        return "ACTIVITY";
    }

    @Override
    public Map<String, Object> start(TimeRoomAttemptContext ctx) {
        // ACTIVITY 타입이므로 사용되지 않음
        throw new UnsupportedOperationException("TERRITORY is ACTIVITY type and does not use start()");
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        // ACTIVITY 타입이므로 사용되지 않음
        throw new UnsupportedOperationException("TERRITORY is ACTIVITY type and does not use score()");
    }
}
