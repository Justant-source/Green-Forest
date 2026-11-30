package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomQuestHandler;
import com.vgc.service.timeroom.TimeRoomAttemptContext;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * 기억의 조각: 4x4 카드 짝맞추기
 *
 * 점수 = 1000 - 10 * max(0, 시도횟수 - 8) - 2 * max(0, 경과초 - 15), 0..1000 범위.
 * - 시도(moves) = 카드 2장을 뒤집은 횟수. 8회가 최소(완벽)이며 초과분부터 회당 10점 감점.
 * - 시간은 15초까지 감점 없음, 이후 0.5초마다 1점(1초당 2점) 감점(밀리초 단위 연속 계산).
 * - 예: 12회·30초 = 930, 20회·60초 = 780, 40회·120초 = 480.
 *
 * start(): 8쌍 카드 배치(셔플된 심볼 ID 배열) 반환. 클라이언트는 _로 시작하는 정답 키는 받지 않음.
 * score(): 뒤집은 순서(flips)를 서버 배치로 재생해 시도횟수를 판정한다.
 *   경과시간은 ElapsedTime 규칙: 서버가 시작 버튼(/begin)을 기록했고 clientElapsedMs 가 그럴듯하면 클라이언트 값,
 *   그 외에는 서버 startedAt ~ submittedAt 을 사용한다. 비정상 클라이언트 값으로 0점 처리하지 않는다.
 */
@Component
public class MemoryCardsQuestHandler implements TimeRoomQuestHandler {

    private static final String[] SYMBOLS = {"🌳", "🌲", "🌴", "🌵", "🌾", "🎄", "🌱", "🍀"};
    private static final long MIN_ELAPSED_MS = 3000;
    private static final int MIN_MOVES = 8;
    private static final int MOVE_PENALTY = 10;
    private static final long FREE_TIME_MS = 15000;
    private static final double TIME_PENALTY_PER_SEC = 2.0; // 0.5초에 1점

    @Override
    public String key() {
        return "MEMORY_CARDS";
    }

    @Override
    public String title() {
        return "기억의 조각";
    }

    @Override
    public String description() {
        return "4x4 카드의 짝을 맞춰보세요. 적은 시도와 빠른 시간으로 높은 점수를 얻습니다.";
    }

    @Override
    public String type() {
        return "MINIGAME";
    }

    @Override
    public Map<String, Object> start(TimeRoomAttemptContext ctx) {
        // 8개 심볼, 각 2개씩 = 16개 카드
        List<Integer> shuffled = new ArrayList<>();
        for (int i = 0; i < SYMBOLS.length; i++) {
            shuffled.add(i);
            shuffled.add(i);
        }
        Collections.shuffle(shuffled, new Random());

        Map<String, Object> payload = new HashMap<>();
        // 클라이언트용: 심볼 배치 (0-15 인덱스)
        payload.put("cardLayout", shuffled);

        // 서버용(클라이언트 미수신): 정답 검증용
        payload.put("_shuffledSymbols", shuffled);

        return payload;
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        // 클라이언트가 보낸 flips 추출
        List<Integer> flips = extractIntList(submission == null ? null : submission.get("flips"));
        Object clientElapsedObj = submission == null ? null : submission.get("clientElapsedMs");

        Object layoutObj = ctx.startPayload() == null ? null : ctx.startPayload().get("_shuffledSymbols");
        if (flips == null || !(layoutObj instanceof List<?> layoutRaw) || layoutRaw.size() != 16) {
            return 0;
        }
        List<Integer> layout = new ArrayList<>();
        for (Object o : layoutRaw) {
            Integer v = extractInt(o);
            if (v == null) return 0;
            layout.add(v);
        }
        if (flips.size() % 2 != 0 || flips.size() < 16 || flips.size() > 200) {
            return 0;
        }

        boolean[] matched = new boolean[16];
        int pairs = 0;
        int moves = flips.size() / 2;
        int mistakes = moves - MIN_MOVES; // 8회 초과분
        for (int i = 0; i < flips.size(); i += 2) {
            int x = flips.get(i);
            int y = flips.get(i + 1);
            if (x < 0 || x > 15 || y < 0 || y > 15 || x == y || matched[x] || matched[y]) {
                return 0;
            }
            if (layout.get(x).equals(layout.get(y))) {
                matched[x] = true;
                matched[y] = true;
                pairs++;
            }
        }
        if (pairs != 8) {
            return 0;
        }

        // 경과시간: 시작 버튼 기록 + 그럴듯한 클라이언트 값이면 클라이언트 값, 아니면 서버 값 (ElapsedTime 규칙).
        // implausible 한 클라이언트 값은 0점이 아니라 서버 값으로 대체한다(느린 네트워크 보호).
        long usedMs = ElapsedTime.resolve(ctx, clientElapsedObj);

        // 최소 시간 검증 (실제로 사용된 경과시간 기준)
        if (usedMs < MIN_ELAPSED_MS) {
            return 0;
        }

        // 점수 계산: mistakes와 time 기반 steep falloff
        return calculateScore(mistakes, usedMs);
    }

    /** 동점 비교: 10 * 초과 시도 + 2 * 경과초(무감점 구간 없이). 같은 점수끼리는 더 적게·빨리 맞춘 사람이 위. */
    @Override
    public Double tieBreakPenalty(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (score(ctx, submission) <= 0) return null;
        int mistakes = ((List<?>) submission.get("flips")).size() / 2 - MIN_MOVES;
        long usedMs = ElapsedTime.resolve(ctx, submission.get("clientElapsedMs"));
        return MOVE_PENALTY * Math.max(0, mistakes) + TIME_PENALTY_PER_SEC * usedMs / 1000.0;
    }

    /** 점수 = 1000 - 10*max(0, 시도-8) - 2*max(0, 경과초-15). mistakes = 시도 - 8 (초과 시도 수). */
    public static int calculateScore(int mistakes, long elapsedMs) {
        double score = 1000.0 - MOVE_PENALTY * Math.max(0, mistakes)
            - TIME_PENALTY_PER_SEC * Math.max(0, elapsedMs - FREE_TIME_MS) / 1000.0;
        return (int) Math.round(Math.max(0, Math.min(1000, score)));
    }

    private List<Integer> extractIntList(Object value) {
        if (!(value instanceof List<?> list)) return null;
        List<Integer> out = new ArrayList<>();
        for (Object o : list) {
            Integer v = extractInt(o);
            if (v == null) return null;
            out.add(v);
        }
        return out;
    }

    private Integer extractInt(Object value) {
        if (value instanceof Integer) {
            return (Integer) value;
        } else if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        return null;
    }
}
