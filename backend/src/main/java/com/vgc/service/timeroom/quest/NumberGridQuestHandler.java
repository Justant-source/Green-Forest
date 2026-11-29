package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 시간의 숫자판 (NUMBER_GRID) 핸들러.
 * 슐테 테이블(Schulte Table): 1~25를 5x5 그리드에 무작위 배치.
 * 사용자는 1부터 25까지 순서대로 최대한 빠르게 터치.
 *
 * SCORING FORMULA:
 * - 최고 점수 1000점: ~12초 (expert-fast)
 * - Gaussian-like steep falloff: score = 1000 * exp(-((t - T0) / sigma)^2)
 *   where T0 = 12000ms, sigma = 8000ms
 * - 결과: casual(25-30s) ~= 150-350점, >=60s ~= 0점
 * - 완성하지 못하거나 순서 오류 또는 5초 미만: 0점
 * - 최소값 0, 정수로 표시
 */
@Component
public class NumberGridQuestHandler implements TimeRoomQuestHandler {

    private static final int GRID_SIZE = 25; // 5x5
    private static final long MIN_MILLISECONDS = 5000; // 5초 미만은 의심 (매크로)
    private static final long PERFECT_TIME_MS = 12000; // 12초를 최고점 기준으로 삼음
    private static final long GAUSSIAN_SIGMA_MS = 10000; // 12초 이하 1000, 20초 ≈527, 25초 ≈185, 30초 ≈39

    @Override
    public String key() {
        return "NUMBER_GRID";
    }

    @Override
    public String title() {
        return "시간의 숫자판";
    }

    @Override
    public String description() {
        return "1부터 25까지 순서대로 최대한 빠르게 터치하세요!";
    }

    @Override
    public String type() {
        return "MINIGAME";
    }

    @Override
    public Map<String, Object> start(TimeRoomAttemptContext ctx) {
        // seed는 eventId + userId + attemptNo 조합
        long seed = ctx.eventId() * 1000000L + ctx.userId() * 1000L + ctx.attemptNo();
        Random random = new Random(seed);

        // 1~25를 섞은 배치 생성
        List<Integer> numbers = new ArrayList<>();
        for (int i = 1; i <= GRID_SIZE; i++) {
            numbers.add(i);
        }
        Collections.shuffle(numbers, random);

        Map<String, Object> payload = new HashMap<>();
        // 클라이언트에 배치 전달 (1~25의 순서)
        payload.put("layout", numbers);
        // 서버 측 정답 (1~25 순서)
        List<Integer> correctSequence = new ArrayList<>();
        for (int i = 1; i <= GRID_SIZE; i++) {
            correctSequence.add(i);
        }
        payload.put("_correctSequence", correctSequence);

        return payload;
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        // 클라이언트가 보낸 터치 순서
        @SuppressWarnings("unchecked")
        List<Integer> taps = (List<Integer>) submission.get("taps");
        Boolean completed = (Boolean) submission.get("completed");

        // 완성하지 못했거나 25개를 다 누르지 못했으면 0점
        if (completed == null || !completed || taps == null || taps.size() != GRID_SIZE) {
            return 0;
        }

        // 정답 순서 (1~25)
        @SuppressWarnings("unchecked")
        List<Integer> correctSequence = (List<Integer>) ctx.startPayload().get("_correctSequence");
        if (correctSequence == null || correctSequence.size() != GRID_SIZE) {
            return 0;
        }

        // 순서가 정확한지 확인
        for (int i = 0; i < GRID_SIZE; i++) {
            if (!taps.get(i).equals(correctSequence.get(i))) {
                return 0; // 하나라도 틀리면 0점
            }
        }

        // 경과 시간 검증 및 점수 계산
        long elapsedMs = ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());
        // 네트워크 지연 제외: 클라이언트 측정값이 서버 측정과 모순되지 않으면 사용 (server-3000 ≤ client ≤ server+50)
        Object ce = submission.get("clientElapsedMs");
        if (ce instanceof Number n) {
            long c = n.longValue();
            if (c > 0 && c <= elapsedMs + 50 && c >= elapsedMs - 3000) elapsedMs = c;
        }

        // 5초 미만: 매크로 의심 (0점)
        if (elapsedMs < MIN_MILLISECONDS) {
            return 0;
        }

        // Gaussian-like scoring: score = 1000 * exp(-((t - T0) / sigma)^2)
        return calculateGaussianScore(elapsedMs);
    }

    private int calculateGaussianScore(long elapsedMs) {
        double timeDiff = (double) Math.max(0, elapsedMs - PERFECT_TIME_MS);
        double exponent = -Math.pow(timeDiff / GAUSSIAN_SIGMA_MS, 2.0);
        double scoreDouble = 1000.0 * Math.exp(exponent);
        return (int) Math.round(Math.max(0, Math.min(1000, scoreDouble)));
    }
}
