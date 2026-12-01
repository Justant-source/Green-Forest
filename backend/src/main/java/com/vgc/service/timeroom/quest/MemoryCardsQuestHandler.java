package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomQuestHandler;
import com.vgc.service.timeroom.TimeRoomAttemptContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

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
 * start(): 8쌍 카드 배치(셔플된 심볼 ID 배열)는 서버에만 둔다(_shuffledSymbols). 클라이언트에는 카드 수(cardCount)와
 *   eventId 만 내려가고 배치는 내려가지 않는다(2026-12-01: 이전에는 cardLayout 으로 정답이 그대로 노출됐다).
 * flip(): 카드를 누를 때마다 POST .../flip {index, seq} 로 서버가 그 카드의 심볼을 알려 주고, 뒤집은 순서와
 *   서버 시각을 _flips([[index, serverEpochMs], ...])에 기록한다. 점수는 이 서버 기록으로만 계산한다.
 * score(): 서버가 기록한 뒤집기 순서를 서버 배치로 재생해 시도횟수를 판정한다. 경과시간은 begin 시각 ~ 마지막 뒤집기의
 *   서버 시각이며 클라이언트가 보낸 flips/clientElapsedMs 는 쓰지 않는다.
 *   (_flips 가 없는 과거 시도만 예전 방식 — 제출 flips + ElapsedTime 규칙 — 으로 채점한다.)
 */
@Component
public class MemoryCardsQuestHandler implements TimeRoomQuestHandler {

    private static final String[] SYMBOLS = {"🌳", "🌲", "🌴", "🌵", "🌾", "🎄", "🌱", "🍀"};
    private static final long MIN_ELAPSED_MS = 3000;
    public static final int CARD_COUNT = 16;
    public static final int MAX_FLIPS = 200; // 뒤집기 기록 상한(= 100회 시도)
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
        Collections.shuffle(shuffled, new java.security.SecureRandom());

        Map<String, Object> payload = new HashMap<>();
        // 클라이언트용: 카드 수와 flip API 경로용 eventId 만. 배치는 주지 않는다(카드를 뒤집을 때마다 서버가 알려 준다).
        payload.put("cardCount", CARD_COUNT);
        payload.put("eventId", ctx.eventId());

        // 서버용(클라이언트 미수신): 정답 배치 + 뒤집기 기록 [[index, serverEpochMs], ...]
        payload.put("_shuffledSymbols", shuffled);
        payload.put("_flips", new ArrayList<>());

