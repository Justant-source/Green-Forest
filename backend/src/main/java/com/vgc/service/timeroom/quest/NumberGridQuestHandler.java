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
 * 점수: 경과 시간 기반 (10초 이하 1000, 60초 이상 0, 선형 감소)
 */
@Component
public class NumberGridQuestHandler implements TimeRoomQuestHandler {

    private static final int GRID_SIZE = 25; // 5x5
    private static final long MIN_MILLISECONDS = 5000; // 5초 미만은 의심 (매크로)
    private static final long PERFECT_TIME_MS = 10000; // 10초 이내 만점(사실상 도달 불가, 변별력 확보)
    private static final long TIMEOUT_MS = 60000; // 60초 이상은 0점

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

        // 5초 미만: 매크로 의심 (0점)
        if (elapsedMs < MIN_MILLISECONDS) {
            return 0;
        }

        // 10초 이내: 1000점
        if (elapsedMs <= PERFECT_TIME_MS) {
            return 1000;
        }

        // 10초~60초: 선형 감소
        if (elapsedMs < TIMEOUT_MS) {
            long elapsed = elapsedMs - PERFECT_TIME_MS;
            long remaining = TIMEOUT_MS - PERFECT_TIME_MS;
            int score = (int) (1000 * (remaining - elapsed) / remaining);
            return Math.max(0, score);
        }

        // 60초 이상: 0점
        return 0;
    }
}
