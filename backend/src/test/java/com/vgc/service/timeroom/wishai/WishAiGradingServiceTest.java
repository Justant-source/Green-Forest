package com.vgc.service.timeroom.wishai;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;
import com.vgc.repository.UserRepository;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import com.vgc.service.timeroom.TimeRoomScoreService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 덕담 AI 채점 서비스: 동기 gradeNow 와 override 검증. 게이트웨이·리포지토리는 목. */
class WishAiGradingServiceTest {

    private static final long WISH_ID = 10L;
    private static final long EVENT_ID = 1L;
    private static final long FROM_USER_ID = 7L;

    /** episode 20 + specific 15 + tailoredWish 5 = 40 */
    private static final String PASS_JSON = """
            {"gate":{"violation":false,"reason":""},"duplicate":{"isDuplicate":false,"reason":""},
             "episode":{"pass":true,"evidence":"e"},"specific":{"pass":true,"evidence":"s"},
             "impact":{"pass":false,"evidence":""},"tailoredWish":{"pass":true,"evidence":"t"},
             "comment":"좋아요"}
            """;

    private final TimeRoomWishRepository wishRepository = mock(TimeRoomWishRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final TimeRoomScoreService scoreService = mock(TimeRoomScoreService.class);
    private final LlmGatewayClient gateway = mock(LlmGatewayClient.class);
    private final WishAiPromptBuilder promptBuilder = mock(WishAiPromptBuilder.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final User fromUser = mock(User.class);
    private final User toUser = mock(User.class);
    private final User user = mock(User.class);
    private final User recipient = mock(User.class);
    private static final long TO_USER_ID = 8L;

    private WishAiGradingService service(boolean enabled) {
        return new WishAiGradingService(wishRepository, userRepository, scoreService, gateway,
                promptBuilder, txManager, enabled, "claude-test", 3);
    }

    private TimeRoomWish givenWish() {
        when(fromUser.getId()).thenReturn(FROM_USER_ID);
        when(toUser.getId()).thenReturn(TO_USER_ID);
        TimeRoomWish wish = new TimeRoomWish(EVENT_ID, fromUser, toUser, "덕담 본문", LocalDateTime.of(2026, 11, 30, 10, 0));
        wish.setId(WISH_ID);
        when(wishRepository.findById(WISH_ID)).thenReturn(Optional.of(wish));
        when(wishRepository.findByEventIdAndFromUserIdOrderByCreatedAtAsc(EVENT_ID, FROM_USER_ID))
                .thenReturn(List.of(wish));
        when(userRepository.lockRowById(FROM_USER_ID)).thenReturn(Optional.of(FROM_USER_ID));
        when(userRepository.findById(FROM_USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.findById(TO_USER_ID)).thenReturn(Optional.of(recipient));
        when(wishRepository.findByEventIdAndToUserId(EVENT_ID, TO_USER_ID)).thenReturn(List.of(wish));
        return wish;
    }

    @Test
    void success_marksDone_bonusApplied_andRecomputesScore() {
        TimeRoomWish wish = givenWish();
        when(wishRepository.claimForGrading(eq(WISH_ID), any())).thenReturn(1);
        when(promptBuilder.build(eq(wish), anyList())).thenReturn("PROMPT");
        when(gateway.invoke("PROMPT", "wish-" + WISH_ID)).thenReturn(PASS_JSON);

        service(true).gradeNow(WISH_ID);

        assertEquals(WishAiStatus.DONE, wish.getAiStatus());
        assertEquals(40, wish.getAiBonus());
        assertNotNull(wish.getAiDetail());
        assertTrue(wish.getAiDetail().contains("\"promptVersion\""));
        assertNotNull(wish.getAiGradedAt());
        // 150 + 40 = 190
        verify(scoreService).setScoreUncapped(eq(EVENT_ID), eq(user), eq("GOOD_WORDS"), eq(190), any());
        // 받는 사람: 받은 덕담 190 / 20 = 9.5 → 10
        verify(scoreService).setScoreUncapped(eq(EVENT_ID), eq(recipient), eq("GOOD_WORDS"), eq(10), any());
        // 데드락 방지: 두 사용자 행을 id 오름차순으로 잠금 (from=7 → to=8)
        org.mockito.InOrder order = inOrder(userRepository);
        order.verify(userRepository).lockRowById(FROM_USER_ID);
        order.verify(userRepository).lockRowById(TO_USER_ID);
        verify(wishRepository).save(wish);
    }

    @Test
    void gatewayFailure_marksFailed_keepsBaseScore() {
        TimeRoomWish wish = givenWish();
        when(wishRepository.claimForGrading(eq(WISH_ID), any())).thenReturn(1);
        when(promptBuilder.build(eq(wish), anyList())).thenReturn("PROMPT");
        when(gateway.invoke(anyString(), anyString()))
                .thenThrow(new LlmGatewayException("CAPACITY", 429, "capacity"));

        service(true).gradeNow(WISH_ID);

        assertEquals(WishAiStatus.FAILED, wish.getAiStatus());
        assertNull(wish.getAiBonus());
        // FAILED 는 가산 0 → 150
        verify(scoreService).setScoreUncapped(eq(EVENT_ID), eq(user), eq("GOOD_WORDS"), eq(150), any());
    }

    @Test
    void parseFailure_marksFailed() {
        TimeRoomWish wish = givenWish();
        when(wishRepository.claimForGrading(eq(WISH_ID), any())).thenReturn(1);
        when(promptBuilder.build(eq(wish), anyList())).thenReturn("PROMPT");
        when(gateway.invoke(anyString(), anyString())).thenReturn("JSON이 아닌 응답");

        service(true).gradeNow(WISH_ID);

        assertEquals(WishAiStatus.FAILED, wish.getAiStatus());
        assertNull(wish.getAiBonus());
        verify(scoreService).setScoreUncapped(eq(EVENT_ID), eq(user), eq("GOOD_WORDS"), eq(150), any());
    }

    @Test
    void claimLost_noGatewayCall() {
        when(wishRepository.claimForGrading(eq(WISH_ID), any())).thenReturn(0);

        service(true).gradeNow(WISH_ID);

        verify(gateway, never()).invoke(anyString(), anyString());
        verify(wishRepository, never()).findById(anyLong());
        verifyNoInteractions(scoreService);
    }

    @Test
    void disabled_isNoOp() {
        WishAiGradingService svc = service(false);

        svc.gradeNow(WISH_ID);
        svc.requestGrading(WISH_ID);
        svc.sweepPending();

        assertFalse(svc.isEnabled());
        verifyNoInteractions(wishRepository, gateway, scoreService, userRepository);
    }

    @Test
    void override_outOfRange_rejected() {
        WishAiGradingService svc = service(true);

        assertThrows(IllegalArgumentException.class, () -> svc.setOverride(WISH_ID, 51));
        assertThrows(IllegalArgumentException.class, () -> svc.setOverride(WISH_ID, -1));
        verifyNoInteractions(wishRepository, scoreService);
    }

    @Test
    void override_valid_savedAndRecomputed() {
        TimeRoomWish wish = givenWish();

        service(true).setOverride(WISH_ID, 50);

        assertEquals(50, wish.getAiOverrideBonus());
        // override 50 → 150 + 50 = 200
        verify(scoreService).setScoreUncapped(eq(EVENT_ID), eq(user), eq("GOOD_WORDS"), eq(200), any());
    }

    @Test
    void override_null_clearsOverride() {
        TimeRoomWish wish = givenWish();
        wish.setAiOverrideBonus(30);

        service(true).setOverride(WISH_ID, null);

        assertNull(wish.getAiOverrideBonus());
    }
}
