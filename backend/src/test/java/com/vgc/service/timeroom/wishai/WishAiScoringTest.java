package com.vgc.service.timeroom.wishai;

import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 덕담 AI 채점 점수 규칙: 기본 150 + 가산 0~50, 퀘스트 상한 1000. */
class WishAiScoringTest {

    private static WishAiVerdict.Criterion pass() { return new WishAiVerdict.Criterion(true, "근거"); }
    private static WishAiVerdict.Criterion fail() { return new WishAiVerdict.Criterion(false, ""); }

    private static WishAiVerdict verdict(boolean gate, boolean dup,
                                         WishAiVerdict.Criterion e, WishAiVerdict.Criterion s,
                                         WishAiVerdict.Criterion i, WishAiVerdict.Criterion w) {
        return new WishAiVerdict(gate, "", dup, "", e, s, i, w, "");
    }

    private static TimeRoomWish wish(WishAiStatus status, Integer aiBonus, Integer override) {
        TimeRoomWish w = new TimeRoomWish();
        w.setAiStatus(status);
        w.setAiBonus(aiBonus);
        w.setAiOverrideBonus(override);
        return w;
    }

    @Test
    void allPass_gives_fifty() {
        assertEquals(50, WishAiScoring.bonusOf(verdict(false, false, pass(), pass(), pass(), pass())));
    }

    @Test
    void weights_sumPerPassedItem() {
        assertEquals(20, WishAiScoring.bonusOf(verdict(false, false, pass(), fail(), fail(), fail())));
        assertEquals(15 + 5, WishAiScoring.bonusOf(verdict(false, false, fail(), pass(), fail(), pass())));
        assertEquals(10, WishAiScoring.bonusOf(verdict(false, false, fail(), fail(), pass(), fail())));
    }

    @Test
    void gateViolation_zeroesBonusEvenIfItemsPass() {
        assertEquals(0, WishAiScoring.bonusOf(verdict(true, false, pass(), pass(), pass(), pass())));
    }

    @Test
    void duplicate_zeroesBonusEvenIfItemsPass() {
        assertEquals(0, WishAiScoring.bonusOf(verdict(false, true, pass(), pass(), pass(), pass())));
    }

    @Test
    void nullVerdict_isZero() {
        assertEquals(0, WishAiScoring.bonusOf(null));
    }

    @Test
    void effectiveBonus_doneUsesAiBonus() {
        assertEquals(35, WishAiScoring.effectiveBonus(wish(WishAiStatus.DONE, 35, null)));
        assertEquals(185, WishAiScoring.pointsOf(wish(WishAiStatus.DONE, 35, null)));
    }

    @Test
    void effectiveBonus_pendingGradingFailedAndLegacyAreZero() {
        assertEquals(0, WishAiScoring.effectiveBonus(wish(WishAiStatus.PENDING, 35, null)));
        assertEquals(0, WishAiScoring.effectiveBonus(wish(WishAiStatus.GRADING, 35, null)));
        assertEquals(0, WishAiScoring.effectiveBonus(wish(WishAiStatus.FAILED, 35, null)));
        assertEquals(0, WishAiScoring.effectiveBonus(wish(null, null, null)));
        assertEquals(150, WishAiScoring.pointsOf(wish(null, null, null)));
    }

    @Test
    void effectiveBonus_overrideWinsOverAiAndStatus() {
        assertEquals(50, WishAiScoring.effectiveBonus(wish(WishAiStatus.DONE, 10, 50)));
        assertEquals(0, WishAiScoring.effectiveBonus(wish(WishAiStatus.PENDING, null, 0)));
        assertEquals(200, WishAiScoring.pointsOf(wish(WishAiStatus.FAILED, null, 50)));
    }

    @Test
    void questScore_sumsPointsOfWishes() {
        List<TimeRoomWish> wishes = List.of(
                wish(WishAiStatus.DONE, 50, null),   // 200
                wish(WishAiStatus.PENDING, null, null), // 150
                wish(WishAiStatus.DONE, 0, null));   // 150
        assertEquals(500, WishAiScoring.questScore(wishes));
    }

    @Test
    void questScore_fiveMaxWishes_reachesCap() {
        List<TimeRoomWish> wishes = List.of(
                wish(WishAiStatus.DONE, 50, null), wish(WishAiStatus.DONE, 50, null),
                wish(WishAiStatus.DONE, 50, null), wish(WishAiStatus.DONE, 50, null),
                wish(WishAiStatus.DONE, 50, null));
        assertEquals(1000, WishAiScoring.questScore(wishes));
    }

    @Test
    void questScore_capAtThousand() {
        List<TimeRoomWish> wishes = List.of(
                wish(null, null, 50), wish(null, null, 50), wish(null, null, 50),
                wish(null, null, 50), wish(null, null, 50), wish(null, null, 50));
        assertEquals(1000, WishAiScoring.questScore(wishes));
    }

    @Test
    void questScore_emptyOrNull_isZero() {
        assertEquals(0, WishAiScoring.questScore(List.of()));
        assertEquals(0, WishAiScoring.questScore(null));
    }
}
