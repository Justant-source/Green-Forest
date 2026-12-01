package com.vgc.service.request;

import com.vgc.dto.request.SnackStockCheckResponse;
import com.vgc.entity.RequestRejectReason;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackRequest;
import com.vgc.entity.SnackSsgCategory;
import com.vgc.entity.SnackStockStatus;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.repository.SnackRequestRepository;
import com.vgc.util.AppTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SnackStockCheckServiceTest {

    private static final String LISTING =
            "{\"itemId\":\"A1\",\"soldOutMessage\":\"\",\"isDisableCartButton\":false},"
                    + "{\"itemId\":\"B2\",\"soldOutMessage\":\"품절\",\"isDisableCartButton\":true}";

    @Mock
    private SnackCatalogItemRepository catalogItemRepository;
    @Mock
    private SnackRequestRepository requestRepository;
    @Mock
    private SsgStockPageClient client;

    private SnackStockCheckService sut;

    @BeforeEach
    void setUp() {
        sut = new SnackStockCheckService(catalogItemRepository, requestRepository, client, new SsgItemStockParser()) {
            @Override
            protected void pause(long millis) {
            }
        };
    }

    @Test
    void 앱_API_판정으로_상태가_바뀌면_changedAt과_checkedAt을_저장한다() throws Exception {
        SnackCatalogItem a1 = item(1L, "A1", SnackStockStatus.UNKNOWN);
        SnackCatalogItem b2 = item(2L, "B2", SnackStockStatus.SOLD_OUT);
        LocalDateTime oldChanged = LocalDateTime.of(2026, 10, 1, 0, 0);
        b2.setStockChangedAt(oldChanged);
        when(catalogItemRepository.findAllById(any())).thenReturn(List.of(a1, b2));
        when(catalogItemRepository.findById(1L)).thenReturn(Optional.of(a1));
        when(catalogItemRepository.findById(2L)).thenReturn(Optional.of(b2));
        when(client.fetchAppItemView("A1")).thenReturn(new SsgStockPageClient.Page(200, appJson("N", "Y")));
        when(client.fetchAppItemView("B2")).thenReturn(new SsgStockPageClient.Page(200, appJson("Y", "N")));

        SnackStockCheckResponse res = sut.check(List.of(1L, 2L));

        assertThat(res.checked()).isEqualTo(2);
        SnackStockCheckResponse.Result r1 = res.results().get(0);
        assertThat(r1.stockStatus()).isEqualTo("IN_STOCK");
        assertThat(r1.previousStatus()).isEqualTo("UNKNOWN");
        assertThat(r1.changed()).isTrue();
        assertThat(r1.error()).isNull();
        assertThat(a1.getStockStatus()).isEqualTo(SnackStockStatus.IN_STOCK);
        assertThat(a1.getStockChangedAt()).isNotNull();
        assertThat(a1.getStockCheckedAt()).isNotNull();

        SnackStockCheckResponse.Result r2 = res.results().get(1);
        assertThat(r2.stockStatus()).isEqualTo("SOLD_OUT");
        assertThat(r2.changed()).isFalse();
        assertThat(b2.getStockChangedAt()).isEqualTo(oldChanged);
        assertThat(b2.getStockCheckedAt()).isNotNull();

        verify(client, never()).fetchCategoryListing(any());
        verify(catalogItemRepository, times(2)).save(any(SnackCatalogItem.class));
    }

    @Test
    void 앱_API가_판정_불가면_카테고리_목록으로_판정한다() throws Exception {
        SnackCatalogItem a1 = item(1L, "A1", SnackStockStatus.UNKNOWN);
        SnackCatalogItem b2 = item(2L, "B2", SnackStockStatus.UNKNOWN);
        when(catalogItemRepository.findAllById(any())).thenReturn(List.of(a1, b2));
        when(catalogItemRepository.findById(1L)).thenReturn(Optional.of(a1));
        when(catalogItemRepository.findById(2L)).thenReturn(Optional.of(b2));
        when(client.fetchAppItemView(any())).thenReturn(new SsgStockPageClient.Page(403, "blocked"));
        when(client.fetchCategoryListing(SnackSsgCategory.COOKIE)).thenReturn(new SsgStockPageClient.Page(200, LISTING));

        SnackStockCheckResponse res = sut.check(List.of(1L, 2L));

        assertThat(res.results()).extracting(SnackStockCheckResponse.Result::stockStatus)
                .containsExactly("IN_STOCK", "SOLD_OUT");
        assertThat(res.results()).extracting(SnackStockCheckResponse.Result::error).containsOnlyNulls();
        verify(client, times(1)).fetchCategoryListing(SnackSsgCategory.COOKIE);
    }

    @Test
    void 앱_API와_목록_모두_판정_불가면_저장하지_않고_error로_보고한다() throws Exception {
        SnackCatalogItem c3 = item(3L, "C3", SnackStockStatus.SOLD_OUT);
        when(catalogItemRepository.findAllById(any())).thenReturn(List.of(c3));
        when(client.fetchAppItemView("C3")).thenReturn(new SsgStockPageClient.Page(200,
                "{\"res_code\":\"602\",\"res_message\":\"올바르지 않은 접근 경로입니다.\",\"data\":{}}"));
        when(client.fetchCategoryListing(SnackSsgCategory.COOKIE)).thenReturn(new SsgStockPageClient.Page(200, LISTING));

        SnackStockCheckResponse res = sut.check(List.of(3L));

        SnackStockCheckResponse.Result r = res.results().get(0);
        assertThat(r.stockStatus()).isEqualTo("SOLD_OUT");
        assertThat(r.previousStatus()).isEqualTo("SOLD_OUT");
        assertThat(r.changed()).isFalse();
        assertThat(r.error()).contains("602").contains("카테고리 목록");
        assertThat(c3.getStockCheckedAt()).isNull();
        verify(catalogItemRepository, never()).save(any());
    }

    @Test
    void 자동_대상은_대기_품목과_60일내_품절_거절_품목() throws Exception {
        SnackCatalogItem pending = item(1L, "A1", SnackStockStatus.UNKNOWN);
        SnackCatalogItem recentOos = item(2L, "B2", SnackStockStatus.UNKNOWN);
        SnackCatalogItem oldOos = item(3L, "C3", SnackStockStatus.UNKNOWN);
        SnackCatalogItem policy = item(4L, "D4", SnackStockStatus.UNKNOWN);
        when(requestRepository.findPendingWithItemAndUser()).thenReturn(List.of(request(pending, null, null)));
        LocalDateTime now = AppTime.nowUtc();
        when(requestRepository.findByStatusesWithDetails(anyCollection(), any(Pageable.class))).thenReturn(List.of(
                request(recentOos, RequestRejectReason.OUT_OF_STOCK, now.minusDays(10)),
                request(oldOos, RequestRejectReason.OUT_OF_STOCK, now.minusDays(61)),
                request(policy, RequestRejectReason.POLICY, now.minusDays(1)),
                request(pending, RequestRejectReason.OUT_OF_STOCK, now.minusDays(1))));

        List<SnackCatalogItem> targets = sut.resolveTargets(null);

        assertThat(targets).extracting(SnackCatalogItem::getId).containsExactly(1L, 2L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<RequestStatus>> statuses = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(requestRepository).findByStatusesWithDetails(statuses.capture(), any(Pageable.class));
        assertThat(statuses.getValue()).containsExactly(RequestStatus.REJECTED);
    }

    @Test
    void 명시_대상이_60개를_넘으면_400() {
        List<Long> ids = LongStream.rangeClosed(1, 61).boxed().toList();
        assertThatThrownBy(() -> sut.check(ids))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void 실행_중이면_409() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        SnackCatalogItem a1 = item(1L, "A1", SnackStockStatus.UNKNOWN);
        when(catalogItemRepository.findAllById(any())).thenReturn(List.of(a1));
        when(catalogItemRepository.findById(1L)).thenReturn(Optional.of(a1));
        when(client.fetchAppItemView("A1")).thenAnswer(inv -> {
            entered.countDown();
            release.await();
            return new SsgStockPageClient.Page(200, appJson("N", "Y"));
        });
        AtomicReference<Throwable> firstError = new AtomicReference<>();
        Thread first = new Thread(() -> {
            try {
                sut.check(List.of(1L));
            } catch (Throwable t) {
                firstError.set(t);
            }
        });
        first.start();
        entered.await();

        assertThatThrownBy(() -> sut.check(List.of(1L)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        release.countDown();
        first.join();
        assertThat(firstError.get()).isNull();
    }

    private static SnackCatalogItem item(Long id, String ssgItemId, SnackStockStatus status) {
        SnackCatalogItem item = new SnackCatalogItem();
        item.setId(id);
        item.setSsgItemId(ssgItemId);
        item.setName("상품" + id);
        item.setCategory(SnackSsgCategory.COOKIE);
        item.setStockStatus(status);
        return item;
    }

    private static SnackRequest request(SnackCatalogItem item, RequestRejectReason reason, LocalDateTime rejectedAt) {
        SnackRequest request = new SnackRequest();
        request.setCatalogItem(item);
        request.setRejectReason(reason);
        request.setRejectedAt(rejectedAt);
        return request;
    }

    private static String appJson(String soldOut, String buy) {
        return "{\"res_code\":\"200\",\"res_message\":\"성공\",\"data\":{\"item\":{\"salestrNm\":\"월계점\","
                + "\"itemBuyInfo\":{\"soldOut\":\"" + soldOut + "\",\"unitSoldOut\":\"N\",\"buy\":\"" + buy
                + "\",\"cart\":\"" + buy + "\"}}}}";
    }
}
