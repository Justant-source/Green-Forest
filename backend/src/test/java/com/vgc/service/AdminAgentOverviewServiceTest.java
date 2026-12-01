package com.vgc.service;

import com.vgc.entity.CatalogSyncRun;
import com.vgc.entity.CatalogSyncStatus;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackStockStatus;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.repository.CatalogSyncRunRepository;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.repository.SnackRequestRepository;
import com.vgc.repository.SupplyRequestRepository;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomAttemptRepository;
import com.vgc.repository.timeroom.TimeRoomAwardRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import com.vgc.service.timeroom.TimeRoomQuestRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAgentOverviewServiceTest {

    @Mock SnackRequestRepository snackRequestRepository;
    @Mock SupplyRequestRepository supplyRequestRepository;
    @Mock CatalogSyncRunRepository catalogSyncRunRepository;
    @Mock SnackCatalogItemRepository snackCatalogItemRepository;
    @Mock EventRepository eventRepository;
    @Mock TimeRoomEntryRepository entryRepository;
    @Mock TimeRoomAttemptRepository attemptRepository;
    @Mock TimeRoomAwardRepository awardRepository;
    @Mock TimeRoomQuestRegistry questRegistry;
    @Mock UserRepository userRepository;

    @InjectMocks
    AdminAgentOverviewService sut;

    @Test
    void overview는_대기_건수_카탈로그_집계_동기화_진행이벤트를_돌려준다() {
        when(snackRequestRepository.countByStatus(RequestStatus.PENDING)).thenReturn(5L);
        when(snackRequestRepository.countDistinctCatalogItemIdByStatus(RequestStatus.PENDING)).thenReturn(3L);
        when(supplyRequestRepository.countByStatus(RequestStatus.PENDING)).thenReturn(2L);

        CatalogSyncRun run = new CatalogSyncRun();
        run.setStatus(CatalogSyncStatus.SUCCESS);
        run.setStartedAt(LocalDateTime.of(2026, 12, 1, 3, 0));
        run.setFinishedAt(LocalDateTime.of(2026, 12, 1, 3, 2));
        run.setItemCount(120);
        when(catalogSyncRunRepository.findFirstByOrderByStartedAtDesc()).thenReturn(Optional.of(run));

        when(snackCatalogItemRepository.findAll()).thenReturn(List.of(
                item(1L, true, false, SnackStockStatus.IN_STOCK),  // visible
                item(2L, true, true, SnackStockStatus.IN_STOCK),   // hidden
                item(3L, true, false, SnackStockStatus.SOLD_OUT),  // soldOut
                item(4L, false, false, SnackStockStatus.IN_STOCK)  // 판매 중 아님: total 만
        ));

        Event event = new Event();
        event.setId(7L);
        event.setTitle("가을 점령전");
        event.setStatus(EventStatus.ACTIVE);
        event.setEndAt(LocalDateTime.of(2026, 12, 10, 15, 0));
        when(eventRepository.findByStatusInOrderByEndAtDesc(List.of(EventStatus.ACTIVE))).thenReturn(List.of(event));

        AdminAgentOverviewService.Overview o = sut.overview();

        assertThat(o.snackPending().requests()).isEqualTo(5L);
        assertThat(o.snackPending().items()).isEqualTo(3L);
        assertThat(o.supplyPending()).isEqualTo(2);
        assertThat(o.lastCatalogSync().status()).isEqualTo("SUCCESS");
        assertThat(o.lastCatalogSync().startedAt()).isEqualTo("2026-12-01T03:00:00.000Z");
        assertThat(o.lastCatalogSync().itemCount()).isEqualTo(120);
        assertThat(o.catalog().total()).isEqualTo(4);
        assertThat(o.catalog().visible()).isEqualTo(1);
        assertThat(o.catalog().soldOut()).isEqualTo(1);
        assertThat(o.catalog().hidden()).isEqualTo(1);
        assertThat(o.activeEvents()).singleElement().satisfies(e -> {
            assertThat(e.id()).isEqualTo(7L);
            assertThat(e.title()).isEqualTo("가을 점령전");
            assertThat(e.status()).isEqualTo("ACTIVE");
            assertThat(e.endAt()).isEqualTo("2026-12-10T15:00:00.000Z");
        });
    }

    @Test
    void overview는_동기화_기록이_없으면_lastCatalogSync가_null() {
        when(catalogSyncRunRepository.findFirstByOrderByStartedAtDesc()).thenReturn(Optional.empty());
        when(snackCatalogItemRepository.findAll()).thenReturn(List.of());
        when(eventRepository.findByStatusInOrderByEndAtDesc(List.of(EventStatus.ACTIVE))).thenReturn(List.of());

        AdminAgentOverviewService.Overview o = sut.overview();

        assertThat(o.lastCatalogSync()).isNull();
        assertThat(o.catalog().total()).isZero();
        assertThat(o.activeEvents()).isEmpty();
    }

    @Test
    void 참여현황은_퀘스트별_참여자와_활동없는_비관리자만_돌려준다() {
        when(eventRepository.existsById(7L)).thenReturn(true);

        // 2: 입장, 3: 시도, 4: 시상 참여자(native), 1: 관리자, 5·6: 활동 없음
        User u2 = user(2L, "n2", "이2", "USER");
        when(entryRepository.findAllByEventId(7L)).thenReturn(List.of(new TimeRoomEntry(7L, u2, LocalDateTime.now())));
        when(attemptRepository.findDistinctUserIdsByEventId(7L)).thenReturn(List.of(3L));
        when(awardRepository.findParticipantUserIds(7L)).thenReturn(List.<Number>of(4L));
        when(attemptRepository.countDistinctUsersByQuestKey(7L)).thenReturn(
                List.<Object[]>of(new Object[]{"Q1", 2L}));

        TimeRoomQuestHandler h1 = handler("Q1", "퀴즈 1");
        TimeRoomQuestHandler h2 = handler("Q2", "퀴즈 2");
        when(questRegistry.all()).thenReturn(List.of(h1, h2));

        when(userRepository.findAll()).thenReturn(List.of(
                user(5L, "n5", "이5", "USER"),
                user(1L, "admin", "관리자", "ADMIN"),
                user(6L, "n6", "이6", "USER"),
                user(3L, "n3", "이3", "USER"),
                u2,
                user(4L, "n4", "이4", "USER")));

        AdminAgentOverviewService.TimeRoomParticipation p = sut.timeRoomParticipation(7L);

        assertThat(p.eventId()).isEqualTo(7L);
        assertThat(p.participantCount()).isEqualTo(3);
        assertThat(p.quests()).extracting(AdminAgentOverviewService.QuestParticipation::questKey)
                .containsExactly("Q1", "Q2");
        assertThat(p.quests()).extracting(AdminAgentOverviewService.QuestParticipation::participants)
                .containsExactly(2L, 0L);
        assertThat(p.zeroActivityUsers()).extracting(AdminAgentOverviewService.UserRef::id)
                .containsExactly(5L, 6L);
        assertThat(p.zeroActivityUsers().get(0).nickname()).isEqualTo("n5");
        assertThat(p.zeroActivityUsers().get(0).name()).isEqualTo("이5");
    }

    @Test
    void 참여현황은_없는_이벤트면_404() {
        when(eventRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> sut.timeRoomParticipation(99L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private static SnackCatalogItem item(Long id, boolean available, boolean hidden, SnackStockStatus stock) {
        SnackCatalogItem i = new SnackCatalogItem();
        i.setId(id);
        i.setAvailable(available);
        i.setHiddenFromUsers(hidden);
        i.setStockStatus(stock);
        return i;
    }

    private static User user(Long id, String nickname, String name, String role) {
        User u = new User();
        u.setId(id);
        u.setNickname(nickname);
        u.setName(name);
        u.setRole(role);
        return u;
    }

    private static TimeRoomQuestHandler handler(String key, String title) {
        TimeRoomQuestHandler h = org.mockito.Mockito.mock(TimeRoomQuestHandler.class);
        when(h.key()).thenReturn(key);
        when(h.title()).thenReturn(title);
        return h;
    }
}
