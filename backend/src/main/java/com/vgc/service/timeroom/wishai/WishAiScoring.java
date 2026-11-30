package com.vgc.service.timeroom.wishai;

import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;

import java.util.List;

/**
 * 덕담 AI 채점 점수 계산. 합산은 서버가 하고, LLM은 항목별 pass/fail 만 판정한다.
 * - 덕담 1개 = 기본 150 + 가산 0~50
 * - 퀘스트 GOOD_WORDS 점수 = min(1000, Σ 덕담별 points)
 */
public final class WishAiScoring {

    /** 덕담 1개 기본 점수 */
    public static final int BASE = 150;
    /** 덕담 1개 가산 상한 */
    public static final int MAX_BONUS = 50;
    /** 퀘스트 점수 상한 */
    public static final int QUEST_CAP = 1000;

    public static final int W_EPISODE = 20;
    public static final int W_SPECIFIC = 15;
    public static final int W_IMPACT = 10;
    public static final int W_WISH = 5;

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
        int bonus = 0;
        bonus += passed(v.episode()) ? W_EPISODE : 0;
        bonus += passed(v.specific()) ? W_SPECIFIC : 0;
        bonus += passed(v.impact()) ? W_IMPACT : 0;
        bonus += passed(v.tailoredWish()) ? W_WISH : 0;
        return bonus;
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

    /** 퀘스트 GOOD_WORDS 점수 = min(1000, Σ 덕담별 points). 덕담이 없으면 0. */
    public static int questScore(List<TimeRoomWish> wishes) {
        if (wishes == null || wishes.isEmpty()) {
            return 0;
        }
        long sum = 0;
        for (TimeRoomWish w : wishes) {
            sum += pointsOf(w);
        }
        return (int) Math.min(QUEST_CAP, sum);
    }

    private static boolean passed(WishAiVerdict.Criterion c) {
        return c != null && c.pass();
    }
}
