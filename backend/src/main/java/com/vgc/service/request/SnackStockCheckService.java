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
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 관리자 수동 SSG 판매 상태 확인.
 *
 * <p>순서: (1) 앱 상품 API(m.apps.ssg.com/appApi/itemView.ssg)로 품목별 판정,
 * (2) 판정 불가면 품목 카테고리의 테마 목록 1페이지(실행 중 카테고리당 1회 캐시)에서 판정.
 * 상품 상세 HTML(itemView.ssg)은 서버 IP 에서 Akamai 403 이라 쓰지 않는다.
 * 판정 불가(UNKNOWN)는 저장하지 않는다. 판정은 비로그인 기본 영업점 기준이다.
 * HTTP 호출이 길어서 전체 트랜잭션을 잡지 않고 품목별로 다시 읽어 저장한다.
 */
@Service
public class SnackStockCheckService {

    public static final int MAX_ITEMS = 60;
    static final int OUT_OF_STOCK_LOOKBACK_DAYS = 60;
    static final long REQUEST_DELAY_MS = 400;

    private final SnackCatalogItemRepository catalogItemRepository;
    private final SnackRequestRepository requestRepository;
    private final SsgStockPageClient client;
    private final SsgItemStockParser parser;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public SnackStockCheckService(SnackCatalogItemRepository catalogItemRepository,
                                  SnackRequestRepository requestRepository,
                                  SsgStockPageClient client,
                                  SsgItemStockParser parser) {
        this.catalogItemRepository = catalogItemRepository;
        this.requestRepository = requestRepository;
        this.client = client;
        this.parser = parser;
    }

    public SnackStockCheckResponse check(List<Long> catalogItemIds) {
        if (!running.compareAndSet(false, true)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 재고 확인이 진행 중입니다.");
        }
        try {
            List<SnackCatalogItem> targets = resolveTargets(catalogItemIds);
            Run run = new Run();
            List<SnackStockCheckResponse.Result> results = new ArrayList<>();
            for (SnackCatalogItem item : targets) {
                results.add(checkOne(item, run));
            }
            return new SnackStockCheckResponse(results.size(), results);
        } finally {
            running.set(false);
        }
    }

    List<SnackCatalogItem> resolveTargets(List<Long> catalogItemIds) {
        Set<Long> ids = new LinkedHashSet<>();
        if (catalogItemIds != null && !catalogItemIds.isEmpty()) {
            for (Long id : catalogItemIds) {
                if (id != null) {
                    ids.add(id);
                }
            }
            if (ids.size() > MAX_ITEMS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "한 번에 최대 " + MAX_ITEMS + "개까지 확인할 수 있습니다.");
            }
            Map<Long, SnackCatalogItem> byId = new LinkedHashMap<>();
            for (SnackCatalogItem item : catalogItemRepository.findAllById(ids)) {
                byId.put(item.getId(), item);
            }
            List<SnackCatalogItem> ordered = new ArrayList<>();
            for (Long id : ids) {
                SnackCatalogItem item = byId.get(id);
                if (item != null) {
                    ordered.add(item);
                }
            }
            return ordered;
        }

