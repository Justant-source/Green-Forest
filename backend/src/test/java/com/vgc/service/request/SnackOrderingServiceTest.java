package com.vgc.service.request;

import com.vgc.dto.request.SnackBulkActionRequest;
import com.vgc.dto.request.SnackBulkActionResponse;
import com.vgc.dto.request.SnackGroupedPendingResponse;
import com.vgc.dto.request.SnackOrderBatchInput;
import com.vgc.entity.NotificationType;
import com.vgc.entity.RequestKind;
import com.vgc.entity.RequestRejectReason;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackDeliveryType;
import com.vgc.entity.SnackOrderBatch;
import com.vgc.entity.SnackRequest;
import com.vgc.entity.SnackStockStatus;
import com.vgc.entity.User;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.repository.SnackOrderBatchRepository;
import com.vgc.repository.SnackRequestRepository;
import com.vgc.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SnackOrderingServiceTest {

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

    // ───────── suggestedOrderQty / grouped ─────────

    @Test
    void 권장_주문_수량은_신청합계와_기본수량_중_큰값() {
        assertThat(SnackRequestService.suggestedOrderQty(1, 3)).isEqualTo(3);
        assertThat(SnackRequestService.suggestedOrderQty(5, 3)).isEqualTo(5);
        assertThat(SnackRequestService.suggestedOrderQty(3, 3)).isEqualTo(3);
    }

    @Test
    void grouped_응답에_기본수량_권장수량_판매상태_포함() {
        item.setStockStatus(SnackStockStatus.SOLD_OUT);
        item.setStockCheckedAt(LocalDateTime.of(2026, 12, 1, 3, 0));
        when(requestRepo.findPendingWithItemAndUser())
                .thenReturn(List.of(req(1L, user, RequestStatus.PENDING), req(2L, other, RequestStatus.PENDING)));

        List<SnackGroupedPendingResponse> groups = sut.listGroupedPending();

        assertThat(groups).hasSize(1);
        SnackGroupedPendingResponse g = groups.get(0);
        assertThat(g.getTotalQty()).isEqualTo(2);
        assertThat(g.getDefaultOrderQty()).isEqualTo(3);
        assertThat(g.getSuggestedOrderQty()).isEqualTo(3);
        assertThat(g.getStockStatus()).isEqualTo("SOLD_OUT");
        assertThat(g.getStockCheckedAt()).isEqualTo("2026-12-01T03:00:00.000Z");
        assertThat(g.getSsgItemId()).isEqualTo("1000001");
    }

    @Test
    void 기본_주문_수량_범위_밖은_400() {
        assertStatus(() -> sut.updateDefaultOrderQty(10L, 0), HttpStatus.BAD_REQUEST);
        assertStatus(() -> sut.updateDefaultOrderQty(10L, 51), HttpStatus.BAD_REQUEST);
        assertStatus(() -> sut.updateDefaultOrderQty(10L, null), HttpStatus.BAD_REQUEST);
        verifyNoInteractions(catalogRepo);

        when(catalogRepo.findById(10L)).thenReturn(Optional.of(item));
        sut.updateDefaultOrderQty(10L, 50);
        assertThat(item.getDefaultOrderQty()).isEqualTo(50);
    }

    // ───────── bulk ─────────

    @Test
    void bulk_대상이_없으면_400() {
        SnackBulkActionRequest body = bulk("PURCHASE");
        assertStatus(() -> sut.bulk(admin, body), HttpStatus.BAD_REQUEST);
    }

    @Test
    void bulk_501건은_400() {
        SnackBulkActionRequest body = bulk("REJECT");
        List<Long> ids = new ArrayList<>();
        for (long i = 1; i <= 501; i++) {
            ids.add(i);
        }
        body.setRequestIds(ids);
        body.setRejectReason(RequestRejectReason.POLICY);
        assertStatus(() -> sut.bulk(admin, body), HttpStatus.BAD_REQUEST);
    }

    @Test
    void bulk_REJECT_사유_없으면_400() {
        SnackBulkActionRequest body = bulk("REJECT");
        body.setRequestIds(List.of(1L));
        assertStatus(() -> sut.bulk(admin, body), HttpStatus.BAD_REQUEST);
    }

    @Test
    void bulk_PURCHASE는_PENDING만_처리하고_나머지는_skipped() {
        SnackRequest p1 = req(1L, user, RequestStatus.PENDING);
        SnackRequest done = req(2L, other, RequestStatus.PURCHASED);
        when(requestRepo.findAllWithDetailsByIdIn(List.of(1L, 2L, 99L))).thenReturn(List.of(p1, done));
        SnackBulkActionRequest body = bulk("PURCHASE");
        body.setRequestIds(List.of(1L, 2L, 99L));

        SnackBulkActionResponse res = sut.bulk(admin, body);

        assertThat(res.getAffected()).isEqualTo(1);
        assertThat(res.getBatchId()).isNull();
        assertThat(res.getSkipped()).extracting(SnackBulkActionResponse.Skipped::getRequestId)
                .containsExactlyInAnyOrder(2L, 99L);
        assertThat(p1.getStatus()).isEqualTo(RequestStatus.PURCHASED);
        assertThat(p1.getPurchasedAt()).isNotNull();
        assertThat(done.getStatus()).isEqualTo(RequestStatus.PURCHASED);
        verify(notificationService, times(1)).createNotification(
                eq(user), eq(NotificationType.REQUEST), eq("간식 구매 완료"), anyString(), isNull(), eq(RequestKind.SNACK));
        verifyNoInteractions(batchRepo);
    }

    @Test
    void bulk_PURCHASE_품목단위_batch_생성시_주문수량은_지정값_또는_권장값() {
        SnackCatalogItem item2 = new SnackCatalogItem();
        item2.setId(11L);
        item2.setName("포카칩");
        item2.setDefaultOrderQty(1);
        SnackRequest a = req(1L, user, RequestStatus.PENDING);
        SnackRequest b = req(2L, other, RequestStatus.PENDING);
        SnackRequest c = req(3L, user, RequestStatus.PENDING);
        c.setCatalogItem(item2);
        when(requestRepo.findByCatalogItemIdAndStatus(10L, RequestStatus.PENDING)).thenReturn(List.of(a, b));
        when(requestRepo.findByCatalogItemIdAndStatus(11L, RequestStatus.PENDING)).thenReturn(List.of(c));
        when(batchRepo.save(any(SnackOrderBatch.class))).thenAnswer(inv -> {
            SnackOrderBatch saved = inv.getArgument(0);
            saved.setId(7L);
            return saved;
        });
        SnackBulkActionRequest body = bulk("PURCHASE");
        body.setCatalogItemIds(List.of(10L, 11L));
        SnackOrderBatchInput batch = new SnackOrderBatchInput();
        batch.setSsgOrderNo(" 2026120112345 ");
        batch.setTotalAmount(12345);
        batch.setDeliveryType(SnackDeliveryType.DAY);
        batch.setExpectedArrivalDate("2026-12-02");
        batch.setItems(List.of(new SnackOrderBatchInput.Item(11L, 4)));
        body.setBatch(batch);

        SnackBulkActionResponse res = sut.bulk(admin, body);

        assertThat(res.getAffected()).isEqualTo(3);
        assertThat(res.getBatchId()).isEqualTo(7L);
        ArgumentCaptor<SnackOrderBatch> captor = ArgumentCaptor.forClass(SnackOrderBatch.class);
        verify(batchRepo).save(captor.capture());
        SnackOrderBatch saved = captor.getValue();
        assertThat(saved.getSsgOrderNo()).isEqualTo("2026120112345");
        assertThat(saved.getExpectedArrivalDate()).isEqualTo(LocalDate.of(2026, 12, 2));
        assertThat(saved.getCreatedBy()).isSameAs(admin);
        assertThat(saved.getItems()).hasSize(2);
        assertThat(saved.getItems()).filteredOn(bi -> bi.getCatalogItem().getId() == 10L)
                .singleElement().satisfies(bi -> {
                    assertThat(bi.getRequestedQty()).isEqualTo(2);
                    assertThat(bi.getOrderQty()).isEqualTo(3); // max(2, default 3)
                });
        assertThat(saved.getItems()).filteredOn(bi -> bi.getCatalogItem().getId() == 11L)
                .singleElement().satisfies(bi -> {
                    assertThat(bi.getRequestedQty()).isEqualTo(1);
                    assertThat(bi.getOrderQty()).isEqualTo(4); // 지정값
                });
        assertThat(a.getOrderBatch()).isSameAs(saved);
        assertThat(c.getOrderBatch()).isSameAs(saved);
    }

    @Test
    void bulk_batch_날짜_형식_오류는_변경_전에_400() {
        SnackBulkActionRequest body = bulk("PURCHASE");
        body.setRequestIds(List.of(1L));
        SnackOrderBatchInput batch = new SnackOrderBatchInput();
        batch.setExpectedArrivalDate("12/02");
        body.setBatch(batch);

        assertStatus(() -> sut.bulk(admin, body), HttpStatus.BAD_REQUEST);
        verify(requestRepo, never()).findAllWithDetailsByIdIn(any());
    }

    @Test
    void bulk_REJECT는_PENDING만_거절하고_알림() {
        SnackRequest p1 = req(1L, user, RequestStatus.PENDING);
        SnackRequest rejected = req(2L, other, RequestStatus.REJECTED);
        when(requestRepo.findAllWithDetailsByIdIn(List.of(1L, 2L))).thenReturn(List.of(p1, rejected));
        SnackBulkActionRequest body = bulk("REJECT");
        body.setRequestIds(List.of(1L, 2L));
        body.setRejectReason(RequestRejectReason.OUT_OF_STOCK);

        SnackBulkActionResponse res = sut.bulk(admin, body);

        assertThat(res.getAffected()).isEqualTo(1);
        assertThat(res.getSkipped()).singleElement().satisfies(s -> {
            assertThat(s.getRequestId()).isEqualTo(2L);
            assertThat(s.getReason()).isEqualTo("대기 중인 신청이 아니에요");
        });
        assertThat(p1.getStatus()).isEqualTo(RequestStatus.REJECTED);
        assertThat(p1.getRejectReason()).isEqualTo(RequestRejectReason.OUT_OF_STOCK);
        assertThat(p1.getRejectedAt()).isNotNull();
        verify(notificationService).createNotification(
                eq(user), eq(NotificationType.REQUEST), eq("간식 요청 거절"), anyString(), isNull(), eq(RequestKind.SNACK));
    }

    @Test
    void bulk_RESTORE_PENDING은_REJECTED만_대상이고_uk_충돌은_skipped() {
        SnackRequest r1 = req(1L, user, RequestStatus.REJECTED);
        r1.setRejectReason(RequestRejectReason.POLICY);
        r1.setRejectedAt(LocalDateTime.now());
        SnackRequest r2 = req(2L, other, RequestStatus.REJECTED);
        SnackRequest pending = req(3L, user, RequestStatus.PENDING);
        when(requestRepo.findAllWithDetailsByIdIn(List.of(1L, 2L, 3L))).thenReturn(List.of(r1, r2, pending));
        when(requestRepo.findByUserIdAndCatalogItemIdAndStatus(2L, 10L, RequestStatus.PENDING))
                .thenReturn(Optional.empty());
        SnackRequest otherPending = req(50L, other, RequestStatus.PENDING);
        when(requestRepo.findByUserIdAndCatalogItemIdAndStatus(3L, 10L, RequestStatus.PENDING))
                .thenReturn(Optional.of(otherPending));
        SnackBulkActionRequest body = bulk("RESTORE_PENDING");
        body.setRequestIds(List.of(1L, 2L, 3L));
        body.setCatalogItemIds(List.of(10L)); // RESTORE_PENDING 에서는 무시

        SnackBulkActionResponse res = sut.bulk(admin, body);

        assertThat(res.getAffected()).isEqualTo(1);
        assertThat(r1.getStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(r1.getRejectReason()).isNull();
        assertThat(r1.getRejectedAt()).isNull();
        assertThat(r1.getPendingOwnerId()).isEqualTo(2L);
        assertThat(r2.getStatus()).isEqualTo(RequestStatus.REJECTED);
        assertThat(res.getSkipped()).extracting(SnackBulkActionResponse.Skipped::getReason)
                .containsExactlyInAnyOrder("이미 대기 중인 신청이 있어요", "거절된 신청이 아니에요");
        verify(requestRepo, never()).findByCatalogItemIdAndStatus(anyLong(), any());
        verify(notificationService).createNotification(
                eq(user), eq(NotificationType.REQUEST), eq("간식 신청 다시 대기"), eq("새우깡"), isNull(),
                eq(RequestKind.SNACK));
    }

    @Test
    void bulk_RESTORE_PENDING_같은_사용자_품목_두건은_한건만() {
        SnackRequest r1 = req(1L, user, RequestStatus.REJECTED);
        SnackRequest r2 = req(2L, user, RequestStatus.REJECTED);
        when(requestRepo.findAllWithDetailsByIdIn(List.of(1L, 2L))).thenReturn(List.of(r1, r2));
        when(requestRepo.findByUserIdAndCatalogItemIdAndStatus(2L, 10L, RequestStatus.PENDING))
                .thenReturn(Optional.empty());
        SnackBulkActionRequest body = bulk("RESTORE_PENDING");
        body.setRequestIds(List.of(1L, 2L));

        SnackBulkActionResponse res = sut.bulk(admin, body);

        assertThat(res.getAffected()).isEqualTo(1);
        assertThat(res.getSkipped()).singleElement()
                .satisfies(s -> assertThat(s.getReason()).isEqualTo("이미 대기 중인 신청이 있어요"));
    }

    // ───────── restore ─────────

    @Test
    void restore_REJECTED가_아니면_409() {
        when(requestRepo.findById(1L)).thenReturn(Optional.of(req(1L, user, RequestStatus.PURCHASED)));
        assertStatus(() -> sut.restore(1L, "PENDING", null), HttpStatus.CONFLICT);
    }

    @Test
    void restore_잘못된_target은_400() {
        assertStatus(() -> sut.restore(1L, "REJECTED", null), HttpStatus.BAD_REQUEST);
    }

    @Test
    void restore_PENDING_이미_대기중이면_409() {
        SnackRequest r = req(1L, user, RequestStatus.REJECTED);
        when(requestRepo.findById(1L)).thenReturn(Optional.of(r));
        when(requestRepo.findByUserIdAndCatalogItemIdAndStatus(2L, 10L, RequestStatus.PENDING))
                .thenReturn(Optional.of(req(9L, user, RequestStatus.PENDING)));

        assertThatThrownBy(() -> sut.restore(1L, "PENDING", null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("이미 대기 중인 신청이 있어요");
        assertThat(r.getStatus()).isEqualTo(RequestStatus.REJECTED);
    }

    @Test
    void restore_PENDING_uk_충돌_flush_예외도_409() {
        SnackRequest r = req(1L, user, RequestStatus.REJECTED);
        when(requestRepo.findById(1L)).thenReturn(Optional.of(r));
        when(requestRepo.findByUserIdAndCatalogItemIdAndStatus(2L, 10L, RequestStatus.PENDING))
                .thenReturn(Optional.empty());
        when(requestRepo.saveAndFlush(r)).thenThrow(new DataIntegrityViolationException("uk_snack_req_pending"));

        assertStatus(() -> sut.restore(1L, "PENDING", null), HttpStatus.CONFLICT);
        verifyNoInteractions(notificationService);
    }

    @Test
    void restore_PENDING_메모는_저장하고_알림_본문에_덧붙임() {
        SnackRequest r = req(1L, user, RequestStatus.REJECTED);
        r.setRejectReason(RequestRejectReason.OUT_OF_STOCK);
        r.setRejectedAt(LocalDateTime.now());
        when(requestRepo.findById(1L)).thenReturn(Optional.of(r));
        when(requestRepo.findByUserIdAndCatalogItemIdAndStatus(2L, 10L, RequestStatus.PENDING))
                .thenReturn(Optional.empty());

        sut.restore(1L, "PENDING", "  재입고됐어요 ");

        assertThat(r.getStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(r.getRejectReason()).isNull();
        assertThat(r.getAdminMemo()).isEqualTo("재입고됐어요");
        assertThat(r.getAdminMemoAt()).isNotNull();
        verify(notificationService).createNotification(
                eq(user), eq(NotificationType.REQUEST), eq("간식 신청 다시 대기"), eq("새우깡 · 재입고됐어요"),
                isNull(), eq(RequestKind.SNACK));
    }

    @Test
    void restore_PURCHASED는_구매완료_알림과_거절정보_삭제() {
        SnackRequest r = req(1L, user, RequestStatus.REJECTED);
        r.setRejectReason(RequestRejectReason.POLICY);
        r.setRejectedAt(LocalDateTime.now());
        when(requestRepo.findById(1L)).thenReturn(Optional.of(r));

        sut.restore(1L, "PURCHASED", null);

        assertThat(r.getStatus()).isEqualTo(RequestStatus.PURCHASED);
        assertThat(r.getPurchasedAt()).isNotNull();
        assertThat(r.getRejectReason()).isNull();
        assertThat(r.getRejectedAt()).isNull();
        verify(notificationService).createNotification(
                eq(user), eq(NotificationType.REQUEST), eq("간식 구매 완료"), eq("새우깡 1개"),
                isNull(), eq(RequestKind.SNACK));
    }

    // ───────── memo ─────────

    @Test
    void memo_저장하고_기본으로_알림() {
        SnackRequest r = req(1L, user, RequestStatus.PURCHASED);
        when(requestRepo.findById(1L)).thenReturn(Optional.of(r));

        sut.saveMemo(1L, "  내일 도착 예정  ", null);

        assertThat(r.getAdminMemo()).isEqualTo("내일 도착 예정");
        assertThat(r.getAdminMemoAt()).isNotNull();
        verify(notificationService).createNotification(
                eq(user), eq(NotificationType.REQUEST), eq("간식 신청 메모"), eq("새우깡 · 내일 도착 예정"),
                isNull(), eq(RequestKind.SNACK));
    }

    @Test
    void memo_notify_false면_알림_없음() {
        SnackRequest r = req(1L, user, RequestStatus.PENDING);
        when(requestRepo.findById(1L)).thenReturn(Optional.of(r));

        sut.saveMemo(1L, "확인", false);

        assertThat(r.getAdminMemo()).isEqualTo("확인");
        verifyNoInteractions(notificationService);
    }

    @Test
    void memo_빈값_notify_false는_삭제_notify_true는_400() {
        SnackRequest r = req(1L, user, RequestStatus.PENDING);
        r.setAdminMemo("old");
        r.setAdminMemoAt(LocalDateTime.now());
        when(requestRepo.findById(1L)).thenReturn(Optional.of(r));

        assertStatus(() -> sut.saveMemo(1L, "   ", true), HttpStatus.BAD_REQUEST);
        assertThat(r.getAdminMemo()).isEqualTo("old");

        sut.saveMemo(1L, "", false);
        assertThat(r.getAdminMemo()).isNull();
        assertThat(r.getAdminMemoAt()).isNull();
        verifyNoInteractions(notificationService);
    }

    @Test
    void memo_200자_초과는_400() {
        assertStatus(() -> sut.saveMemo(1L, "가".repeat(201), true), HttpStatus.BAD_REQUEST);
    }

    // ───────── restockSuspected ─────────

    @Test
    void 재입고_의심은_재고부족_거절_이후_IN_STOCK_변경() {
        SnackRequest r = req(1L, user, RequestStatus.REJECTED);
        r.setRejectReason(RequestRejectReason.OUT_OF_STOCK);
        r.setRejectedAt(LocalDateTime.of(2026, 11, 30, 0, 0));
        item.setStockStatus(SnackStockStatus.IN_STOCK);
        item.setStockChangedAt(LocalDateTime.of(2026, 12, 1, 0, 0));
        assertThat(SnackRequestService.isRestockSuspected(r)).isTrue();

        item.setStockChangedAt(LocalDateTime.of(2026, 11, 29, 0, 0));
        assertThat(SnackRequestService.isRestockSuspected(r)).isFalse();

        item.setStockChangedAt(LocalDateTime.of(2026, 12, 1, 0, 0));
        r.setRejectReason(RequestRejectReason.POLICY);
        assertThat(SnackRequestService.isRestockSuspected(r)).isFalse();
    }

    // ───────── export ─────────

    @Test
    void csv_셀_인젝션_방지와_인용() {
        assertThat(SnackRequestExportService.csvCell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(SnackRequestExportService.csvCell("+1")).isEqualTo("'+1");
        assertThat(SnackRequestExportService.csvCell("-2")).isEqualTo("'-2");
        assertThat(SnackRequestExportService.csvCell("@cmd")).isEqualTo("'@cmd");
        assertThat(SnackRequestExportService.csvCell("a,b")).isEqualTo("\"a,b\"");
        assertThat(SnackRequestExportService.csvCell("줄\n바꿈")).isEqualTo("\"줄\n바꿈\"");
        assertThat(SnackRequestExportService.csvCell("평범")).isEqualTo("평범");
        assertThat(SnackRequestExportService.csvCell(null)).isEqualTo("");
    }

    @Test
    void csv는_BOM_헤더_KST시각_포함() {
        SnackRequest r = req(5L, user, RequestStatus.PENDING);
        r.setCreatedAt(LocalDateTime.of(2026, 12, 1, 15, 30)); // UTC → KST 2026-12-02 00:30
        r.setAdminMemo("=SUM(A1)");
        user.setNickname("@nick");

        byte[] csv = SnackRequestExportService.toCsv(List.of(r));

        assertThat(csv[0]).isEqualTo((byte) 0xEF);
        assertThat(csv[1]).isEqualTo((byte) 0xBB);
        assertThat(csv[2]).isEqualTo((byte) 0xBF);
        String text = new String(csv, 3, csv.length - 3, StandardCharsets.UTF_8);
        String[] lines = text.split("\r\n");
        assertThat(lines[0]).isEqualTo(SnackRequestExportService.CSV_HEADER);
        assertThat(lines[1]).startsWith("5,PENDING,10,1000001,새우깡,1,2,'@nick,2026-12-02 00:30,,,,,'=SUM(A1),,,UNKNOWN,");
    }

    @Test
    void export_파일명과_형식_검증() {
        assertThat(SnackRequestExportService.fileName("PENDING", SnackRequestExportService.Format.CSV,
                LocalDateTime.of(2026, 12, 1, 15, 5))).isEqualTo("snack-requests-PENDING-20261202-0005.csv");
        assertThat(SnackRequestExportService.normalizeStatus(null)).isEqualTo("PENDING");
        assertThat(SnackRequestExportService.normalizeStatus("all")).isEqualTo("ALL");
        assertStatus(() -> SnackRequestExportService.normalizeStatus("CANCELED"), HttpStatus.BAD_REQUEST);
        assertStatus(() -> SnackRequestExportService.parseFormat("xlsx"), HttpStatus.BAD_REQUEST);
    }

    @Test
    void json_행은_ISO_UTC() {
        SnackRequest r = req(5L, user, RequestStatus.PURCHASED);
        r.setPurchasedAt(LocalDateTime.of(2026, 12, 1, 1, 2, 3));
        assertThat(SnackRequestExportService.toJsonRows(List.of(r))).singleElement().satisfies(row -> {
            assertThat(row.getPurchasedAt()).isEqualTo("2026-12-01T01:02:03.000Z");
            assertThat(row.getSsgUrl()).contains("1000001");
        });
    }

    // ───────── helpers ─────────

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
