package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomQuestHandler;
import com.vgc.service.timeroom.TimeRoomAttemptContext;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 초침 멈추기: 정확히 10.000초에 멈추기
 * - start(): 최소한의 payload 반환 (클라이언트는 UI 표시용만 필요)
 * - score(): 클라이언트 측정 elapsed를 받으면 우선 사용(네트워크 지연 보정).
 *   서버의 startedAt ~ submittedAt 차이로 fallback.
 *   오차 ≤100ms: 1000 - 100*(e/100)^2
 *   오차 >100ms: 900*exp(-(e-100)/80)
 *   반올림 후 0..1000 범위 고정.
 *
 * 클라이언트 elapsed 검증 (plausibility):
 *   0 < clientElapsedMs ≤ serverElapsedMs + 50 (최대 50ms 클라이언트가 더 빠름 허용)
 *   clientElapsedMs ≥ serverElapsedMs - 3000 (최대 3초 차이, 네트워크 지연 대비)
 */
@Component
public class StopWatchQuestHandler implements TimeRoomQuestHandler {

    private static final long TARGET_MS = 10000; // 10.000초 (밀리초)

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
        // 서버 경과 시간 계산
        long serverElapsedMs = java.time.temporal.ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());

        // 클라이언트 경과 시간 추출 (plausibility check)
        long elapsedMs = serverElapsedMs;
        if (submission != null && submission.containsKey("clientElapsedMs")) {
            Object clientElapsedObj = submission.get("clientElapsedMs");
            if (clientElapsedObj instanceof Number) {
                long clientElapsedMs = ((Number) clientElapsedObj).longValue();
                // Plausibility check:
                // - 0 < clientElapsedMs ≤ serverElapsedMs + 50 (최대 50ms 클라이언트가 더 빠름)
                // - clientElapsedMs ≥ serverElapsedMs - 3000 (네트워크 지연 대비)
                if (clientElapsedMs > 0
                        && clientElapsedMs <= serverElapsedMs + 50
                        && clientElapsedMs >= serverElapsedMs - 3000) {
                    elapsedMs = clientElapsedMs;
                }
                // 범위 밖이면 serverElapsedMs 사용 (silent fallback)
            }
        }

        // 목표(10초)와의 오차 계산 (절댓값, ms 단위)
        double errorMs = Math.abs(elapsedMs - TARGET_MS);

        // 점수 계산 (pure static formula)
        return calculateScore(errorMs);
    }

    /**
     * 점수 계산 순수 함수 (단위 테스트용).
     * e = |elapsedMs - 10000|
     * if e ≤ 100: score = 1000 - 100*(e/100)^2
     * else: score = 900*exp(-(e-100)/80)
     * 반올림 후 0..1000 범위 고정.
     */
    public static int calculateScore(double errorMs) {
        double score;
        if (errorMs <= 100) {
            // e ≤ 100: 1000 - 100*(e/100)^2
            double ratio = errorMs / 100.0;
            score = 1000 - 100 * ratio * ratio;
        } else {
            // e > 100: 900*exp(-(e-100)/80)
            score = 900 * Math.exp(-(errorMs - 100) / 80.0);
        }
        // 반올림 후 범위 고정
        int rounded = Math.round((float) score);
        return Math.max(0, Math.min(1000, rounded));
    }
}
