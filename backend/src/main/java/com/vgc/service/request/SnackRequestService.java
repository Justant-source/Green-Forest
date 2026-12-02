package com.vgc.service.request;

import com.vgc.util.AppTime;
import com.vgc.dto.request.AdminSnackCatalogItemResponse;
import com.vgc.dto.request.AdminSnackRequestResponse;
import com.vgc.dto.request.SnackCatalogCardResponse;
import com.vgc.dto.request.SnackBulkActionRequest;
import com.vgc.dto.request.SnackBulkActionResponse;
import com.vgc.dto.request.SnackGroupedPendingResponse;
import com.vgc.dto.request.SnackOrderBatchInput;
import com.vgc.dto.request.SnackOrderBatchResponse;
import com.vgc.dto.request.SnackRequestResponse;
import com.vgc.dto.request.SnackSsgCategoryResponse;
import com.vgc.entity.NotificationType;
import com.vgc.entity.RequestKind;
import com.vgc.entity.RequestRejectReason;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackOrderBatch;
import com.vgc.entity.SnackOrderBatchItem;
import com.vgc.entity.SnackRequest;
import com.vgc.entity.SnackSsgCategory;
import com.vgc.entity.SnackStockStatus;
import com.vgc.entity.User;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.repository.SnackOrderBatchRepository;
import com.vgc.repository.SnackRequestRepository;
import com.vgc.service.NotificationService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class SnackRequestService {

    private static final String DUPLICATE_PENDING_MESSAGE = "이미 요청한 상품입니다. 수량을 변경하세요.";
    private static final String OTHER_NOTE_REQUIRED = "기타는 사유를 입력하세요.";
    private static final String EMPTY_GROUP_MESSAGE = "대기 중인 요청이 없습니다.";
    private static final String PURCHASE_TITLE = "간식 구매 완료";
    private static final String REJECT_TITLE = "간식 요청 거절";
    private static final String RESTORE_PENDING_TITLE = "간식 신청 다시 대기";
    private static final String MEMO_TITLE = "간식 신청 메모";
    static final String ALREADY_PENDING_MESSAGE = "이미 대기 중인 신청이 있어요";
    static final String NOT_PENDING_SKIP = "대기 중인 신청이 아니에요";
    static final String NOT_REJECTED_SKIP = "거절된 신청이 아니에요";
    static final String NOT_FOUND_SKIP = "요청을 찾을 수 없습니다.";

    /** 일괄 처리 1회 최대 건수. */
    public static final int BULK_LIMIT = 500;
    /** 처리 이력 조회 상한. */
    public static final int HISTORY_LIMIT = 500;
    public static final int MEMO_MAX = 200;
    public static final int DEFAULT_ORDER_QTY_MIN = 1;
    public static final int DEFAULT_ORDER_QTY_MAX = 50;
    private static final int ORDER_QTY_MAX = 999;
    private static final int SSG_ORDER_NO_MAX = 40;
    private static final int BATCH_MEMO_MAX = 200;

    public enum BulkAction { PURCHASE, REJECT, RESTORE_PENDING }

    private final SnackCatalogItemRepository catalogItemRepository;
    private final SnackRequestRepository snackRequestRepository;
    private final NotificationService notificationService;
    private final SnackOrderBatchRepository orderBatchRepository;

    public SnackRequestService(SnackCatalogItemRepository catalogItemRepository,
                               SnackRequestRepository snackRequestRepository,
                               NotificationService notificationService,
                               SnackOrderBatchRepository orderBatchRepository) {
        this.catalogItemRepository = catalogItemRepository;
        this.snackRequestRepository = snackRequestRepository;
        this.notificationService = notificationService;
        this.orderBatchRepository = orderBatchRepository;
    }

    @Transactional(readOnly = true)
    public List<SnackSsgCategoryResponse> listCategories() {
        return Arrays.stream(SnackSsgCategory.values())
                .map(c -> new SnackSsgCategoryResponse(c.name(), c.getLabel()))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<SnackSsgCategoryResponse> listVisibleCategories() {
        List<SnackSsgCategory> found = catalogItemRepository.findVisibleCategories();
        Set<SnackSsgCategory> visible = new HashSet<>(found == null ? List.of() : found);
        return Arrays.stream(SnackSsgCategory.values())
                .filter(visible::contains)
                .map(c -> new SnackSsgCategoryResponse(c.name(), c.getLabel()))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Page<SnackCatalogCardResponse> listCatalog(User user, String q, boolean requestedOnly,
                                                      SnackSsgCategory category, Pageable pageable) {
        String query = q == null ? "" : q.trim();
        Map<Long, Integer> pendingByItem = pendingQtyByItem();
        Map<Long, SnackRequest> mineByItem = myPendingByItem(user.getId());

        if (!requestedOnly) {
            Page<SnackCatalogItem> page = catalogItemRepository.findVisibleCatalog(
                    query, category, defaultDisplayOrder(pageable));
            return page.map(item -> toCard(item, pendingByItem, mineByItem));
        }

        List<SnackCatalogItem> filtered = new ArrayList<>(
                catalogItemRepository.findRequestedCatalog(query, category, Pageable.unpaged()).getContent());
        filtered.sort(Comparator
                .comparingInt((SnackCatalogItem item) -> pendingByItem.getOrDefault(item.getId(), 0))
                .reversed()
                .thenComparingInt(SnackCatalogItem::getDisplayOrder));

        Pageable resultPageable = PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                Sort.by(Sort.Order.desc("pendingQty"), Sort.Order.asc("displayOrder")));
        int start = (int) resultPageable.getOffset();
        List<SnackCatalogItem> slice;
        if (start >= filtered.size()) {
            slice = List.of();
        } else {
            int end = Math.min(start + resultPageable.getPageSize(), filtered.size());
            slice = filtered.subList(start, end);
        }
        return new PageImpl<>(slice, resultPageable, filtered.size())
                .map(item -> toCard(item, pendingByItem, mineByItem));
    }

    @Transactional
    public SnackRequest create(User user, Long catalogItemId, int quantity) {
        SnackCatalogItem item = catalogItemRepository.findById(catalogItemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다."));
        validateQuantity(quantity);
        if (!item.isAvailable()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재 신청할 수 없는 상품입니다.");
        }
        Optional<SnackRequest> existing = snackRequestRepository
                .findByUserIdAndCatalogItemIdAndStatus(user.getId(), catalogItemId, RequestStatus.PENDING);
        if (existing.isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE_PENDING_MESSAGE);
        }
        if (item.isHiddenFromUsers()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "숨김 처리된 상품입니다.");
        }
        if (item.getStockStatus() == SnackStockStatus.SOLD_OUT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SSG에서 품절된 상품입니다.");
        }

        SnackRequest request = new SnackRequest();
        request.setUser(user);
        request.setCatalogItem(item);
        request.setQuantity(1);
        request.setStatus(RequestStatus.PENDING);
        try {
            return snackRequestRepository.save(request);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE_PENDING_MESSAGE);
        }
    }

    @Transactional
    public SnackRequest updateQuantity(User user, Long requestId, int quantity) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "간식 수량은 변경할 수 없습니다.");
    }

    @Transactional
    public void cancel(User user, Long requestId) {
        SnackRequest request = requireOwnPending(user, requestId);
        snackRequestRepository.delete(request);
    }

    @Transactional(readOnly = true)
    public List<SnackRequestResponse> listMine(User user) {
        List<SnackRequest> pending = snackRequestRepository
                .findByUserIdAndStatusOrderByCreatedAtDesc(user.getId(), RequestStatus.PENDING);
        List<SnackRequest> rest = snackRequestRepository
                .findTop20ByUserIdAndStatusNotOrderByCreatedAtDesc(user.getId(), RequestStatus.PENDING);

        List<SnackRequestResponse> out = new ArrayList<>();
        for (SnackRequest r : pending) {
            out.add(toResponse(r));
        }
        for (SnackRequest r : rest) {
            out.add(toResponse(r));
        }
        return out;
    }

    @Transactional
    public int purchaseAllPendingForItem(Long catalogItemId) {
        List<SnackRequest> pending = snackRequestRepository
                .findByCatalogItemIdAndStatus(catalogItemId, RequestStatus.PENDING);
        if (pending.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, EMPTY_GROUP_MESSAGE);
        }
        LocalDateTime now = AppTime.nowUtc();
        for (SnackRequest request : pending) {
            markPurchased(request, now);
            snackRequestRepository.save(request);
            notifyPurchased(request);
        }
        return pending.size();
    }

    @Transactional
    public void purchaseOne(Long requestId) {
        SnackRequest request = requirePendingForAdmin(requestId);
        markPurchased(request, AppTime.nowUtc());
        snackRequestRepository.save(request);
        notifyPurchased(request);
    }

    @Transactional
    public void rejectOne(Long requestId, RequestRejectReason reason, String note) {
        SnackRequest request = requirePendingForAdmin(requestId);
        String storedNote = resolveRejectNote(reason, note);
        request.setStatus(RequestStatus.REJECTED);
        request.setRejectReason(reason);
        request.setRejectNote(storedNote);
        request.setRejectedAt(AppTime.nowUtc());
        request.setPendingOwnerId(null);
        snackRequestRepository.save(request);
        notifyRejected(request);
    }

    @Transactional
    public void rejectPurchased(Long requestId, RequestRejectReason reason, String note) {
        SnackRequest request = snackRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "요청을 찾을 수 없습니다."));
        if (request.getStatus() != RequestStatus.PURCHASED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "구매 완료 상태의 요청만 거절로 변경할 수 있습니다.");
        }
        String storedNote = resolveRejectNote(reason, note);
        request.setStatus(RequestStatus.REJECTED);
        request.setRejectReason(reason);
        request.setRejectNote(storedNote);
        request.setRejectedAt(AppTime.nowUtc());
        request.setPurchasedAt(null);
        request.setPendingOwnerId(null);
        snackRequestRepository.save(request);
        notifyRejected(request);
    }

    @Transactional
    public int rejectAllPendingForItem(Long catalogItemId, RequestRejectReason reason, String note) {
        String storedNote = resolveRejectNote(reason, note);
        List<SnackRequest> pending = snackRequestRepository
                .findByCatalogItemIdAndStatus(catalogItemId, RequestStatus.PENDING);
        if (pending.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, EMPTY_GROUP_MESSAGE);
        }
        LocalDateTime now = AppTime.nowUtc();
        for (SnackRequest request : pending) {
            request.setStatus(RequestStatus.REJECTED);
            request.setRejectReason(reason);
            request.setRejectNote(storedNote);
            request.setRejectedAt(now);
            request.setPendingOwnerId(null);
            snackRequestRepository.save(request);
            notifyRejected(request);
        }
        return pending.size();
    }

    @Transactional(readOnly = true)
    public List<SnackGroupedPendingResponse> listGroupedPending() {
        List<SnackRequest> pending = snackRequestRepository.findPendingWithItemAndUser();
        Map<Long, SnackGroupedPendingResponse> byItem = new LinkedHashMap<>();
        for (SnackRequest request : pending) {
            SnackCatalogItem item = request.getCatalogItem();
            if (item == null) {
                continue;
            }
            SnackGroupedPendingResponse group = byItem.get(item.getId());
            if (group == null) {
                group = new SnackGroupedPendingResponse();
                group.setCatalogItemId(item.getId());
                group.setName(item.getName());
                group.setImageUrl(item.getImageUrl());
                group.setSsgUrl(SsgSnackCatalogParser.itemViewUrl(item.getSsgItemId()));
                group.setAvailable(item.isAvailable());
                group.setHiddenFromUsers(item.isHiddenFromUsers());
                group.setSsgItemId(item.getSsgItemId());
                group.setDefaultOrderQty(item.getDefaultOrderQty());
                group.setStockStatus(stockStatusName(item));
                group.setStockCheckedAt(iso(item.getStockCheckedAt()));
                byItem.put(item.getId(), group);
            }
            SnackGroupedPendingResponse.Line line = new SnackGroupedPendingResponse.Line();
            line.setId(request.getId());
            line.setUserId(request.getUser() != null ? request.getUser().getId() : null);
            line.setNickname(request.getUser() != null ? request.getUser().getNickname() : null);
            line.setUserName(request.getUser() != null ? request.getUser().getName() : null);
            line.setQuantity(request.getQuantity());
            line.setCreatedAt(iso(request.getCreatedAt()));
            group.getLines().add(line);
            group.setTotalQty(group.getTotalQty() + request.getQuantity());
            group.setRequesterCount(group.getLines().size());
            group.setSuggestedOrderQty(suggestedOrderQty(group.getTotalQty(), group.getDefaultOrderQty()));
        }
        List<SnackGroupedPendingResponse> out = new ArrayList<>(byItem.values());
        out.sort(Comparator
                .comparingInt(SnackGroupedPendingResponse::getTotalQty).reversed()
                .thenComparing(SnackGroupedPendingResponse::getName, Comparator.nullsLast(String::compareTo)));
        return out;
    }

    @Transactional(readOnly = true)
    public List<AdminSnackRequestResponse> listHistory() {
        return listHistory(null);
    }

    /** 처리 이력. status = PURCHASED | REJECTED | ALL(기본). 최신 처리 순 최대 {@link #HISTORY_LIMIT}건. */
    @Transactional(readOnly = true)
    public List<AdminSnackRequestResponse> listHistory(String status) {
        Collection<RequestStatus> statuses = parseHistoryStatuses(status);
        List<SnackRequest> rows = snackRequestRepository.findByStatusesWithDetails(
                statuses, PageRequest.of(0, HISTORY_LIMIT));
        List<AdminSnackRequestResponse> out = new ArrayList<>();
        for (SnackRequest request : rows) {
            out.add(toAdminHistory(request));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Page<AdminSnackCatalogItemResponse> listAdminCatalog(String q, boolean includeUnavailable,
                                                               SnackSsgCategory category, Pageable pageable) {
        String query = q == null ? "" : q.trim();
        Pageable effective = defaultDisplayOrder(pageable);
        Map<Long, Integer> pendingByItem = pendingQtyByItem();
        return catalogItemRepository.findAdminCatalog(query, includeUnavailable, category, effective)
                .map(item -> toAdminItem(item, pendingByItem));
    }

    public SnackRequestResponse toResponse(SnackRequest request) {
        SnackCatalogItem item = request.getCatalogItem();
        RequestRejectReason reason = request.getRejectReason();
        SnackRequestResponse response = new SnackRequestResponse();
        response.setId(request.getId());
        response.setCatalogItemId(item != null ? item.getId() : null);
        response.setName(item != null ? item.getName() : null);
        response.setImageUrl(item != null ? item.getImageUrl() : null);
        response.setSsgUrl(item != null ? SsgSnackCatalogParser.itemViewUrl(item.getSsgItemId()) : null);
        response.setQuantity(request.getQuantity());
        response.setStatus(request.getStatus());
        response.setRejectReason(reason);
        response.setRejectReasonLabel(reason != null ? reason.getLabel() : null);
        response.setRejectNote(request.getRejectNote());
        response.setCreatedAt(iso(request.getCreatedAt()));
        response.setPurchasedAt(iso(request.getPurchasedAt()));
        response.setRejectedAt(iso(request.getRejectedAt()));
        response.setAdminMemo(request.getAdminMemo());
        response.setAdminMemoAt(iso(request.getAdminMemoAt()));
        return response;
    }

    private AdminSnackRequestResponse toAdminHistory(SnackRequest request) {
        AdminSnackRequestResponse response = new AdminSnackRequestResponse();
        SnackRequestResponse base = toResponse(request);
        response.setId(base.getId());
        response.setCatalogItemId(base.getCatalogItemId());
        response.setName(base.getName());
        response.setImageUrl(base.getImageUrl());
        response.setSsgUrl(base.getSsgUrl());
        response.setQuantity(base.getQuantity());
        response.setStatus(base.getStatus());
        response.setRejectReason(base.getRejectReason());
        response.setRejectReasonLabel(base.getRejectReasonLabel());
        response.setRejectNote(base.getRejectNote());
        response.setCreatedAt(base.getCreatedAt());
        response.setPurchasedAt(base.getPurchasedAt());
        response.setRejectedAt(base.getRejectedAt());
        User user = request.getUser();
        response.setUserId(user != null ? user.getId() : null);
        response.setNickname(user != null ? user.getNickname() : null);
        response.setUserName(user != null ? user.getName() : null);
        response.setAdminMemo(request.getAdminMemo());
        response.setAdminMemoAt(iso(request.getAdminMemoAt()));
        response.setOrderBatchId(request.getOrderBatch() != null ? request.getOrderBatch().getId() : null);
        SnackCatalogItem item = request.getCatalogItem();
        response.setSsgItemId(item != null ? item.getSsgItemId() : null);
        response.setStockStatus(item != null ? stockStatusName(item) : null);
        response.setStockCheckedAt(item != null ? iso(item.getStockCheckedAt()) : null);
        response.setRestockSuspected(isRestockSuspected(request));
        return response;
    }

    private SnackRequest requireOwnPending(User user, Long requestId) {
        SnackRequest request = snackRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "요청을 찾을 수 없습니다."));
        if (request.getUser() == null || !user.getId().equals(request.getUser().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "본인 요청만 변경할 수 있습니다.");
        }
        if (request.getStatus() != RequestStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "대기 중인 요청만 처리할 수 있습니다.");
        }
        return request;
    }

    private SnackRequest requirePendingForAdmin(Long requestId) {
        SnackRequest request = snackRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "요청을 찾을 수 없습니다."));
        if (request.getStatus() != RequestStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리된 요청입니다.");
        }
        return request;
    }

    private void validateQuantity(int quantity) {
        if (quantity != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "간식은 1인당 1개만 요청할 수 있습니다.");
        }
    }

    private String resolveRejectNote(RequestRejectReason reason, String note) {
        if (reason == RequestRejectReason.OTHER) {
            String trimmed = note == null ? "" : note.trim();
            if (trimmed.isEmpty() || trimmed.length() > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, OTHER_NOTE_REQUIRED);
            }
            return trimmed;
        }
        // OTHER 외 사유(재고부족 등)도 선택 메모를 저장한다. 비어 있으면 null.
        String trimmed = note == null ? "" : note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "거절 메모는 100자 이내로 입력해 주세요.");
        }
        return trimmed;
    }

    private void markPurchased(SnackRequest request, LocalDateTime now) {
        request.setStatus(RequestStatus.PURCHASED);
        request.setPurchasedAt(now);
        request.setPendingOwnerId(null);
    }

    private void notifyPurchased(SnackRequest request) {
        notifyPurchased(request, null);
    }

    private void notifyPurchased(SnackRequest request, String memo) {
        SnackCatalogItem item = request.getCatalogItem();
        String name = item != null ? item.getName() : "";
        String body = withMemo(name + " " + request.getQuantity() + "개", memo);
        notificationService.createNotification(
                request.getUser(), NotificationType.REQUEST, PURCHASE_TITLE, body,
                null, RequestKind.SNACK);
    }

    private void notifyRejected(SnackRequest request) {
        SnackCatalogItem item = request.getCatalogItem();
        String name = item != null ? item.getName() : "";
        RequestRejectReason reason = request.getRejectReason();
        String label = reason != null ? reason.getLabel() : "";
        StringBuilder body = new StringBuilder();
        body.append(name).append(" · ").append(label);
        if (request.getRejectNote() != null && !request.getRejectNote().isBlank()) {
            body.append(" · ").append(request.getRejectNote());
        }
        notificationService.createNotification(
                request.getUser(), NotificationType.REQUEST, REJECT_TITLE, body.toString(),
                null, RequestKind.SNACK);
    }

    // ───────── 주문 연동: 기본 주문 수량 · 일괄 처리 · 복구 · 메모 · 주문 회차 ─────────

    /** 권장 주문 수량 = max(대기 신청 합계, 품목 기본 주문 수량). */
    public static int suggestedOrderQty(int totalQty, int defaultOrderQty) {
        return Math.max(totalQty, defaultOrderQty);
    }

    /**
     * 거절(재고부족) 이후 판매 상태가 IN_STOCK 으로 바뀌었는지.
     * status REJECTED · rejectReason OUT_OF_STOCK · stockStatus IN_STOCK · stockChangedAt &gt; rejectedAt.
     */
    public static boolean isRestockSuspected(SnackRequest request) {
        SnackCatalogItem item = request.getCatalogItem();
        if (item == null || request.getStatus() != RequestStatus.REJECTED
                || request.getRejectReason() != RequestRejectReason.OUT_OF_STOCK
                || item.getStockStatus() != SnackStockStatus.IN_STOCK
                || item.getStockChangedAt() == null || request.getRejectedAt() == null) {
            return false;
        }
        return item.getStockChangedAt().isAfter(request.getRejectedAt());
    }

    @Transactional
    public void updateDefaultOrderQty(Long catalogItemId, Integer defaultOrderQty) {
        if (defaultOrderQty == null || defaultOrderQty < DEFAULT_ORDER_QTY_MIN
                || defaultOrderQty > DEFAULT_ORDER_QTY_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "기본 주문 수량은 1~50 사이로 입력하세요.");
        }
        SnackCatalogItem item = catalogItemRepository.findById(catalogItemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다."));
        item.setDefaultOrderQty(defaultOrderQty);
        catalogItemRepository.save(item);
    }

    /**
     * 일괄 처리. PURCHASE/REJECT 는 PENDING 만, RESTORE_PENDING 은 REJECTED 만 처리하고 나머지는 skipped 로 돌려준다.
     * 한 트랜잭션. PURCHASE 에 batch 가 있으면 처리된 신청으로 주문 회차를 만든다.
     */
    @Transactional
    public SnackBulkActionResponse bulk(User admin, SnackBulkActionRequest body) {
        return bulk(admin, body, false);
    }

    /**
     * dryRun=true: 같은 검증과 대상 산정을 수행하고 affected 만 채운다. 저장·알림·회차 생성은 하지 않으며 batchId 는 null.
     * 외부 호출이나 비동기 이벤트가 없어 트랜잭션 롤백에 의존하지 않고 변경 단계를 건너뛴다.
     */
    @Transactional
    public SnackBulkActionResponse bulk(User admin, SnackBulkActionRequest body, boolean dryRun) {
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 본문이 필요합니다.");
        }
        BulkAction action = parseBulkAction(body.getAction());
        List<Long> requestIds = distinctIds(body.getRequestIds());
        List<Long> catalogItemIds = action == BulkAction.RESTORE_PENDING
                ? List.of() : distinctIds(body.getCatalogItemIds());
        if (requestIds.isEmpty() && catalogItemIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "처리할 신청을 선택하세요.");
        }
        if (requestIds.size() > BULK_LIMIT || catalogItemIds.size() > BULK_LIMIT) {
            throw bulkLimitExceeded();
        }
        RequestRejectReason reason = body.getRejectReason();
        String rejectNote = null;
        if (action == BulkAction.REJECT) {
            if (reason == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "거절 사유를 선택하세요.");
            }
            rejectNote = resolveRejectNote(reason, body.getRejectNote());
        }
        SnackOrderBatch draftBatch = null;
        Map<Long, Integer> requestedOrderQty = Map.of();
        if (action == BulkAction.PURCHASE && body.getBatch() != null) {
            draftBatch = new SnackOrderBatch();
            applyBatchFields(draftBatch, body.getBatch());
            draftBatch.setCreatedBy(admin);
            requestedOrderQty = orderQtyByItem(body.getBatch().getItems());
        }

        SnackBulkActionResponse response = new SnackBulkActionResponse();
        Map<Long, SnackRequest> targets = new LinkedHashMap<>();
        if (!requestIds.isEmpty()) {
            Map<Long, SnackRequest> found = new HashMap<>();
            for (SnackRequest r : snackRequestRepository.findAllWithDetailsByIdIn(requestIds)) {
                found.put(r.getId(), r);
            }
            for (Long id : requestIds) {
                SnackRequest r = found.get(id);
                if (r == null) {
                    response.getSkipped().add(new SnackBulkActionResponse.Skipped(id, NOT_FOUND_SKIP));
                } else {
                    targets.put(id, r);
                }
            }
        }
        for (Long catalogItemId : catalogItemIds) {
            for (SnackRequest r : snackRequestRepository
                    .findByCatalogItemIdAndStatus(catalogItemId, RequestStatus.PENDING)) {
                targets.putIfAbsent(r.getId(), r);
            }
        }
        if (targets.size() > BULK_LIMIT) {
            throw bulkLimitExceeded();
        }

        RequestStatus required = action == BulkAction.RESTORE_PENDING ? RequestStatus.REJECTED : RequestStatus.PENDING;
        String wrongStatusReason = action == BulkAction.RESTORE_PENDING ? NOT_REJECTED_SKIP : NOT_PENDING_SKIP;
        List<SnackRequest> eligible = new ArrayList<>();
        Set<String> restoredKeys = new HashSet<>();
        for (SnackRequest r : targets.values()) {
            if (r.getStatus() != required) {
                response.getSkipped().add(new SnackBulkActionResponse.Skipped(r.getId(), wrongStatusReason));
                continue;
            }
            if (action == BulkAction.RESTORE_PENDING) {
                String key = pendingKey(r);
                if (restoredKeys.contains(key) || hasOtherPending(r)) {
                    response.getSkipped().add(new SnackBulkActionResponse.Skipped(r.getId(), ALREADY_PENDING_MESSAGE));
                    continue;
                }
                restoredKeys.add(key);
            }
            eligible.add(r);
        }

        if (dryRun) {
            response.setAffected(eligible.size());
            return response;
        }

        LocalDateTime now = AppTime.nowUtc();
        SnackOrderBatch savedBatch = null;
        if (draftBatch != null && !eligible.isEmpty()) {
            savedBatch = saveNewBatch(draftBatch, eligible, requestedOrderQty);
            response.setBatchId(savedBatch.getId());
        }
        for (SnackRequest r : eligible) {
            switch (action) {
                case PURCHASE -> {
                    markPurchased(r, now);
                    if (savedBatch != null) {
                        r.setOrderBatch(savedBatch);
                    }
                    snackRequestRepository.save(r);
                    notifyPurchased(r);
                }
                case REJECT -> {
                    applyReject(r, reason, rejectNote, now);
                    snackRequestRepository.save(r);
                    notifyRejected(r);
                }
                case RESTORE_PENDING -> {
                    applyRestorePending(r);
                    snackRequestRepository.save(r);
                    notifyRestoredPending(r, null);
                }
            }
        }
        response.setAffected(eligible.size());
        return response;
    }

    /** 거절된 신청을 대기(PENDING) 또는 구매 완료(PURCHASED)로 되돌린다. */
    @Transactional
    public void restore(Long requestId, String target, String memo) {
        RequestStatus to = parseRestoreTarget(target);
        String trimmedMemo = normalizeMemo(memo);
        SnackRequest request = snackRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "요청을 찾을 수 없습니다."));
        if (request.getStatus() != RequestStatus.REJECTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "거절된 신청만 복구할 수 있어요.");
        }
        LocalDateTime now = AppTime.nowUtc();
        if (trimmedMemo != null) {
            request.setAdminMemo(trimmedMemo);
            request.setAdminMemoAt(now);
        }
        if (to == RequestStatus.PENDING) {
            if (hasOtherPending(request)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, ALREADY_PENDING_MESSAGE);
            }
            applyRestorePending(request);
            try {
                snackRequestRepository.saveAndFlush(request);
            } catch (DataIntegrityViolationException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, ALREADY_PENDING_MESSAGE);
            }
            notifyRestoredPending(request, trimmedMemo);
            return;
        }
        markPurchased(request, now);
        clearReject(request);
        snackRequestRepository.save(request);
        notifyPurchased(request, trimmedMemo);
    }

    /**
     * 관리자 메모 저장(상태 무관). notify 기본 true 면 신청자에게 알림.
     * 빈 메모 + notify=false 는 메모 삭제.
     */
    @Transactional
    public void saveMemo(Long requestId, String memo, Boolean notify) {
        boolean sendNotification = notify == null || notify;
        String trimmed = normalizeMemo(memo);
        SnackRequest request = snackRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "요청을 찾을 수 없습니다."));
        if (trimmed == null) {
            if (sendNotification) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "메모를 입력하세요.");
            }
            request.setAdminMemo(null);
            request.setAdminMemoAt(null);
            snackRequestRepository.save(request);
            return;
        }
        request.setAdminMemo(trimmed);
        request.setAdminMemoAt(AppTime.nowUtc());
        snackRequestRepository.save(request);
        if (sendNotification) {
            SnackCatalogItem item = request.getCatalogItem();
            String name = item != null ? item.getName() : "";
            notificationService.createNotification(
                    request.getUser(), NotificationType.REQUEST, MEMO_TITLE, name + " · " + trimmed,
                    null, RequestKind.SNACK);
        }
    }

    @Transactional(readOnly = true)
    public List<SnackOrderBatchResponse> listBatches(int limit) {
        int size = Math.min(Math.max(limit, 1), 200);
        List<Long> ids = orderBatchRepository.findRecentIds(PageRequest.of(0, size));
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Map<Long, SnackOrderBatch> byId = new HashMap<>();
        for (SnackOrderBatch b : orderBatchRepository.findWithItemsByIdIn(ids)) {
            byId.put(b.getId(), b);
        }
        Map<Long, Long> counts = new HashMap<>();
        List<Object[]> rows = snackRequestRepository.countByOrderBatchIds(ids);
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] != null) {
                    counts.put(((Number) row[0]).longValue(), row[1] == null ? 0L : ((Number) row[1]).longValue());
                }
            }
        }
        List<SnackOrderBatchResponse> out = new ArrayList<>();
        for (Long id : ids) {
            SnackOrderBatch b = byId.get(id);
            if (b != null) {
                out.add(toBatchResponse(b, counts.getOrDefault(id, 0L)));
            }
        }
        return out;
    }

    /** 주문 회차 부분 수정. null 필드는 유지, 문자열 필드의 빈 값은 비운다. */
    @Transactional
    public void updateBatch(Long batchId, SnackOrderBatchInput input) {
        if (input == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 본문이 필요합니다.");
        }
        SnackOrderBatch batch = orderBatchRepository.findById(batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 회차를 찾을 수 없습니다."));
        Map<Long, Integer> orderQty = orderQtyByItem(input.getItems());
        applyBatchFields(batch, input);
        for (Map.Entry<Long, Integer> e : orderQty.entrySet()) {
            SnackOrderBatchItem target = null;
            for (SnackOrderBatchItem bi : batch.getItems()) {
                if (bi.getCatalogItem() != null && e.getKey().equals(bi.getCatalogItem().getId())) {
                    target = bi;
                    break;
                }
            }
            if (target == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "회차에 없는 품목입니다.");
            }
            target.setOrderQty(e.getValue());
        }
        orderBatchRepository.save(batch);
    }

    /** 이미 구매 완료된 신청을 회차에 연결한다. 다른 회차에 연결된 신청은 건너뛴다. */
    @Transactional
    public SnackBulkActionResponse attachToBatch(Long batchId, List<Long> requestIdsRaw) {
        List<Long> requestIds = distinctIds(requestIdsRaw);
        if (requestIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "처리할 신청을 선택하세요.");
        }
        if (requestIds.size() > BULK_LIMIT) {
            throw bulkLimitExceeded();
        }
        SnackOrderBatch batch = orderBatchRepository.findById(batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 회차를 찾을 수 없습니다."));
        Map<Long, SnackRequest> found = new HashMap<>();
        for (SnackRequest r : snackRequestRepository.findAllWithDetailsByIdIn(requestIds)) {
            found.put(r.getId(), r);
        }
        SnackBulkActionResponse response = new SnackBulkActionResponse();
        response.setBatchId(batch.getId());
        int affected = 0;
        for (Long id : requestIds) {
            SnackRequest r = found.get(id);
            String skip = null;
            if (r == null) {
                skip = NOT_FOUND_SKIP;
            } else if (r.getStatus() != RequestStatus.PURCHASED) {
                skip = "구매 완료된 신청만 연결할 수 있어요";
            } else if (r.getOrderBatch() != null) {
                skip = batch.getId() != null && batch.getId().equals(r.getOrderBatch().getId())
                        ? "이미 이 회차에 연결돼 있어요" : "이미 다른 회차에 연결돼 있어요";
            }
            if (skip != null) {
                response.getSkipped().add(new SnackBulkActionResponse.Skipped(id, skip));
                continue;
            }
            addToBatchItems(batch, r);
            r.setOrderBatch(batch);
            snackRequestRepository.save(r);
            affected++;
        }
        if (affected > 0) {
            orderBatchRepository.save(batch);
        }
        response.setAffected(affected);
        return response;
    }

    private SnackOrderBatch saveNewBatch(SnackOrderBatch batch, List<SnackRequest> purchased,
                                         Map<Long, Integer> requestedOrderQty) {
        for (SnackRequest r : purchased) {
            addToBatchItems(batch, r);
        }
        for (SnackOrderBatchItem bi : batch.getItems()) {
            Integer explicit = requestedOrderQty.get(bi.getCatalogItem().getId());
            if (explicit != null) {
                bi.setOrderQty(explicit);
            }
        }
        return orderBatchRepository.save(batch);
    }

    /** 신청 수량을 회차 품목에 더한다. 새 품목의 주문 수량은 권장 주문 수량. */
    private void addToBatchItems(SnackOrderBatch batch, SnackRequest request) {
        SnackCatalogItem item = request.getCatalogItem();
        SnackOrderBatchItem target = null;
        for (SnackOrderBatchItem bi : batch.getItems()) {
            if (bi.getCatalogItem() != null && bi.getCatalogItem().getId().equals(item.getId())) {
                target = bi;
                break;
            }
        }
        if (target == null) {
            target = new SnackOrderBatchItem();
            target.setBatch(batch);
            target.setCatalogItem(item);
            target.setRequestedQty(request.getQuantity());
            target.setOrderQty(suggestedOrderQty(request.getQuantity(), item.getDefaultOrderQty()));
            batch.getItems().add(target);
            return;
        }
        target.setRequestedQty(target.getRequestedQty() + request.getQuantity());
        target.setOrderQty(Math.max(target.getOrderQty(),
                suggestedOrderQty(target.getRequestedQty(), item.getDefaultOrderQty())));
    }

    private void applyBatchFields(SnackOrderBatch batch, SnackOrderBatchInput input) {
        if (input.getSsgOrderNo() != null) {
            String v = input.getSsgOrderNo().trim();
            if (v.length() > SSG_ORDER_NO_MAX) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SSG 주문번호는 40자 이내로 입력하세요.");
            }
            batch.setSsgOrderNo(v.isEmpty() ? null : v);
        }
        if (input.getTotalAmount() != null) {
            if (input.getTotalAmount() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "결제 금액이 올바르지 않습니다.");
            }
            batch.setTotalAmount(input.getTotalAmount());
        }
        if (input.getDeliveryType() != null) {
            batch.setDeliveryType(input.getDeliveryType());
        }
        if (input.getExpectedArrivalDate() != null) {
            String v = input.getExpectedArrivalDate().trim();
            if (v.isEmpty()) {
                batch.setExpectedArrivalDate(null);
            } else {
                try {
                    batch.setExpectedArrivalDate(LocalDate.parse(v));
                } catch (DateTimeParseException ex) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "도착 예정일은 YYYY-MM-DD 형식으로 입력하세요.");
                }
            }
        }
        if (input.getMemo() != null) {
            String v = input.getMemo().trim();
            if (v.length() > BATCH_MEMO_MAX) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "회차 메모는 200자 이내로 입력하세요.");
            }
            batch.setMemo(v.isEmpty() ? null : v);
        }
    }

    private Map<Long, Integer> orderQtyByItem(List<SnackOrderBatchInput.Item> items) {
        Map<Long, Integer> map = new HashMap<>();
        if (items == null) {
            return map;
        }
        for (SnackOrderBatchInput.Item it : items) {
            if (it == null || it.getCatalogItemId() == null || it.getOrderQty() == null) {
                continue;
            }
            if (it.getOrderQty() < 1 || it.getOrderQty() > ORDER_QTY_MAX) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "주문 수량은 1~999 사이로 입력하세요.");
            }
            map.put(it.getCatalogItemId(), it.getOrderQty());
        }
        return map;
    }

    private SnackOrderBatchResponse toBatchResponse(SnackOrderBatch b, long requestCount) {
        SnackOrderBatchResponse r = new SnackOrderBatchResponse();
        r.setId(b.getId());
        r.setSsgOrderNo(b.getSsgOrderNo());
        r.setTotalAmount(b.getTotalAmount());
        r.setDeliveryType(b.getDeliveryType() != null ? b.getDeliveryType().name() : null);
        r.setExpectedArrivalDate(b.getExpectedArrivalDate() != null ? b.getExpectedArrivalDate().toString() : null);
        r.setMemo(b.getMemo());
        r.setCreatedAt(iso(b.getCreatedAt()));
        r.setCreatedByNickname(b.getCreatedBy() != null ? b.getCreatedBy().getNickname() : null);
        r.setRequestCount(requestCount);
        for (SnackOrderBatchItem bi : b.getItems()) {
            SnackOrderBatchResponse.Item item = new SnackOrderBatchResponse.Item();
            SnackCatalogItem c = bi.getCatalogItem();
            item.setCatalogItemId(c != null ? c.getId() : null);
            item.setName(c != null ? c.getName() : null);
            item.setImageUrl(c != null ? c.getImageUrl() : null);
            item.setRequestedQty(bi.getRequestedQty());
            item.setOrderQty(bi.getOrderQty());
            r.getItems().add(item);
        }
        r.getItems().sort(Comparator.comparing(SnackOrderBatchResponse.Item::getName,
                Comparator.nullsLast(String::compareTo)));
        return r;
    }

    private void applyReject(SnackRequest request, RequestRejectReason reason, String note, LocalDateTime now) {
        request.setStatus(RequestStatus.REJECTED);
        request.setRejectReason(reason);
        request.setRejectNote(note);
        request.setRejectedAt(now);
        request.setPendingOwnerId(null);
    }

    private void applyRestorePending(SnackRequest request) {
        request.setStatus(RequestStatus.PENDING);
        clearReject(request);
        request.setPurchasedAt(null);
        request.setOrderBatch(null);
        request.setPendingOwnerId(request.getUser() != null ? request.getUser().getId() : null);
    }

    private void clearReject(SnackRequest request) {
        request.setRejectReason(null);
        request.setRejectNote(null);
        request.setRejectedAt(null);
    }

    /** 같은 사용자·품목의 다른 PENDING 신청이 있는지 (uk_snack_req_pending). */
    private boolean hasOtherPending(SnackRequest request) {
        if (request.getUser() == null || request.getCatalogItem() == null) {
            return false;
        }
        return snackRequestRepository
                .findByUserIdAndCatalogItemIdAndStatus(
                        request.getUser().getId(), request.getCatalogItem().getId(), RequestStatus.PENDING)
                .filter(other -> !other.getId().equals(request.getId()))
                .isPresent();
    }

    private static String pendingKey(SnackRequest request) {
        Long userId = request.getUser() != null ? request.getUser().getId() : null;
        Long itemId = request.getCatalogItem() != null ? request.getCatalogItem().getId() : null;
        return userId + ":" + itemId;
    }

    private void notifyRestoredPending(SnackRequest request, String memo) {
        SnackCatalogItem item = request.getCatalogItem();
        String name = item != null ? item.getName() : "";
        notificationService.createNotification(
                request.getUser(), NotificationType.REQUEST, RESTORE_PENDING_TITLE, withMemo(name, memo),
                null, RequestKind.SNACK);
    }

    private static String withMemo(String body, String memo) {
        return memo == null || memo.isBlank() ? body : body + " · " + memo;
    }

    /** trim 후 빈 값은 null. 200자 초과는 400. */
    private static String normalizeMemo(String memo) {
        if (memo == null) {
            return null;
        }
        String trimmed = memo.trim();
        if (trimmed.length() > MEMO_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "메모는 200자 이내로 입력하세요.");
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static List<Long> distinctIds(List<Long> ids) {
        if (ids == null) {
            return List.of();
        }
        return ids.stream().filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
    }

    private static ResponseStatusException bulkLimitExceeded() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "한 번에 최대 500건까지 처리할 수 있어요.");
    }

    private static BulkAction parseBulkAction(String action) {
        if (action == null || action.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "처리 작업을 선택하세요.");
        }
        try {
            return BulkAction.valueOf(action.trim());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "허용되지 않는 작업입니다.");
        }
    }

    private static RequestStatus parseRestoreTarget(String target) {
        if ("PENDING".equals(target)) {
            return RequestStatus.PENDING;
        }
        if ("PURCHASED".equals(target)) {
            return RequestStatus.PURCHASED;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "복구할 상태는 PENDING 또는 PURCHASED 입니다.");
    }

    private static Collection<RequestStatus> parseHistoryStatuses(String status) {
        if (status == null || status.isBlank() || "ALL".equals(status)) {
            return EnumSet.of(RequestStatus.PURCHASED, RequestStatus.REJECTED);
        }
        if ("PURCHASED".equals(status)) {
            return EnumSet.of(RequestStatus.PURCHASED);
        }
        if ("REJECTED".equals(status)) {
            return EnumSet.of(RequestStatus.REJECTED);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "허용되지 않는 상태입니다.");
    }

    private static String stockStatusName(SnackCatalogItem item) {
        SnackStockStatus status = item.getStockStatus();
        return (status != null ? status : SnackStockStatus.UNKNOWN).name();
    }

    private Pageable defaultDisplayOrder(Pageable pageable) {
        if (pageable.getSort() == null || pageable.getSort().isUnsorted()) {
            return PageRequest.of(
                    pageable.getPageNumber(),
                    pageable.getPageSize(),
                    Sort.by(Sort.Order.asc("displayOrder")));
        }
        return pageable;
    }

    private Map<Long, Integer> pendingQtyByItem() {
        Map<Long, Integer> map = new HashMap<>();
        List<Object[]> rows = snackRequestRepository.sumPendingByItem();
        if (rows == null) {
            return map;
        }
        for (Object[] row : rows) {
            if (row == null || row.length < 2 || row[0] == null) {
                continue;
            }
            Long id = ((Number) row[0]).longValue();
            int qty = row[1] == null ? 0 : ((Number) row[1]).intValue();
            map.put(id, qty);
        }
        return map;
    }

    private Map<Long, SnackRequest> myPendingByItem(Long userId) {
        Map<Long, SnackRequest> map = new HashMap<>();
        List<SnackRequest> mine = snackRequestRepository
                .findByUserIdAndStatusOrderByCreatedAtDesc(userId, RequestStatus.PENDING);
        if (mine == null) {
            return map;
        }
        for (SnackRequest r : mine) {
            if (r.getCatalogItem() != null) {
                map.put(r.getCatalogItem().getId(), r);
            }
        }
        return map;
    }

    private SnackCatalogCardResponse toCard(SnackCatalogItem item,
                                            Map<Long, Integer> pendingByItem,
                                            Map<Long, SnackRequest> mineByItem) {
        SnackRequest mine = mineByItem.get(item.getId());
        int pendingQty = pendingByItem.getOrDefault(item.getId(), 0);
        int myPendingQty = mine == null ? 0 : mine.getQuantity();
        Long myRequestId = mine == null ? null : mine.getId();
        boolean canRequest = item.isAvailable() && !item.isHiddenFromUsers()
                && item.getStockStatus() != SnackStockStatus.SOLD_OUT && myPendingQty == 0;

        SnackCatalogCardResponse response = new SnackCatalogCardResponse();
        response.setId(item.getId());
        response.setName(item.getName());
        response.setImageUrl(item.getImageUrl());
        response.setSsgUrl(SsgSnackCatalogParser.itemViewUrl(item.getSsgItemId()));
        if (item.getCategory() != null) {
            response.setCategory(item.getCategory().name());
            response.setCategoryLabel(item.getCategory().getLabel());
        }
        response.setPendingQty(pendingQty);
        response.setMyPendingQty(myPendingQty);
        response.setMyRequestId(myRequestId);
        response.setAvailable(item.isAvailable());
        response.setHiddenFromUsers(item.isHiddenFromUsers());
        response.setCanRequest(canRequest);
        return response;
    }

    private AdminSnackCatalogItemResponse toAdminItem(SnackCatalogItem item, Map<Long, Integer> pendingByItem) {
        AdminSnackCatalogItemResponse response = new AdminSnackCatalogItemResponse();
        response.setId(item.getId());
        response.setSsgItemId(item.getSsgItemId());
        if (item.getCategory() != null) {
            response.setCategory(item.getCategory().name());
            response.setCategoryLabel(item.getCategory().getLabel());
        }
        response.setName(item.getName());
        response.setImageUrl(item.getImageUrl());
        response.setSsgUrl(SsgSnackCatalogParser.itemViewUrl(item.getSsgItemId()));
        response.setSsgImageUrl(item.getSsgImageUrl());
        response.setDisplayOrder(item.getDisplayOrder());
        response.setAvailable(item.isAvailable());
        response.setHiddenFromUsers(item.isHiddenFromUsers());
        response.setHiddenLockedByAdmin(item.isHiddenLockedByAdmin());
        response.setLastSeenAt(item.getLastSeenAt());
        response.setCreatedAt(item.getCreatedAt());
        response.setUpdatedAt(item.getUpdatedAt());
        response.setPendingQty(pendingByItem.getOrDefault(item.getId(), 0));
        return response;
    }

    private static String iso(LocalDateTime value) {
        return AppTime.isoUtc(value);
    }
}
