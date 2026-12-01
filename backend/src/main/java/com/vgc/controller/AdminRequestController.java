package com.vgc.controller;

import com.vgc.util.AppTime;
import io.swagger.v3.oas.annotations.Operation;
import com.vgc.dto.request.AdminSnackCatalogItemResponse;
import com.vgc.dto.request.AdminSnackRequestResponse;
import com.vgc.dto.request.CatalogSyncStatusResponse;
import com.vgc.dto.request.DefaultOrderQtyRequest;
import com.vgc.dto.request.PurchaseCountResponse;
import com.vgc.dto.request.RejectRequestBody;
import com.vgc.dto.request.SnackBatchAttachRequest;
import com.vgc.dto.request.SnackBulkActionRequest;
import com.vgc.dto.request.SnackBulkActionResponse;
import com.vgc.dto.request.SnackGroupedPendingResponse;
import com.vgc.dto.request.SnackMemoRequest;
import com.vgc.dto.request.SnackOrderBatchInput;
import com.vgc.dto.request.SnackOrderBatchResponse;
import com.vgc.dto.request.SnackRestoreRequest;
import com.vgc.dto.request.SnackSsgCategoryResponse;
import com.vgc.dto.request.SupplyAdminResponse;
import com.vgc.dto.request.VisibilityRequest;
import com.vgc.entity.RequestRejectReason;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackSsgCategory;
import com.vgc.entity.SupplyRequest;
import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.service.request.SnackCatalogSyncService;
import com.vgc.service.request.SnackRequestExportService;
import com.vgc.service.request.SnackRequestService;
import com.vgc.service.request.SupplyRequestService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin/requests")
public class AdminRequestController {

    private final SnackRequestService snackRequestService;
    private final SupplyRequestService supplyRequestService;
    private final SnackCatalogSyncService snackCatalogSyncService;
    private final SnackRequestExportService snackRequestExportService;
    private final UserRepository userRepository;

    public AdminRequestController(SnackRequestService snackRequestService,
                                  SupplyRequestService supplyRequestService,
                                  SnackCatalogSyncService snackCatalogSyncService,
                                  SnackRequestExportService snackRequestExportService,
                                  UserRepository userRepository) {
        this.snackRequestService = snackRequestService;
        this.supplyRequestService = supplyRequestService;
        this.snackCatalogSyncService = snackCatalogSyncService;
        this.snackRequestExportService = snackRequestExportService;
        this.userRepository = userRepository;
    }

    @Operation(summary = "간식 신청 품목별 대기 묶음 조회")
    @GetMapping("/snacks/grouped")
    public List<SnackGroupedPendingResponse> listGroupedSnacks(Authentication authentication) {
        requireAdmin(authentication);
        return snackRequestService.listGroupedPending();
    }

    @Operation(summary = "간식 신청 처리 이력 조회 (status 필터)")
    @GetMapping("/snacks/history")
    public List<AdminSnackRequestResponse> listSnackHistory(
            @RequestParam(defaultValue = "ALL") String status,
            Authentication authentication) {
        requireAdmin(authentication);
        return snackRequestService.listHistory(status);
    }

    @Operation(summary = "간식 신청 일괄 처리 (구매·거절·대기 복구)",
            description = "dryRun=true 면 같은 검증과 대상 산정만 수행해 affected 를 돌려주고, 저장·알림·주문 회차 생성은 하지 않는다. 이때 batchId 는 null.")
    @PostMapping("/snacks/bulk")
    public SnackBulkActionResponse bulkSnackAction(
            @RequestBody SnackBulkActionRequest body,
            @RequestParam(defaultValue = "false") boolean dryRun,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        return snackRequestService.bulk(admin, body, dryRun);
    }

    @Operation(summary = "간식 신청 메모 저장 (notify 로 알림 여부 선택)")
    @PostMapping("/snacks/{id}/memo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void saveSnackMemo(
            @PathVariable Long id,
            @RequestBody SnackMemoRequest body,
            Authentication authentication) {
        requireAdmin(authentication);
        snackRequestService.saveMemo(id, body.getMemo(), body.getNotify());
    }

    @Operation(summary = "거절된 간식 신청을 대기 또는 구매 완료로 복구")
    @PostMapping("/snacks/{id}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restoreSnackRequest(
            @PathVariable Long id,
            @RequestBody SnackRestoreRequest body,
            Authentication authentication) {
        requireAdmin(authentication);
        snackRequestService.restore(id, body.getTarget(), body.getMemo());
    }

    @Operation(summary = "간식 주문 회차 목록 조회")
    @GetMapping("/snacks/batches")
    public List<SnackOrderBatchResponse> listSnackBatches(
            @RequestParam(defaultValue = "50") int limit,
            Authentication authentication) {
        requireAdmin(authentication);
        return snackRequestService.listBatches(limit);
    }