        return payload;
    }

    @Override
    public boolean isLegacyPayload(Map<String, Object> payload) {
        return payload != null && !payload.containsKey("_flips");
    }

    /** flip 결과. matched 는 짝의 두 번째 카드일 때만 true/false, 첫 번째 카드면 null. */
    public record FlipResult(int index, int symbol, int seq, Boolean matched) {}

    /**
     * 카드 1장 뒤집기. payload(저장된 start payload)의 _flips 에 [index, nowMs] 를 추가하고 심볼을 돌려준다.
     * 호출자(TimeRoomService)가 사용자 행 락 안에서 payload 를 읽고 다시 저장한다(같은 사용자의 flip/submit 직렬화).
     * seq = 클라이언트가 아는 지금까지의 뒤집기 수. seq == 기록 수 이면 새 뒤집기, seq == 기록 수 - 1 이고 같은 카드면
     * (응답 유실 후 재시도) 기록 없이 같은 응답을 다시 준다. 그 밖은 409.
     */
    public static FlipResult applyFlip(Map<String, Object> payload, int index, Integer seq, long nowMs) {
        List<Integer> layout = layoutOf(payload.get("_shuffledSymbols"));
        if (layout == null || !(payload.get("_flips") instanceof List<?> rawFlips)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이 시도는 카드 뒤집기를 지원하지 않아요.");
        }
        if (index < 0 || index >= CARD_COUNT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "카드 번호가 올바르지 않아요.");
        }
        List<Integer> flat = flatIndices(rawFlips);
        if (flat == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "뒤집기 기록이 손상됐어요.");
        }
        int n = flat.size();

        // 응답 유실 후 같은 요청 재시도: 기록하지 않고 같은 응답
        if (seq != null && n > 0 && seq == n - 1 && flat.get(n - 1) == index) {
            Boolean matched = (n % 2 == 0) ? layout.get(flat.get(n - 2)).equals(layout.get(index)) : null;
            return new FlipResult(index, layout.get(index), n - 1, matched);
        }
        if (seq != null && seq != n) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "카드 순서가 맞지 않아요. 화면을 새로고침해 주세요.");
        }
        if (n >= MAX_FLIPS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "더 이상 카드를 뒤집을 수 없어요.");
        }

        boolean[] matchedCards = new boolean[CARD_COUNT];
        Integer pending = null;
        for (int i = 0; i < n; i++) {
            int idx = flat.get(i);
            if (pending == null) {
                pending = idx;
            } else {
                if (layout.get(pending).equals(layout.get(idx))) {
                    matchedCards[pending] = true;
                    matchedCards[idx] = true;
                }
                pending = null;
            }
        }
        if (matchedCards[index]) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 맞춘 카드예요.");
        }
        if (pending != null && pending == index) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 뒤집은 카드예요.");
        }

        Boolean matched = pending == null ? null : layout.get(pending).equals(layout.get(index));
        List<Object> next = new ArrayList<>(rawFlips);
        next.add(new ArrayList<>(List.of(index, nowMs)));
        payload.put("_flips", next);
        return new FlipResult(index, layout.get(index), n, matched);
    }

    /** 제출 감사 기록용: 클라이언트가 보낸 flips 대신 서버가 기록한 뒤집기 순서를 넣는다(기록 없는 과거 시도는 그대로). */
    @Override
    public Map<String, Object> canonicalSubmission(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (ctx.startPayload() == null || !(ctx.startPayload().get("_flips") instanceof List<?> raw)) {
            return submission;
        }
        List<Integer> flat = flatIndices(raw);
        Map<String, Object> out = new LinkedHashMap<>(submission == null ? Map.of() : submission);
        out.put("flips", flat == null ? new ArrayList<Integer>() : flat);
        out.put("flipsServerRecorded", true);
        return out;
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        List<Integer> flips = flipsOf(ctx, submission);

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

        // 경과시간: 서버 기록(begin ~ 마지막 뒤집기). 기록 없는 과거 시도만 ElapsedTime 규칙.
        long usedMs = usedMs(ctx, submission);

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
        int mistakes = flipsOf(ctx, submission).size() / 2 - MIN_MOVES;
        long usedMs = usedMs(ctx, submission);
        return MOVE_PENALTY * Math.max(0, mistakes) + TIME_PENALTY_PER_SEC * usedMs / 1000.0;
    }

    /** 점수 = 1000 - 10*max(0, 시도-8) - 2*max(0, 경과초-15). mistakes = 시도 - 8 (초과 시도 수). */
    public static int calculateScore(int mistakes, long elapsedMs) {
        double score = 1000.0 - MOVE_PENALTY * Math.max(0, mistakes)
            - TIME_PENALTY_PER_SEC * Math.max(0, elapsedMs - FREE_TIME_MS) / 1000.0;
        return (int) Math.round(Math.max(0, Math.min(1000, score)));
    }

    /** 채점에 쓸 뒤집기 순서(평탄화). 서버 기록(_flips)이 있으면 그것만, 없으면(과거 시도) 제출 flips. 해석 불가면 null. */
    private List<Integer> flipsOf(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (ctx.startPayload() != null && ctx.startPayload().get("_flips") instanceof List<?> raw) {
            return flatIndices(raw);
        }
        return extractIntList(submission == null ? null : submission.get("flips"));
    }

    /** 사용 경과시간(ms). 서버 기록이 있으면 begin ~ 마지막 뒤집기의 서버 시각 차, 없으면 ElapsedTime 규칙. */
    private long usedMs(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (ctx.startPayload() != null && ctx.startPayload().get("_flips") instanceof List<?> raw && !raw.isEmpty()
                && raw.get(raw.size() - 1) instanceof List<?> last && last.size() == 2 && last.get(1) instanceof Number t) {
            long startMs = com.vgc.util.AppTime.toEpochMs(ctx.startedAt());
            return t.longValue() - startMs;
        }
        return ElapsedTime.resolve(ctx, submission == null ? null : submission.get("clientElapsedMs"));
    }

    /** [[index, ms], ...] -> [index, ...]. 형식이 틀리면 null. */
    private static List<Integer> flatIndices(List<?> rawFlips) {
        List<Integer> out = new ArrayList<>(rawFlips.size());
        for (Object o : rawFlips) {
            if (!(o instanceof List<?> pair) || pair.size() != 2 || !(pair.get(0) instanceof Number n)) return null;
            out.add(n.intValue());
        }
        return out;
    }

    private static List<Integer> layoutOf(Object o) {
        if (!(o instanceof List<?> raw) || raw.size() != CARD_COUNT) return null;
        List<Integer> out = new ArrayList<>(CARD_COUNT);
        for (Object e : raw) {
            if (!(e instanceof Number n)) return null;
            out.add(n.intValue());
        }
        return out;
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
