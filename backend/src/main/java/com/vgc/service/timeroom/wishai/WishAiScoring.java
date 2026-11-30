package com.vgc.service.timeroom.wishai;

import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;

import java.util.List;

/**
 * 덕담 AI 채점 점수 계산. 합산은 서버가 하고, LLM은 항목별 단계(0~3)만 판정한다.
 * - 덕담 1개 = 기본 150 + 가산 0~50
 * - 항목별 단계 점수: episode 0/7/14/20, specific 0/5/10/15, impact 0/3/7/10, tailoredWish 0/2/3/5
 * - 퀘스트 GOOD_WORDS 점수 = Σ 보낸 덕담 points + 받은 덕담 가산(Σ 받은 덕담 points / 20, 반올림). 상한 없음(1000 초과 허용)
 */
public final class WishAiScoring {

    /** 덕담 1개 기본 점수 */
    public static final int BASE = 150;
    /** 덕담 1개 가산 상한 */
    public static final int MAX_BONUS = 50;
    /** 받은 덕담 가산 = 받은 덕담 points 의 1/20 (150점 덕담 → 7.5점) */
    public static final int RECEIVED_DIVISOR = 20;

    public static final int W_EPISODE = 20;
    public static final int W_SPECIFIC = 15;
    public static final int W_IMPACT = 10;
    public static final int W_WISH = 5;

    /** 단계(0~3)별 점수. 마지막 값이 항목 최대 가중치와 같다. */
    static final int[] EPISODE_POINTS = {0, 7, 14, W_EPISODE};
    static final int[] SPECIFIC_POINTS = {0, 5, 10, W_SPECIFIC};
    static final int[] IMPACT_POINTS = {0, 3, 7, W_IMPACT};
    static final int[] WISH_POINTS = {0, 2, 3, W_WISH};

    private WishAiScoring() {}

    /**
     * 판정 결과로 가산 계산. 게이트 위반 또는 중복이면 0.
     * 항목 가중치 합은 최대 50 이다.
     */
    public static int bonusOf(WishAiVerdict v) {
        if (v == null) {
            return 0;
        }
        if (v.gateViolation() || v.duplicate()) {
            return 0;
        }
        return episodePoints(v) + specificPoints(v) + impactPoints(v) + wishPoints(v);
    }

    public static int episodePoints(WishAiVerdict v) {
        return pointsAt(EPISODE_POINTS, v.episode());
    }

    public static int specificPoints(WishAiVerdict v) {
        return pointsAt(SPECIFIC_POINTS, v.specific());
    }

    public static int impactPoints(WishAiVerdict v) {
        return pointsAt(IMPACT_POINTS, v.impact());
    }

    public static int wishPoints(WishAiVerdict v) {
        return pointsAt(WISH_POINTS, v.tailoredWish());
    }

    /**
     * 유효 가산. 관리자 수동 값(override)이 있으면 그 값, 아니면 DONE 상태의 aiBonus, 그 외 0.
     */
    public static int effectiveBonus(TimeRoomWish w) {
        Integer override = w.getAiOverrideBonus();
        if (override != null) {
            return override;
        }
        if (w.getAiStatus() == WishAiStatus.DONE && w.getAiBonus() != null) {
            return w.getAiBonus();
        }
        return 0;
    }

    /** 덕담 1개 점수 = 기본 + 유효 가산 */
    public static int pointsOf(TimeRoomWish w) {
        return BASE + effectiveBonus(w);
    }

    /** Σ 덕담별 points. 덕담이 없으면 0. */
    public static int sentPoints(List<TimeRoomWish> sent) {
        if (sent == null) {
            return 0;
        }
        long sum = 0;
        for (TimeRoomWish w : sent) {
            sum += pointsOf(w);
        }
        return (int) sum;
    }

    /** 받은 덕담 가산 = round(Σ 받은 덕담 points / 20). 소수 .5 는 올림. */
    public static int receivedBonus(List<TimeRoomWish> received) {
        if (received == null || received.isEmpty()) {
            return 0;
        }
        long sum = sentPoints(received);
        return (int) ((sum * 2 + RECEIVED_DIVISOR) / (RECEIVED_DIVISOR * 2));
    }

    /** 퀘스트 GOOD_WORDS 점수 = 보낸 덕담 points 합 + 받은 덕담 가산. 상한 없음. */
    public static int questScore(List<TimeRoomWish> sent, List<TimeRoomWish> received) {
        return sentPoints(sent) + receivedBonus(received);
    }

    private static int pointsAt(int[] table, WishAiVerdict.Criterion c) {
        return c == null ? 0 : table[c.level()];
    }
}
