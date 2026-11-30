package com.vgc.service.timeroom.wishai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vgc.dto.timeroom.WishGradeItem;
import com.vgc.dto.timeroom.WishGradesResponse;
import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 관리자 채점 목록: 상태별 집계(NULL = pending), override 우선 가산, 깨진 JSON 허용. */
class WishAiAdminServiceTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 30, 11, 0);
    private static final String VALID_DETAIL = """
            {"gate":{"violation":false,"reason":""},"duplicate":{"isDuplicate":false,"reason":""},
             "episode":{"pass":true,"evidence":"회의실에서 도와준 일"},
             "specific":{"pass":true,"evidence":"이 사람만의 습관"},
             "impact":{"pass":false,"evidence":""},
             "tailoredWish":{"pass":true,"evidence":"이직 준비 응원"},
             "comment":"덕분에 많이 배웠어요.","model":"m","promptVersion":"v1"}
            """;

    private final WishAiAdminService service = new WishAiAdminService(mock(TimeRoomWishRepository.class), new ObjectMapper());

    private static User user(long id, String name, String nick) {
        User u = mock(User.class);
        when(u.getId()).thenReturn(id);
        when(u.getName()).thenReturn(name);
        when(u.getNickname()).thenReturn(nick);
        return u;
    }

    private static TimeRoomWish wish(long id, WishAiStatus status, Integer bonus, Integer override, String detail) {
        TimeRoomWish w = new TimeRoomWish(3L, user(1L, "보낸이", "닉A"), user(2L, "받는이", "닉B"), "메시지", T0.plusMinutes(id));
        w.setId(id);
        w.setAiStatus(status);
        w.setAiBonus(bonus);
        w.setAiOverrideBonus(override);
        w.setAiDetail(detail);
        return w;
    }

    private WishAiAdminService serviceWith(List<TimeRoomWish> wishes) {
        TimeRoomWishRepository repo = mock(TimeRoomWishRepository.class);
        when(repo.findAllByEventIdWithUsers(3L)).thenReturn(wishes);
        return new WishAiAdminService(repo, new ObjectMapper());
    }

    @Test
    void summary_countsNullAsPending() {
        List<TimeRoomWish> wishes = List.of(
                wish(1, null, null, null, null),
                wish(2, WishAiStatus.PENDING, null, null, null),
                wish(3, WishAiStatus.GRADING, null, null, null),
                wish(4, WishAiStatus.DONE, 30, null, VALID_DETAIL),
                wish(5, WishAiStatus.FAILED, null, null, null));

        WishGradesResponse res = serviceWith(wishes).listGrades(3L, true);

        assertTrue(res.enabled());
        assertEquals(2, res.summary().pending());
        assertEquals(1, res.summary().grading());
        assertEquals(1, res.summary().done());
        assertEquals(1, res.summary().failed());
        assertEquals(5, res.summary().total());
        assertEquals(5, res.items().size());
        assertEquals("PENDING", res.items().get(0).aiStatus());
    }

    @Test
    void effectiveBonus_overrideWins_andPointsFollow() {
        TimeRoomWish w = wish(1, WishAiStatus.DONE, 30, 10, VALID_DETAIL);
        WishAiAdminService s = serviceWith(List.of(w));

        WishGradeItem item = s.listGrades(3L, false).items().get(0);

        assertEquals(10, item.effectiveBonus());
        assertEquals(160, item.points());
        assertEquals(30, item.aiBonus());
        assertEquals(10, item.overrideBonus());
        assertNotNull(item.detail());
        assertEquals("덕분에 많이 배웠어요.", item.detail().get("comment").asText());
    }

    @Test
    void effectiveBonus_pendingWithoutOverrideIsZero() {
        TimeRoomWish w = wish(1, null, null, null, null);

        WishGradeItem item = serviceWith(List.of(w)).listGrades(3L, true).items().get(0);

        assertEquals(0, item.effectiveBonus());
        assertEquals(150, item.points());
        assertNull(item.detail());
    }

    @Test
    void brokenDetailJson_becomesNull_listStillBuilt() {
        TimeRoomWish w = wish(1, WishAiStatus.DONE, 20, null, "{not json");

        WishGradesResponse res = serviceWith(List.of(w)).listGrades(3L, true);

        assertEquals(1, res.items().size());
        assertNull(res.items().get(0).detail());
        assertEquals(1, res.summary().done());
    }

    @Test
    void findItem_emptyWhenNotInEvent() {
        WishAiAdminService s = serviceWith(List.of(wish(1, null, null, null, null)));

        assertTrue(s.findItem(3L, 99L).isEmpty());
        assertTrue(s.findItem(3L, 1L).isPresent());
    }
}
