package com.vgc.service.timeroom;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 시간 조각 점령전 점수 계산 (참여자 700~1000, 세제곱근 곡선).
 *
 * 한 번이라도 점령한 사람(점령 시간 > 0)은 기본 700점, 점령하지 않은 사람은 결과에 포함하지 않아 0점이다.
 *   r = 내 점령 시간 / 1위 점령 시간 (0~1)
 *   score = 700 + 300 * r^(1/3)
 * 2026-11-30 변경(이전: 500 + 500*r 직선): 다른 퀘스트 점수가 대부분 850~1000 이라 분포를 맞췄다.
 * 1위 점령 시간의 1/8(12.5%) 이상이면 850점 이상, 아주 조금만 참여해도 700점대.
 *   r=1:1000, 0.5:938, 0.3:901, 0.2:875, 0.125:850, 0.05:811, 0.01:765, 0.001:730, 0+:700
 * 점령 시간이 늘면 점수는 항상 오른다(단조 증가). 1위를 뒤쫓을수록 점수 차가 줄어든다.
 *
 * 1위 점수는 이벤트가 끝나기 전(확정 전)에는 999점, 이벤트가 끝나 순위가 확정되면 1000점이다.
 * (동점 1위는 모두 같은 점수. 1위가 아닌 사람은 항상 999점을 넘지 않는다.)
 */
public class TimeRoomTerritoryScoring {
    public static final int BASE_SCORE = 700;
    public static final int MAX_SCORE = 1000;
    public static final int PROVISIONAL_TOP_SCORE = 999;

    /** 확정(이벤트 종료) 후 점수. */
    public static Map<Long, Integer> scores(Map<Long, Long> millisByUserId) {
        return scores(millisByUserId, true);
    }

    /**
     * @param millisByUserId 사용자 ID → 보유 시간(밀리초)
     * @param finalized      true 면 1위 1000점, false(진행 중)면 1위 999점
     * @return 사용자 ID → 점수(700~1000). 보유 시간 0인 사용자는 포함되지 않음
     */
    public static Map<Long, Integer> scores(Map<Long, Long> millisByUserId, boolean finalized) {
        if (millisByUserId == null || millisByUserId.isEmpty()) {
            return Collections.emptyMap();
        }
        long max = 0;
        for (long v : millisByUserId.values()) max = Math.max(max, v);
        Map<Long, Integer> result = new HashMap<>();
        if (max <= 0) {
            return result;
        }
        int topScore = finalized ? MAX_SCORE : PROVISIONAL_TOP_SCORE;
        for (Map.Entry<Long, Long> entry : millisByUserId.entrySet()) {
            long mine = entry.getValue();
            if (mine <= 0) continue;
            if (mine == max) {
                result.put(entry.getKey(), topScore);
                continue;
            }
            double r = (double) mine / max;
            double score = BASE_SCORE + (MAX_SCORE - BASE_SCORE) * Math.cbrt(r);
            result.put(entry.getKey(), (int) Math.min(PROVISIONAL_TOP_SCORE, Math.round(score)));
        }
        return result;
    }
}
