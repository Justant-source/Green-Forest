package com.vgc.service.timeroom.wishai;

import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 덕담 AI 채점 점수 규칙: 기본 150 + 가산 0~50, 퀘스트 상한 1000. */
class WishAiScoringTest {

    private static WishAiVerdict.Criterion pass() { return lv(3); }
    private static WishAiVerdict.Criterion fail() { return lv(0); }
    private static WishAiVerdict.Criterion lv(int level) { return new WishAiVerdict.Criterion(level, level > 0 ? "근거" : ""); }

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
    void levels_followPointTables() {
        // episode 0/7/14/20, specific 0/5/10/15, impact 0/3/7/10, tailoredWish 0/2/3/5
        assertEquals(7 + 5 + 3 + 2, WishAiScoring.bonusOf(verdict(false, false, lv(1), lv(1), lv(1), lv(1))));
        assertEquals(14 + 10 + 7 + 3, WishAiScoring.bonusOf(verdict(false, false, lv(2), lv(2), lv(2), lv(2))));
        assertEquals(14 + 0 + 3 + 0, WishAiScoring.bonusOf(verdict(false, false, lv(2), lv(0), lv(1), lv(0))));
    }

    @Test
    void level_isClampedToZeroThree() {
        assertEquals(3, new WishAiVerdict.Criterion(9, "x").level());
        assertEquals(0, new WishAiVerdict.Criterion(-1, "").level());
        assertFalse(new WishAiVerdict.Criterion(0, "").pass());
        assertTrue(new WishAiVerdict.Criterion(1, "x").pass());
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
    void questScore_sumsSentPoints() {
        List<TimeRoomWish> sent = List.of(
                wish(WishAiStatus.DONE, 50, null),   // 200
                wish(WishAiStatus.PENDING, null, null), // 150
                wish(WishAiStatus.DONE, 0, null));   // 150
        assertEquals(500, WishAiScoring.questScore(sent, List.of()));
    }

    @Test
    void receivedBonus_isOneTwentiethRoundedHalfUp() {
        // 150 / 20 = 7.5 → 8
        assertEquals(8, WishAiScoring.receivedBonus(List.of(wish(null, null, null))));
        // 150 + 200 = 350 / 20 = 17.5 → 18
        assertEquals(18, WishAiScoring.receivedBonus(List.of(wish(null, null, null), wish(WishAiStatus.DONE, 50, null))));
        // 150 * 2 = 300 / 20 = 15
        assertEquals(15, WishAiScoring.receivedBonus(List.of(wish(null, null, null), wish(WishAiStatus.FAILED, 30, null))));
        // 185 / 20 = 9.25 → 9
        assertEquals(9, WishAiScoring.receivedBonus(List.of(wish(WishAiStatus.DONE, 35, null))));
    }

    @Test
    void questScore_noCap_receivedBonusCanExceedThousand() {
        List<TimeRoomWish> five = List.of(
                wish(WishAiStatus.DONE, 50, null), wish(WishAiStatus.DONE, 50, null),
                wish(WishAiStatus.DONE, 50, null), wish(WishAiStatus.DONE, 50, null),
                wish(WishAiStatus.DONE, 50, null));
        // 보낸 1000 + 받은 200*5=1000/20=50
        assertEquals(1050, WishAiScoring.questScore(five, five));
    }

    @Test
    void questScore_receivedOnly_givesBonusWithoutSending() {
        assertEquals(8, WishAiScoring.questScore(List.of(), List.of(wish(null, null, null))));
    }

    @Test
    void questScore_emptyOrNull_isZero() {
        assertEquals(0, WishAiScoring.questScore(List.of(), List.of()));
        assertEquals(0, WishAiScoring.questScore(null, null));
    }
}