        Map<Long, SnackCatalogItem> byId = new LinkedHashMap<>();
        for (SnackRequest request : requestRepository.findPendingWithItemAndUser()) {
            SnackCatalogItem item = request.getCatalogItem();
            byId.putIfAbsent(item.getId(), item);
        }
        LocalDateTime since = AppTime.nowUtc().minusDays(OUT_OF_STOCK_LOOKBACK_DAYS);
        for (SnackRequest request : requestRepository.findByStatusesWithDetails(
                List.of(RequestStatus.REJECTED), PageRequest.of(0, 500))) {
            if (request.getRejectReason() == RequestRejectReason.OUT_OF_STOCK
                    && request.getRejectedAt() != null && !request.getRejectedAt().isBefore(since)) {
                SnackCatalogItem item = request.getCatalogItem();
                byId.putIfAbsent(item.getId(), item);
            }
        }
        List<SnackCatalogItem> all = new ArrayList<>(byId.values());
        return all.size() > MAX_ITEMS ? all.subList(0, MAX_ITEMS) : all;
    }

    private SnackStockCheckResponse.Result checkOne(SnackCatalogItem item, Run run) {
        SnackStockStatus previous = item.getStockStatus() == null ? SnackStockStatus.UNKNOWN : item.getStockStatus();
        String error = null;
        SnackStockStatus judged = SnackStockStatus.UNKNOWN;
        try {
            try {
                SsgStockPageClient.Page page = fetch(run, () -> client.fetchAppItemView(item.getSsgItemId()));
                if (page.ok()) {
                    SsgItemStockParser.AppItemVerdict verdict = parser.parseAppItemView(page.body());
                    judged = verdict.status();
                    error = verdict.error();
                } else {
                    error = "SSG 상품 API HTTP " + page.status();
                }
            } catch (IOException e) {
                error = "SSG 상품 API 요청 실패: " + e.getMessage();
            }
            if (judged == SnackStockStatus.UNKNOWN) {
                judged = judgeFromListing(item, run);
                if (judged == SnackStockStatus.UNKNOWN) {
                    error = (error == null ? "" : error + " · ") + "카테고리 목록에서도 찾지 못했습니다.";
                } else {
                    error = null;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "SSG 요청이 중단되었습니다.";
        }

        if (judged == SnackStockStatus.UNKNOWN) {
            return result(item, previous, previous, false, error);
        }
        boolean changed = save(item.getId(), judged);
        return result(item, judged, previous, changed, null);
    }

    private SnackStockStatus judgeFromListing(SnackCatalogItem item, Run run) throws InterruptedException {
        SnackSsgCategory category = item.getCategory() == null ? SnackSsgCategory.SNACK : item.getCategory();
        Optional<String> html = run.listings.get(category);
        if (html == null) {
            try {
                SsgStockPageClient.Page page = fetch(run, () -> client.fetchCategoryListing(category));
                html = page.ok() ? Optional.of(page.body()) : Optional.empty();
            } catch (IOException e) {
                html = Optional.empty();
            }
            run.listings.put(category, html);
        }
        return html.map(body -> parser.parse(body, item.getSsgItemId())).orElse(SnackStockStatus.UNKNOWN);
    }

    /** 실제 저장 직전에 다시 읽어 다른 관리자 변경(기본 주문 수량 등)을 덮어쓰지 않는다. */
    private boolean save(Long catalogItemId, SnackStockStatus judged) {
        SnackCatalogItem fresh = catalogItemRepository.findById(catalogItemId).orElse(null);
        if (fresh == null) {
            return false;
        }
        LocalDateTime now = AppTime.nowUtc();
        boolean changed = fresh.getStockStatus() != judged;
        if (changed) {
            fresh.setStockStatus(judged);
            fresh.setStockChangedAt(now);
        }
        fresh.setStockCheckedAt(now);
        catalogItemRepository.save(fresh);
        return changed;
    }

    private SsgStockPageClient.Page fetch(Run run, PageFetcher fetcher) throws IOException, InterruptedException {
        if (run.requests > 0) {
            pause(REQUEST_DELAY_MS);
        }
        run.requests++;
        return fetcher.fetch();
    }

    /** 테스트에서 지연을 없애기 위해 오버라이드한다. */
    protected void pause(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }

    private static SnackStockCheckResponse.Result result(SnackCatalogItem item, SnackStockStatus status,
                                                         SnackStockStatus previous, boolean changed, String error) {
        return new SnackStockCheckResponse.Result(item.getId(), item.getSsgItemId(), item.getName(),
                status.name(), previous.name(), changed, error);
    }

    @FunctionalInterface
    private interface PageFetcher {
        SsgStockPageClient.Page fetch() throws IOException, InterruptedException;
    }

    private static final class Run {
        private final Map<SnackSsgCategory, Optional<String>> listings = new EnumMap<>(SnackSsgCategory.class);
        private int requests;
    }
}
