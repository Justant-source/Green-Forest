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
 * SCORING FORMULA:
 * - 최소 조건: 8쌍 완성, 3초 이상, clientElapsedMs 검증 (서버 기준 ±범위)
 * - 최고 점수 1000점: 0 mistakes (8 moves), ~20초
 * - 완만한 감소: mistakes와 time 패널티를 조합하여 steep falloff
 * - Formula: score = 1000 * (1 - mistakes_penalty)^1.5 * (1 - time_penalty)^1.5
 *   where mistakes_penalty = min(1.0, (mistakes / 15)^2)  // 15 mistakes = 1.0x
 *         time_penalty = min(1.0, ((elapsed - 20000) / 50000)^2)  // 70s = 1.0x
 * - 결과: casual(10 mistakes, 60s) ~= 300-400점, sloppy(>20, >80s) <150점
 *
 * start(): 8쌍 카드 배치(셔플된 심볼 ID 배열) 반환. 클라이언트는 _로 시작하는 정답 키는 받지 않음.
 * score(): 뒤집은 순서(flips)를 서버 배치로 재생, mistakes + elapsed time으로 판정.
 *         clientElapsedMs 플래그 및 범위 검증.
 */
@Component
public class MemoryCardsQuestHandler implements TimeRoomQuestHandler {

    private static final String[] SYMBOLS = {"🌳", "🌲", "🌴", "🌵", "🌾", "🎄", "🌱", "🍀"};
    private static final long MIN_ELAPSED_MS = 3000;
    private static final long PERFECT_TIME_MS = 20000; // 20초를 최고점 기준으로 삼음
    private static final long TIME_SPREAD_MS = 50000; // 70초(20+50)를 페널티 1.0으로 삼음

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
        long serverElapsedMs = java.time.temporal.ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());

        // 클라이언트가 보낸 flips 추출
        List<Integer> flips = extractIntList(submission == null ? null : submission.get("flips"));
        // 클라이언트 elapsed time (optional, 플래그 검증용)
        Long clientElapsedMs = extractLong(submission == null ? null : submission.get("clientElapsedMs"));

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
        int mistakes = moves - 8; // 8이 최소 필요 시도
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

        // 최소 시간 검증
        if (serverElapsedMs < MIN_ELAPSED_MS) {
            return 0;
        }

        // 클라이언트 elapsed time 범위 검증 (옵션)
        if (clientElapsedMs != null) {
            // 범위: serverElapsed - 3000 <= clientElapsed <= serverElapsed + 50
            if (clientElapsedMs < serverElapsedMs - 3000 || clientElapsedMs > serverElapsedMs + 50) {
                return 0;
            }
        }

        // 점수 계산: mistakes와 time 기반 steep falloff
        // 네트워크 지연 제외: 클라이언트 측정값이 그럴듯하면 그것을 사용
        long usedMs = clientElapsedMs != null ? clientElapsedMs : serverElapsedMs;
        return calculateScore(mistakes, usedMs);
    }

    /** 점수 = 1000 * exp(-(실수/9)^2) * exp(-(max(0, t-20s)/40s)^2). 실수 0 + 20초 이내 = 1000. */
    public static int calculateScore(int mistakes, long elapsedMs) {
        double m = Math.max(0, mistakes) / 9.0;
        double t = Math.max(0, elapsedMs - PERFECT_TIME_MS) / 40000.0;
        double score = 1000.0 * Math.exp(-(m * m)) * Math.exp(-(t * t));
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

    private Long extractLong(Object value) {
        if (value instanceof Long) {
            return (Long) value;
        } else if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        return null;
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
