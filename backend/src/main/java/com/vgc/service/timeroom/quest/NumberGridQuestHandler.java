package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import org.springframework.stereotype.Component;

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
 * - 점수 = 1000 * (1 - ((경과초 - 15) / 105)^2) - 10 * 잘못 누른 횟수, 0..1000 (음수 없음)
 * - 15초까지는 시간 감점 없음. 15~30초는 0.5초당 1점, 30초 이후는 0.25초당 1점 감점(밀리초 연속, 0 미만은 0).
 * - 클라이언트는 모든 터치(틀린 것 포함)를 순서대로 보내고, 서버가 재생해 잘못 누른 횟수를 센다.
 * - 25까지 완주하지 못했거나 5초 미만(매크로 의심): 0점
 */
@Component
public class NumberGridQuestHandler implements TimeRoomQuestHandler {

    private static final int GRID_SIZE = 25; // 5x5
    private static final long MIN_MILLISECONDS = 5000; // 5초 미만은 의심 (매크로)
    private static final long FREE_TIME_MS = 15000;  // 15초까지 시간 감점 없음
    private static final long FAST_DECAY_MS = 30000; // 30초부터 감점 속도 2배
    private static final int WRONG_TAP_PENALTY = 10;
    private static final int MAX_TAP_LOG = 500;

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
        if (submission == null || !(submission.get("taps") instanceof List<?> rawTaps)) {
            return 0;
        }
        if (rawTaps.size() < GRID_SIZE || rawTaps.size() > MAX_TAP_LOG) {
            return 0;
        }

        // 터치 기록 재생: 다음 정답 숫자와 같으면 전진, 아니면 오답
        int expected = 1;
        int wrong = 0;
        for (Object o : rawTaps) {
            if (!(o instanceof Number n)) return 0;
            int v = n.intValue();
            if (v < 1 || v > GRID_SIZE) return 0;
            if (v == expected) {
                expected++;
            } else {
                wrong++;
            }
        }
        if (expected != GRID_SIZE + 1) {
            return 0; // 완주하지 못함
        }

        long elapsedMs = ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());
        // 클라이언트 측정값(시작 버튼 누른 뒤 경과)이 서버 측정과 모순되지 않으면 사용.
        // 시작 버튼을 누르기 전 대기 시간(최대 120초)을 허용한다.
        Object ce = submission.get("clientElapsedMs");
        if (ce instanceof Number n) {
            long c = n.longValue();
            if (c > 0 && c <= elapsedMs + 50 && c >= elapsedMs - 120000) elapsedMs = c;
        }

        // 5초 미만: 매크로 의심 (0점)
        if (elapsedMs < MIN_MILLISECONDS) {
            return 0;
        }

        return calculateScore(elapsedMs, wrong);
    }

    /**
     * 점수 = 1000 - (15~30초 구간 0.5초당 1점) - (30초 이후 0.25초당 1점) - 10 * 오답. 0 미만은 0.
     * 15초까지 1000, 30초 970, 60초 850, 90초 730, 120초 610, 약 272초에 0. 항상 0..1000.
     */
    public static int calculateScore(long elapsedMs, int wrongTaps) {
        double slowSec = Math.max(0, Math.min(elapsedMs, FAST_DECAY_MS) - FREE_TIME_MS) / 1000.0;
        double fastSec = Math.max(0, elapsedMs - FAST_DECAY_MS) / 1000.0;
        double timeScore = 1000.0 - 2.0 * slowSec - 4.0 * fastSec;
        double score = timeScore - WRONG_TAP_PENALTY * Math.max(0, wrongTaps);
        return (int) Math.max(0, Math.min(1000, Math.round(score)));
    }
}
