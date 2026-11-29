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
 * - start(): 8쌍 카드 배치(셔플된 심볼 ID 배열) 반환. 클라이언트는 _로 시작하는 정답 키는 받지 않음.
 * - score(): 뒤집은 횟수(moves)와 소요 시간으로 판정. 불가능한 값(moves<16, 비정상적으로 짧은 시간)은 0점 처리.
 */
@Component
public class MemoryCardsQuestHandler implements TimeRoomQuestHandler {

    private static final String[] SYMBOLS = {"🌳", "🌲", "🌴", "🌵", "🌾", "🎄", "🌱", "🍀"};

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
        long elapsedMs = java.time.temporal.ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());

        // 클라이언트가 보낸 moves/matchedPairs 는 신뢰하지 않고, 카드 클릭 순서(flips)를 서버 배치로 재생해 판정한다.
        List<Integer> flips = extractIntList(submission == null ? null : submission.get("flips"));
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

        // 8쌍을 모두 맞히는 최소 시도는 8번, 사람이 8쌍을 3초 안에 끝내기는 불가능하다.
        if (moves < 8 || elapsedMs < 3000) {
            return 0;
        }

        // 시도 점수: 8 → 1000, 이후 시도당 -40, 최저 100
        int movesScore = Math.max(100, 1000 - (moves - 8) * 40);
        int timeScore = calculateTimeScore(elapsedMs / 1000);
        int score = (int) (movesScore * 0.6 + timeScore * 0.4);
        return Math.max(0, Math.min(1000, score));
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

    private int calculateTimeScore(long elapsedSeconds) {
        // 30초 최적, 300초 이상 100점
        if (elapsedSeconds <= 30) {
            return 1000;
        } else if (elapsedSeconds >= 300) {
            return 100;
        } else {
            // 30~300초 범위에서 선형 감소
            long range = 300 - 30;
            long excess = elapsedSeconds - 30;
            int score = (int) (1000 - (excess * 900 / range));
            return Math.max(100, score);
        }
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
