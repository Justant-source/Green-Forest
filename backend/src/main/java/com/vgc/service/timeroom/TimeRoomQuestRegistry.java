package com.vgc.service.timeroom;

import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 시간의 방 퀘스트 핸들러 레지스트리.
 * B/C/D 에이전트가 @Component 로 등록한 TimeRoomQuestHandler 들을 수집·조회.
 * 고정 순서: MEMORY_CARDS, STOP_WATCH, NUMBER_GRID, GOOD_WORDS, TERRITORY (오픈 시각 순, 2026-11-30 감사↔점령전 교체)
 */
@Component
public class TimeRoomQuestRegistry {
    private final List<TimeRoomQuestHandler> allHandlers;
    private final Map<String, TimeRoomQuestHandler> handlersByKey;

    // 고정 순서 (시상 시 사용)
    private static final List<String> FIXED_ORDER = List.of(
        "MEMORY_CARDS", "STOP_WATCH", "NUMBER_GRID", "GOOD_WORDS", "TERRITORY"
    );

    public TimeRoomQuestRegistry(List<TimeRoomQuestHandler> handlers) {
        // 주입된 핸들러들을 고정 순서대로 정렬
        this.allHandlers = handlers.stream()
            .sorted((a, b) -> {
                int aIdx = FIXED_ORDER.indexOf(a.key());
                int bIdx = FIXED_ORDER.indexOf(b.key());
                if (aIdx < 0) aIdx = Integer.MAX_VALUE;
                if (bIdx < 0) bIdx = Integer.MAX_VALUE;
                return Integer.compare(aIdx, bIdx);
            })
            .toList();

        this.handlersByKey = allHandlers.stream()
            .collect(Collectors.toMap(TimeRoomQuestHandler::key, h -> h));
    }

    public List<TimeRoomQuestHandler> all() {
        return allHandlers;
    }

    public TimeRoomQuestHandler get(String key) {
        return handlersByKey.get(key);
    }

    public boolean exists(String key) {
        return handlersByKey.containsKey(key);
    }
}
