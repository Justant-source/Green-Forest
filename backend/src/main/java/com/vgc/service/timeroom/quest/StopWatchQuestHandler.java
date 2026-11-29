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
 *   0초 0점 → 10초 1000점 → 20초 0점의 대칭 곡선 (calculateScore 참고).
 *
 * 클라이언트 elapsed 검증 (plausibility):
 *   0 < clientElapsedMs ≤ serverElapsedMs + 50 (최대 50ms 클라이언트가 더 빠름 허용)
 *   clientElapsedMs ≥ serverElapsedMs - 120000 (시작 버튼을 누르기 전 대기 시간 허용)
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
                // - clientElapsedMs ≥ serverElapsedMs - 120000 (시작 버튼 누르기 전 대기 시간 허용)
                if (clientElapsedMs > 0
                        && clientElapsedMs <= serverElapsedMs + 50
                        && clientElapsedMs >= serverElapsedMs - 120000) {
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
     * 점수 계산 순수 함수 (단위 테스트용). e = |elapsedMs - 10000| (ms).
     * 0초에서 0점으로 시작해 10초에 1000점, 이후 대칭으로 내려와 20초에 다시 0점.
     * 구간(구간 사이는 직선 보간):
     *   e 0~0.5초:  1000 → 850  (정점이 뾰족해 0.01초 차이도 약 20점 차이: 10ms=979, 50ms=953, 100ms=933, 200ms=905)
     *   e 0.5~1초:  850 → 700   (9.5초/10.5초 = 850, 9초/11초 = 700)
     *   e 1~3초:    700 → 500   (7초/13초 = 500)
     *   e 3~5초:    500 → 300   (5초/15초 = 300)
     *   e 5~10초:   300 → 0     (0초/20초 = 0)
     */
    public static int calculateScore(double errorMs) {
        double e = Math.abs(errorMs);
        double score;
        if (e <= 500) {
            score = 1000 - 150 * Math.sqrt(e / 500.0);
        } else if (e <= 1000) {
            score = 850 - 150 * (e - 500) / 500.0;
        } else if (e <= 3000) {
            score = 700 - 200 * (e - 1000) / 2000.0;
        } else if (e <= 5000) {
            score = 500 - 200 * (e - 3000) / 2000.0;
        } else if (e <= 10000) {
            score = 300 - 300 * (e - 5000) / 5000.0;
        } else {
            score = 0;
        }
        return (int) Math.max(0, Math.min(1000, Math.round(score)));
    }
}
