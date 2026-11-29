package com.vgc.service.timeroom;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 시간 조각 점령전 점수 계산.
 * 모든 사용자의 보유 시간(밀리초)을 입력받아 0~1000으로 정규화된 점수를 반환한다.
 * 공식: score_i = round(1000 * ms_i / max_ms)
 * - max_ms == 0 이면 모두 0점
 * - 개인 ms == 0 이면 그 사용자는 결과에 포함되지 않음
 */
public class TimeRoomTerritoryScoring {
    /**
     * 사용자별 보유 시간 맵을 받아 정규화된 점수 맵을 반환한다.
     * @param millisByUserId 사용자 ID → 보유 시간(밀리초)
     * @return 사용자 ID → 정규화된 점수(0~1000)
     */
    public static Map<Long, Integer> scores(Map<Long, Long> millisByUserId) {
        if (millisByUserId == null || millisByUserId.isEmpty()) {
            return Collections.emptyMap();
        }

        // 최댓값 찾기
        long maxMillis = millisByUserId.values().stream()
            .mapToLong(Long::longValue)
            .max()
            .orElse(0L);

        Map<Long, Integer> result = new HashMap<>();

        if (maxMillis == 0) {
            // 모두 0이면 모두 0점 (스코어 맵에 포함 안 함)
            return result;
        }

        for (Map.Entry<Long, Long> entry : millisByUserId.entrySet()) {
            long userMillis = entry.getValue();
            if (userMillis == 0) {
                // 개인 ms == 0 이면 결과에 포함하지 않음
                continue;
            }
            int normalizedScore = Math.round(1000f * userMillis / maxMillis);
            result.put(entry.getKey(), normalizedScore);
        }

        return result;
    }
}
