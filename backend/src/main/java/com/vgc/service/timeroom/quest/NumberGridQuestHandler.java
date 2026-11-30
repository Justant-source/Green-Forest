package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 시간의 숫자판 (NUMBER_GRID) 핸들러.
 * 슐테 테이블(Schulte Table): 1~25를 5x5 그리드에 무작위 배치.
 * 사용자는 1부터 25까지 순서대로 최대한 빠르게 터치.
 *
 * SCORING FORMULA:
 * - 점수 = 1000 - 시간 감점 - 10 * 잘못 누른 횟수, 0..1000 (음수 없음)
 * - 13초까지는 시간 감점 없음. 13초부터 0.25초당 1점(1초당 4점) 감점(밀리초 연속, 0 미만은 0).
 * - 클라이언트는 모든 터치(틀린 것 포함)를 순서대로 보내고, 서버가 재생해 잘못 누른 횟수를 센다.
 * - 25까지 완주하지 못했거나 5초 미만(매크로 의심): 0점
 * - 경과시간은 ElapsedTime 규칙: 서버가 시작 버튼(/begin)을 기록한 경우에만 그럴듯한 clientElapsedMs 를 사용하고,
 *   그 외에는 서버 startedAt ~ submittedAt 을 사용한다(0점으로 떨어뜨리지 않는다).
 * - 배치(layout)는 매 start() 마다 SecureRandom 으로 섞는다. 같은 시도 재진입 시에도 배치를 미리 알 수 없게 하기 위함.
 */
@Component
public class NumberGridQuestHandler implements TimeRoomQuestHandler {

    private static final int GRID_SIZE = 25; // 5x5
    private static final long MIN_MILLISECONDS = 5000; // 5초 미만은 의심 (매크로)
    private static final long FREE_TIME_MS = 13000;  // 13초까지 시간 감점 없음 (2026-11-30 15초 → 13초)
    private static final double PENALTY_PER_SEC = 4.0; // 13초부터 0.25초당 1점 (2026-11-30 단일 구간으로 변경)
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
        // 매 start() 마다 비결정적으로 섞는다 (eventId/userId/attemptNo 로 시드하면 재진입 시 배치가 노출됨)
        // 1~25를 섞은 배치 생성
        List<Integer> numbers = new ArrayList<>();
        for (int i = 1; i <= GRID_SIZE; i++) {
            numbers.add(i);
        }
        Collections.shuffle(numbers, new SecureRandom());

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

        // 경과시간: 시작 버튼 기록 + 그럴듯한 클라이언트 값이면 클라이언트 값, 아니면 서버 값 (ElapsedTime 규칙)
        long elapsedMs = ElapsedTime.resolve(ctx, submission.get("clientElapsedMs"));

        // 5초 미만: 매크로 의심 (0점)
        if (elapsedMs < MIN_MILLISECONDS) {
            return 0;
        }

        return calculateScore(elapsedMs, wrong);
    }

    /**
     * 동점 비교: 4 * 경과초(무감점 구간 없이) + 10 * 오답. 1000점끼리는 더 빠른 사람이 위.
     * 완주하면 정답 터치는 정확히 25번이므로 오답 = 전체 터치 수 - 25.
     */
    @Override
    public Double tieBreakPenalty(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (score(ctx, submission) <= 0) return null;
        int wrong = ((List<?>) submission.get("taps")).size() - GRID_SIZE;
        long elapsedMs = ElapsedTime.resolve(ctx, submission.get("clientElapsedMs"));
        return PENALTY_PER_SEC * elapsedMs / 1000.0 + WRONG_TAP_PENALTY * wrong;
    }

    /**
     * 점수 = 1000 - (13초 이후 0.25초당 1점) - 10 * 오답. 0 미만은 0.
     * 13초까지 1000, 15초 992, 25초 952, 30초 932, 60초 812, 90초 692, 120초 572, 263초에 0. 항상 0..1000.
     */
    public static int calculateScore(long elapsedMs, int wrongTaps) {
        double overSec = Math.max(0, elapsedMs - FREE_TIME_MS) / 1000.0;
        double timeScore = 1000.0 - PENALTY_PER_SEC * overSec;
        double score = timeScore - WRONG_TAP_PENALTY * Math.max(0, wrongTaps);
        return (int) Math.max(0, Math.min(1000, Math.round(score)));
    }
}