    @Operation(summary = "간식 주문 회차 정보 수정")
    @PatchMapping("/snacks/batches/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateSnackBatch(
            @PathVariable Long id,
            @RequestBody SnackOrderBatchInput body,
            Authentication authentication) {
        requireAdmin(authentication);
        snackRequestService.updateBatch(id, body);
    }

    @Operation(summary = "대기 중인 간식 신청을 주문 회차에 추가")
    @PostMapping("/snacks/batches/{id}/attach")
    public SnackBulkActionResponse attachSnackBatch(
            @PathVariable Long id,
            @RequestBody SnackBatchAttachRequest body,
            Authentication authentication) {
        requireAdmin(authentication);
        return snackRequestService.attachToBatch(id, body.getRequestIds());
    }

    @Operation(summary = "간식 신청 내보내기 (CSV 또는 JSON)")
    @GetMapping("/snacks/export")
    public ResponseEntity<?> exportSnackRequests(
            @RequestParam(defaultValue = "PENDING") String status,
            @RequestParam(defaultValue = "csv") String format,
            Authentication authentication) {
        requireAdmin(authentication);
        String normalized = SnackRequestExportService.normalizeStatus(status);
        SnackRequestExportService.Format fmt = SnackRequestExportService.parseFormat(format);
        String fileName = SnackRequestExportService.fileName(normalized, fmt, AppTime.nowUtc());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename(fileName).build());
        if (fmt == SnackRequestExportService.Format.JSON) {
            headers.setContentType(MediaType.APPLICATION_JSON);
            return ResponseEntity.ok().headers(headers).body(snackRequestExportService.exportJson(normalized));
        }
        headers.setContentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8));
        return ResponseEntity.ok().headers(headers).body(snackRequestExportService.exportCsv(normalized));
    }

    @Operation(summary = "품목 기본 주문 수량 변경 (1~50)")
    @PatchMapping("/catalog/{catalogItemId}/default-order-qty")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateDefaultOrderQty(
            @PathVariable Long catalogItemId,
            @RequestBody DefaultOrderQtyRequest body,
            Authentication authentication) {
        requireAdmin(authentication);
        snackRequestService.updateDefaultOrderQty(catalogItemId, body.getDefaultOrderQty());
    }

    @Operation(summary = "품목의 대기 신청 전체 구매 처리")
    @PostMapping("/snacks/items/{catalogItemId}/purchase")
    public PurchaseCountResponse purchaseSnackItem(
            @PathVariable Long catalogItemId,
            Authentication authentication) {
        requireAdmin(authentication);
        return new PurchaseCountResponse(snackRequestService.purchaseAllPendingForItem(catalogItemId));
    }

    @Operation(summary = "간식 신청 1건 구매 처리")
    @PostMapping("/snacks/{id}/purchase")
    public void purchaseSnackRequest(@PathVariable Long id, Authentication authentication) {
        requireAdmin(authentication);
        snackRequestService.purchaseOne(id);
    }

    @Operation(summary = "구매 완료된 간식 신청을 거절로 변경")
    @PostMapping("/snacks/{id}/reject-purchased")
    public void rejectPurchasedSnackRequest(
            @PathVariable Long id,
            @RequestBody RejectRequestBody body,
            Authentication authentication) {
        requireAdmin(authentication);
        RequestRejectReason reason = requireReason(body);
        snackRequestService.rejectPurchased(id, reason, body.getNote());
    }

    @Operation(summary = "품목의 대기 신청 전체 거절")
    @PostMapping("/snacks/items/{catalogItemId}/reject")
    public PurchaseCountResponse rejectSnackItem(
            @PathVariable Long catalogItemId,
            @RequestBody RejectRequestBody body,
            Authentication authentication) {
        requireAdmin(authentication);
        RequestRejectReason reason = requireReason(body);
        return new PurchaseCountResponse(
                snackRequestService.rejectAllPendingForItem(catalogItemId, reason, body.getNote()));
    }

    @Operation(summary = "간식 신청 1건 거절")
    @PostMapping("/snacks/{id}/reject")
    public void rejectSnackRequest(
            @PathVariable Long id,
            @RequestBody RejectRequestBody body,
            Authentication authentication) {
        requireAdmin(authentication);
        RequestRejectReason reason = requireReason(body);
        snackRequestService.rejectOne(id, reason, body.getNote());
    }

    @Operation(summary = "비품 신청 목록 조회 (status 생략 시 대기)")
    @GetMapping("/supplies")
    public List<SupplyAdminResponse> listSupplies(
            @RequestParam(required = false) String status,
            Authentication authentication) {
        requireAdmin(authentication);
        return supplyRequestService.listForAdmin(parseStatus(status)).stream()
                .map(this::toAdminSupply)
                .collect(Collectors.toList());
    }

    @Operation(summary = "비품 신청 처리 이력 조회")
    @GetMapping("/supplies/history")
    public List<SupplyAdminResponse> listSupplyHistory(Authentication authentication) {
        requireAdmin(authentication);
        return supplyRequestService.listHistory().stream()
                .map(this::toAdminSupply)
                .collect(Collectors.toList());
    }

    @Operation(summary = "비품 신청 구매 처리")
    @PostMapping("/supplies/{id}/purchase")
    public void purchaseSupplyRequest(@PathVariable Long id, Authentication authentication) {
        requireAdmin(authentication);
        supplyRequestService.purchase(id);
    }

    @Operation(summary = "비품 신청 거절")
    @PostMapping("/supplies/{id}/reject")
    public void rejectSupplyRequest(
            @PathVariable Long id,
            @RequestBody RejectRequestBody body,
            Authentication authentication) {
        requireAdmin(authentication);
        RequestRejectReason reason = requireReason(body);
        supplyRequestService.reject(id, reason, body.getNote());
    }

    @Operation(summary = "간식 카탈로그 분류 목록 조회")
    @GetMapping("/catalog/categories")
    public List<SnackSsgCategoryResponse> listCatalogCategories(Authentication authentication) {
        requireAdmin(authentication);
        return snackRequestService.listCategories();
    }

    @Operation(summary = "간식 카탈로그 관리자 목록 조회 (검색·페이징)")
    @GetMapping("/catalog")
    public Page<AdminSnackCatalogItemResponse> listAdminCatalog(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "true") boolean includeUnavailable,
            @RequestParam(defaultValue = "SNACK") String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "40") int size,
            Authentication authentication) {
        requireAdmin(authentication);
        return snackRequestService.listAdminCatalog(
                q, includeUnavailable, parseCategory(category), catalogPage(page, size));
    }

    @Operation(summary = "품목 사용자 노출 숨김 설정")
    @PatchMapping("/catalog/{id}/visibility")
    public void setCatalogVisibility(
            @PathVariable Long id,
            @RequestBody VisibilityRequest body,
            Authentication authentication) {
        requireAdmin(authentication);
        snackCatalogSyncService.setVisibility(id, body.isHiddenFromUsers());
    }

    @Operation(summary = "분류 단위 사용자 노출 숨김 설정")
    @PatchMapping("/catalog/categories/{category}/visibility")
    public void setCategoryVisibility(
            @PathVariable String category,
            @RequestBody VisibilityRequest body,
            Authentication authentication) {
        requireAdmin(authentication);
        snackCatalogSyncService.setCategoryVisibility(parseCategory(category), body.isHiddenFromUsers());
    }

    @Operation(summary = "간식 카탈로그 SSG 동기화 실행")
    @PostMapping("/catalog/sync")
    public CatalogSyncStatusResponse syncCatalog(Authentication authentication) {
        User admin = requireAdmin(authentication);
        snackCatalogSyncService.sync(admin);
        return snackCatalogSyncService.getStatus();
    }

    @Operation(summary = "간식 카탈로그 동기화 상태 조회")
    @GetMapping("/catalog/sync/status")
    public CatalogSyncStatusResponse catalogSyncStatus(Authentication authentication) {
        requireAdmin(authentication);
        return snackCatalogSyncService.getStatus();
    }

    private User requireAdmin(Authentication auth) {
        User user = userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!"ADMIN".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
        }
        return user;
    }

    private Pageable catalogPage(int page, int size) {
        int pageNumber = Math.max(page, 0);
        int pageSize = Math.min(Math.max(size, 1), 100);
        return PageRequest.of(pageNumber, pageSize);
    }

    private static SnackSsgCategory parseCategory(String category) {
        if (category == null || category.isBlank()) {
            return SnackSsgCategory.SNACK;
        }
        try {
            return SnackSsgCategory.valueOf(category);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "허용되지 않는 분류입니다.");
        }
    }

    private RequestStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return RequestStatus.PENDING;
        }
        try {
            return RequestStatus.valueOf(status);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "허용되지 않는 상태입니다.");
        }
    }

    private RequestRejectReason requireReason(RejectRequestBody body) {
        if (body == null || body.getReason() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "거절 사유를 선택하세요.");
        }
        return body.getReason();
    }

    private SupplyAdminResponse toAdminSupply(SupplyRequest request) {
        RequestRejectReason reason = request.getRejectReason();
        User user = request.getUser();
        SupplyAdminResponse response = new SupplyAdminResponse();
        response.setId(request.getId());
        response.setTitle(request.getTitle());
        response.setQuantity(request.getQuantity());
        response.setMemo(request.getMemo());
        response.setStatus(request.getStatus());
        response.setRejectReason(reason);
        response.setRejectReasonLabel(reason != null ? reason.getLabel() : null);
        response.setRejectNote(request.getRejectNote());
        response.setCreatedAt(iso(request.getCreatedAt()));
        response.setPurchasedAt(iso(request.getPurchasedAt()));
        response.setRejectedAt(iso(request.getRejectedAt()));
        response.setUserId(user != null ? user.getId() : null);
        response.setNickname(user != null ? user.getNickname() : null);
        response.setUserName(user != null ? user.getName() : null);
        return response;
    }

    private static String iso(java.time.LocalDateTime value) {
        return AppTime.isoUtc(value);
    }
}
