package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 시간의 열쇠 (KEY_SEQUENCE) 핸들러.
 * - 사이먼 게임 (Simon Says): 색 버튼 순서 기억
 * - 초기 1개, 그 다음 2개, ... 최대 20개
 * - 점수: 도달 단계 × 50 (0~1000)
 * - 최소 경과시간으로 매크로 방어
 */
@Component
public class KeySequenceQuestHandler implements TimeRoomQuestHandler {

    private static final int MAX_SEQUENCE_LENGTH = 20;
    private static final int NUM_BUTTONS = 4; // 0~3 색상
    private static final int SCORE_PER_LEVEL = 50; // 단계당 50점
    private static final long MIN_MILLISECONDS_PER_LEVEL = 500; // 단계당 최소 500ms 경과 필요 (매크로 방어)

    @Override
    public String key() {
        return "KEY_SEQUENCE";
    }

    @Override
    public String title() {
        return "시간의 열쇠";
    }

    @Override
    public String description() {
        return "점점 길어지는 색상 버튼 순서를 기억해서 따라해보세요!";
    }

    @Override
    public String type() {
        return "MINIGAME";
    }

    @Override
    public Map<String, Object> start(TimeRoomAttemptContext ctx) {
        // seed는 eventId + userId + attemptNo 조합으로 결정성 보장
        long seed = ctx.eventId() * 1000000L + ctx.userId() * 1000L + ctx.attemptNo();
        Random random = new Random(seed);

        // 최대 길이의 순서 미리 생성
        List<Integer> sequence = new ArrayList<>();
        for (int i = 0; i < MAX_SEQUENCE_LENGTH; i++) {
            sequence.add(random.nextInt(NUM_BUTTONS));
        }

        Map<String, Object> payload = new HashMap<>();
        // 클라이언트에도 전달 (클라이언트가 볼 수 있어도 서버가 inputs를 검증하므로 무방)
        payload.put("numButtons", NUM_BUTTONS);
        payload.put("maxLevels", MAX_SEQUENCE_LENGTH);
        payload.put("sequence", sequence);

        // 서버 측에서도 보유할 전체 순서 (검증용)
        payload.put("_sequence", sequence);

        return payload;
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        // 클라이언트가 보낸 입력 (사용자가 클릭한 버튼들)
        @SuppressWarnings("unchecked")
        List<Integer> userInputs = (List<Integer>) submission.get("inputs");
        if (userInputs == null || userInputs.isEmpty()) {
            return 0;
        }

        // 서버에 저장된 정답 순서
        @SuppressWarnings("unchecked")
        List<Integer> correctSequence = (List<Integer>) ctx.startPayload().get("_sequence");
        if (correctSequence == null || correctSequence.isEmpty()) {
            return 0;
        }

        // 경과 시간 검증 (매크로 방어)
        long elapsedMs = ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());
        long expectedMinMs = userInputs.size() * MIN_MILLISECONDS_PER_LEVEL;
        if (elapsedMs < expectedMinMs) {
            // 시간이 너무 짧으면 의심스러운 입력 → 점수 반으로 감소
            return Math.max(0, (userInputs.size() - 1) * SCORE_PER_LEVEL / 2);
        }

        // 도달한 단계 계산: 처음부터 맞게 맞춘 개수
        int reachedLevel = 0;
        for (int i = 0; i < userInputs.size() && i < correctSequence.size(); i++) {
            if (userInputs.get(i).equals(correctSequence.get(i))) {
                reachedLevel = i + 1; // 1부터 시작
            } else {
                break; // 틀린 순간 멈춤
            }
        }

        int score = reachedLevel * SCORE_PER_LEVEL;
        return Math.min(1000, score); // 최대 1000점
    }
}
