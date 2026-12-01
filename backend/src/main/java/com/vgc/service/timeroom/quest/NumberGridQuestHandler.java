package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * - 클라이언트는 모든 터치(틀린 것 포함)를 칸 번호(cells: 0..24, 화면 배치 위치)로 순서대로 보내고,
 *   서버가 저장된 배치(layout)로 칸 번호를 숫자로 바꿔 재생해 잘못 누른 횟수를 센다(2026-12-01: 이전에는 숫자 자체를 받아 배치를 검증하지 않았다).
 * - tapTimes(터치마다 게임 시작 기준 클라이언트 ms)로 물리적으로 불가능한 속도를 걸러 0점 + 감사 기록에 flag 를 남긴다.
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

    // 물리적으로 불가능한 터치 속도(매크로/봇) 기준. 사람의 슐테 테이블 터치 간격은 보통 300ms 이상이다.
    // 아래 중 하나라도 걸리면 0점이고 감사 기록(canonicalSubmission)에 flag 가 남는다. 임계값을 바꾸면 테스트도 같이 바꾼다.
    static final long MIN_MEDIAN_TAP_GAP_MS = 80;   // 터치 간격 중앙값이 이보다 짧으면 불가능
    static final long MIN_FULL_RUN_MS = 2500;       // 연속 25번 터치가 이 시간보다 짧게 끝나면 불가능
    static final String FLAG_IMPOSSIBLE_TIMING = "IMPOSSIBLE_TAP_TIMING";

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
        // 이 표시가 있는 시도는 칸 번호(cells)+tapTimes 계약으로만 제출받는다. 표시 없는 과거 시도만 예전 taps(숫자) 허용.
        payload.put("_cellTaps", Boolean.TRUE);

        return payload;
    }

    @Override
    public int score(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        List<Integer> numbers = tappedNumbers(ctx, submission);
        if (numbers == null || numbers.size() < GRID_SIZE || numbers.size() > MAX_TAP_LOG) {
            return 0;
        }
        if (usesCellContract(ctx, submission) && timingFlag(submission, numbers.size()) != null) {
            return 0;
        }

        // 터치 기록 재생: 다음 정답 숫자와 같으면 전진, 아니면 오답
        int expected = 1;
        int wrong = 0;
        for (int v : numbers) {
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
        int wrong = tappedNumbers(ctx, submission).size() - GRID_SIZE;
        long elapsedMs = ElapsedTime.resolve(ctx, submission.get("clientElapsedMs"));
        return PENALTY_PER_SEC * elapsedMs / 1000.0 + WRONG_TAP_PENALTY * wrong;
    }

    /** 감사 기록용: 서버가 칸 번호를 숫자로 바꾼 taps 를 넣고(입력 로그 검토가 읽는다), 불가능한 속도면 flag 를 남긴다. */
    @Override
    public Map<String, Object> canonicalSubmission(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (submission == null || !usesCellContract(ctx, submission)) {
            return submission;
        }
        Map<String, Object> out = new LinkedHashMap<>(submission);
        List<Integer> numbers = tappedNumbers(ctx, submission);
        if (numbers == null) {
            out.remove("taps");
            out.put("flag", "INVALID_CELLS");
            return out;
        }
        out.put("taps", numbers);
        String flag = timingFlag(submission, numbers.size());
        if (flag != null) {
            out.put("flag", flag);
        }
        return out;
    }

    @Override
    public boolean isLegacyPayload(Map<String, Object> payload) {
        return payload != null && !payload.containsKey("_cellTaps");
    }

    /** 새 계약(칸 번호) 대상인지: 제출에 cells 가 있거나, 시도가 새 계약으로 발급된 경우(_cellTaps). */
    private static boolean usesCellContract(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (submission != null && submission.containsKey("cells")) return true;
        return ctx.startPayload() != null && Boolean.TRUE.equals(ctx.startPayload().get("_cellTaps"));
    }

    /**
     * 터치한 숫자 순서. 새 계약이면 cells(칸 번호 0..24)를 저장된 layout 으로 숫자로 바꾼다.
     * 잘못된 형식이면 null. 새 계약이 아닌 과거 시도는 예전 taps(숫자)를 그대로 쓴다.
     */
    private static List<Integer> tappedNumbers(TimeRoomAttemptContext ctx, Map<String, Object> submission) {
        if (submission == null) return null;
        if (!usesCellContract(ctx, submission)) {
            return intList(submission.get("taps"), 1, GRID_SIZE);
        }
        List<Integer> cells = intList(submission.get("cells"), 0, GRID_SIZE - 1);
        List<Integer> layout = ctx.startPayload() == null ? null : intList(ctx.startPayload().get("layout"), 1, GRID_SIZE);
        if (cells == null || layout == null || layout.size() != GRID_SIZE) return null;
        List<Integer> out = new ArrayList<>(cells.size());
        for (int c : cells) out.add(layout.get(c));
        return out;
    }

    /** 불가능한 터치 속도면 flag 문자열, 정상이면 null. tapTimes 가 없거나 형식이 틀려도 flag(새 계약은 필수). */
    private static String timingFlag(Map<String, Object> submission, int tapCount) {
        List<Long> t = longList(submission == null ? null : submission.get("tapTimes"));
        if (t == null || t.size() != tapCount) return FLAG_IMPOSSIBLE_TIMING;
        return impossibleTiming(t) ? FLAG_IMPOSSIBLE_TIMING : null;
    }

    /** 터치 시각(ms, 비감소)이 사람이 낼 수 없는 속도인가. */
    static boolean impossibleTiming(List<Long> t) {
        int n = t.size();
        if (n < 2) return true;
        long[] gaps = new long[n - 1];
        for (int i = 1; i < n; i++) {
            long g = t.get(i) - t.get(i - 1);
            if (g < 0 || t.get(i - 1) < 0) return true; // 시각이 거꾸로 가거나 음수
            gaps[i - 1] = g;
        }
        long[] sorted = gaps.clone();
        Arrays.sort(sorted);
        long median = sorted.length % 2 == 1
            ? sorted[sorted.length / 2]
            : (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2;
        if (median < MIN_MEDIAN_TAP_GAP_MS) return true;
        for (int i = 0; i + GRID_SIZE - 1 < n; i++) {
            if (t.get(i + GRID_SIZE - 1) - t.get(i) < MIN_FULL_RUN_MS) return true;
        }
        return false;
    }

    private static List<Integer> intList(Object value, int min, int max) {
        if (!(value instanceof List<?> raw)) return null;
        List<Integer> out = new ArrayList<>(raw.size());
        for (Object o : raw) {
            if (!(o instanceof Number n)) return null;
            int v = n.intValue();
            if (v < min || v > max) return null;
            out.add(v);
        }
        return out;
    }

    private static List<Long> longList(Object value) {
        if (!(value instanceof List<?> raw)) return null;
        List<Long> out = new ArrayList<>(raw.size());
        for (Object o : raw) {
            if (!(o instanceof Number n)) return null;
            out.add(n.longValue());
        }
        return out;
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
