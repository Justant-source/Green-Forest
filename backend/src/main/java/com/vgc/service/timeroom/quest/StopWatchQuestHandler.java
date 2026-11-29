package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomQuestHandler;
import com.vgc.service.timeroom.TimeRoomAttemptContext;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 초침 멈추기: 정확히 10.00초에 멈추기
 * - start(): 최소한의 payload 반환 (클라이언트는 UI 표시용만 필요)
 * - score(): 서버의 startedAt ~ submittedAt 차이로 판정. 오차가 작을수록 높은 점수.
 *   오차 0ms → 1000점, 2000ms 이상 → 0점. 선형 감소.
 */
@Component
public class StopWatchQuestHandler implements TimeRoomQuestHandler {

    private static final long TARGET_MS = 10000; // 10.00초 (밀리초)
    private static final long MAX_ERROR_MS = 2000; // 2초 오차로 0점

    @Override
    public String key() {
        return "STOP_WATCH";
    }

    @Override
    public String title() {
        return "초침 멈추기";
    }

    @Override
    public String description() {
        return "화면을 가리고 정확히 10초에 멈추세요. 오차가 작을수록 높은 점수입니다.";
    }

    @Override
    public String type() {
        return "MINIGAME";
    }

    @Override
    public Map<String, Object> start(TimeRoomAttemptContext ctx) {
        // 클라이언트용 최소 payload (서버 시각은 이미 attempt 응답에 startedAt으로 전달됨)
        Map<String, Object> payload = new HashMap<>();
        payload.put("targetSeconds", 10);
        return payload;
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        // 경과 시간 계산 (서버 기준, 네트워크 지연 보정 없이 단순)
        long elapsedMs = java.time.temporal.ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());

        // 목표(10초)와의 오차 계산 (절댓값)
        long errorMs = Math.abs(elapsedMs - TARGET_MS);

        // 오차 범위 검증
        if (errorMs >= MAX_ERROR_MS) {
            return 0; // 오차가 2초 이상이면 0점
        }

        // 점수 계산: 오차 0 → 1000, 2000 → 0 (선형)
        int score = (int) (1000 - (errorMs * 1000.0 / MAX_ERROR_MS));

        return Math.max(0, Math.min(1000, score));
    }
}
