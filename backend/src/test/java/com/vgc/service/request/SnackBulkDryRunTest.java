package com.vgc.service.request;

import com.vgc.dto.request.SnackBulkActionRequest;
import com.vgc.dto.request.SnackBulkActionResponse;
import com.vgc.dto.request.SnackOrderBatchInput;
import com.vgc.entity.RequestRejectReason;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackDeliveryType;
import com.vgc.entity.SnackRequest;
import com.vgc.entity.User;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.repository.SnackOrderBatchRepository;
import com.vgc.repository.SnackRequestRepository;
import com.vgc.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** SnackRequestService.bulk 의 dryRun 경로: 검증·대상 산정은 같고 저장·알림·회차 생성은 없어야 한다. */
@ExtendWith(MockitoExtension.class)
class SnackBulkDryRunTest {

    @Mock SnackCatalogItemRepository catalogRepo;
    @Mock SnackRequestRepository requestRepo;
    @Mock NotificationService notificationService;
    @Mock SnackOrderBatchRepository batchRepo;

    @InjectMocks
    SnackRequestService sut;

    User admin;
    User user;
    User other;
    SnackCatalogItem item;

    @BeforeEach
    void setUp() {
        admin = user(1L, "admin");
        user = user(2L, "u");
        other = user(3L, "o");
        item = new SnackCatalogItem();
        item.setId(10L);
        item.setName("새우깡");
        item.setSsgItemId("1000001");
        item.setAvailable(true);
        item.setDefaultOrderQty(3);
        lenient().when(requestRepo.save(any(SnackRequest.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void dryRun_PURCHASE는_affected만_계산하고_아무것도_저장하지_않는다() {
        SnackRequest p1 = req(1L, user, RequestStatus.PENDING);
        SnackRequest done = req(2L, other, RequestStatus.PURCHASED);
        when(requestRepo.findAllWithDetailsByIdIn(List.of(1L, 2L, 99L))).thenReturn(List.of(p1, done));
        SnackBulkActionRequest body = bulk("PURCHASE");
        body.setRequestIds(List.of(1L, 2L, 99L));

        SnackBulkActionResponse res = sut.bulk(admin, body, true);

        assertThat(res.getAffected()).isEqualTo(1);
        assertThat(res.getBatchId()).isNull();
        assertThat(res.getSkipped()).extracting(SnackBulkActionResponse.Skipped::getRequestId)
                .containsExactlyInAnyOrder(2L, 99L);
        assertThat(p1.getStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(p1.getPurchasedAt()).isNull();
        verify(requestRepo, never()).save(any(SnackRequest.class));
        verifyNoInteractions(notificationService, batchRepo);
    }

    @Test
    void dryRun_PURCHASE_batch_입력이어도_회차를_저장하지_않는다() {
        SnackRequest p1 = req(1L, user, RequestStatus.PENDING);
        when(requestRepo.findAllWithDetailsByIdIn(List.of(1L))).thenReturn(List.of(p1));
        SnackBulkActionRequest body = bulk("PURCHASE");
        body.setRequestIds(List.of(1L));
        SnackOrderBatchInput batch = new SnackOrderBatchInput();
        batch.setSsgOrderNo("2026120112345");
        batch.setTotalAmount(12345);
        batch.setDeliveryType(SnackDeliveryType.DAY);
        batch.setExpectedArrivalDate("2026-12-02");
        body.setBatch(batch);

        SnackBulkActionResponse res = sut.bulk(admin, body, true);

        assertThat(res.getAffected()).isEqualTo(1);
        assertThat(res.getBatchId()).isNull();
        assertThat(p1.getStatus()).isEqualTo(RequestStatus.PENDING);
        verifyNoInteractions(batchRepo, notificationService);
    }

    @Test
    void dryRun_잘못된_입력은_실제_실행과_같은_400() {
        SnackBulkActionRequest body = bulk("REJECT");
        body.setRequestIds(List.of(1L));
        assertStatus(() -> sut.bulk(admin, body, true), HttpStatus.BAD_REQUEST);
        verifyNoInteractions(requestRepo, notificationService, batchRepo);
    }

    @Test
    void dryRun_REJECT_사유_검증도_동일() {
        SnackBulkActionRequest body = bulk("REJECT");
        body.setRequestIds(List.of(1L));
        body.setRejectReason(RequestRejectReason.OTHER);
        body.setRejectNote("  ");
        assertStatus(() -> sut.bulk(admin, body, true), HttpStatus.BAD_REQUEST);
    }

    @Test
    void 기존_2인자_bulk는_dryRun_false로_실제_처리한다() {
        SnackRequest p1 = req(1L, user, RequestStatus.PENDING);
        when(requestRepo.findAllWithDetailsByIdIn(List.of(1L))).thenReturn(List.of(p1));
        SnackBulkActionRequest body = bulk("PURCHASE");
        body.setRequestIds(List.of(1L));

        SnackBulkActionResponse res = sut.bulk(admin, body);

        assertThat(res.getAffected()).isEqualTo(1);
        assertThat(p1.getStatus()).isEqualTo(RequestStatus.PURCHASED);
        verify(notificationService).createNotification(any(), any(), any(), any(), any(), any());
    }

    private static User user(Long id, String nickname) {
        User u = new User();
        u.setId(id);
        u.setNickname(nickname);
        return u;
    }

    private SnackRequest req(Long id, User owner, RequestStatus status) {
        SnackRequest r = new SnackRequest();
        r.setId(id);
        r.setUser(owner);
        r.setCatalogItem(item);
        r.setQuantity(1);
        r.setStatus(status);
        return r;
    }

    private static SnackBulkActionRequest bulk(String action) {
        SnackBulkActionRequest body = new SnackBulkActionRequest();
        body.setAction(action);
        return body;
    }

    private static void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, HttpStatus status) {
        assertThatThrownBy(call)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(status));
    }
}
