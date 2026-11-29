package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * GOOD_WORDS 퀘스트 (덕담 남기기).
 * ACTIVITY 타입이므로 start/score는 사용되지 않음.
 * 점수 반영은 TimeRoomWishService에서 recordScore로 직접 처리.
 */
@Component
public class GoodWordsQuestHandler implements TimeRoomQuestHandler {

    @Override
    public String key() {
        return "GOOD_WORDS";
    }

    @Override
    public String title() {
        return "시간 속 덕담";
    }

    @Override
    public String description() {
        return "동료들에게 덕담을 남겨주세요. (최대 5명)";
    }

    @Override
    public String type() {
        return "ACTIVITY";
    }

    @Override
    public Map<String, Object> start(TimeRoomAttemptContext ctx) {
        // ACTIVITY 타입이므로 사용되지 않음
        throw new UnsupportedOperationException("GOOD_WORDS is ACTIVITY type and does not use start()");
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        // ACTIVITY 타입이므로 사용되지 않음
        throw new UnsupportedOperationException("GOOD_WORDS is ACTIVITY type and does not use score()");
    }
}
