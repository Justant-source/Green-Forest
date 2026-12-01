package com.vgc.service.request;

import com.vgc.dto.request.CatalogSyncStatusResponse;
import com.vgc.entity.CatalogSyncRun;
import com.vgc.entity.CatalogSyncStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackSsgCategory;
import com.vgc.entity.SnackStockStatus;
import com.vgc.entity.User;
import com.vgc.repository.CatalogSyncRunRepository;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.util.AppTime;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class SnackCatalogSyncService {

    static final String ZERO_ITEMS_MESSAGE =
            "SSG에서 상품을 읽지 못했습니다. 페이지 구조가 바뀌었을 수 있습니다.";

    private final CatalogSyncRunRepository syncRunRepository;
    private final SnackCatalogItemRepository catalogItemRepository;
    private final SsgSnackCatalogClient client;
    private final SnackCatalogImageFiller imageFiller;

    public SnackCatalogSyncService(CatalogSyncRunRepository syncRunRepository,
                                   SnackCatalogItemRepository catalogItemRepository,
                                   SsgSnackCatalogClient client,
                                   SnackCatalogImageFiller imageFiller) {
        this.syncRunRepository = syncRunRepository;
        this.catalogItemRepository = catalogItemRepository;
        this.client = client;
        this.imageFiller = imageFiller;
    }

    @Transactional
    public CatalogSyncRun sync(User admin) {
        if (syncRunRepository.existsByStatus(CatalogSyncStatus.RUNNING)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 목록 갱신이 진행 중입니다.");
        }

        CatalogSyncRun run = new CatalogSyncRun();
        run.setStatus(CatalogSyncStatus.RUNNING);
        run.setStartedAt(AppTime.nowUtc());
        run.setStartedBy(admin);
        run = syncRunRepository.save(run);

        List<SsgParsedItem> parsed;
        try {
            parsed = client.fetchAllPages();
        } catch (RuntimeException e) {
            fail(run, truncate(e.getMessage()));
            return run;
        }

        if (parsed == null || parsed.isEmpty()) {
            fail(run, ZERO_ITEMS_MESSAGE);
            return run;
        }

        LocalDateTime seenAt = AppTime.nowUtc();
        Map<SnackSsgCategory, Set<String>> idsByCategory = new EnumMap<>(SnackSsgCategory.class);
        Map<SnackSsgCategory, Integer> orderByCategory = new EnumMap<>(SnackSsgCategory.class);
        for (SsgParsedItem item : parsed) {
            SnackSsgCategory category = item.getCategory() == null ? SnackSsgCategory.SNACK : item.getCategory();
            int order = orderByCategory.getOrDefault(category, 0);
            upsert(item, category, order, seenAt);
            orderByCategory.put(category, order + 1);
            idsByCategory.computeIfAbsent(category, k -> new HashSet<>()).add(item.getSsgItemId());
        }

        for (Map.Entry<SnackSsgCategory, Set<String>> entry : idsByCategory.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            for (SnackCatalogItem existing : catalogItemRepository.findByCategory(entry.getKey())) {
                if (!entry.getValue().contains(existing.getSsgItemId())) {
                    existing.setAvailable(false);
                    existing.setHiddenFromUsers(true);
                    catalogItemRepository.save(existing);
                }
            }
        }

        run.setStatus(CatalogSyncStatus.SUCCESS);
        run.setFinishedAt(AppTime.nowUtc());
        run.setItemCount(parsed.size());
        run.setErrorMessage(null);
        CatalogSyncRun saved = syncRunRepository.save(run);
        startImageFillAfterCommit();
        return saved;
    }

    public CatalogSyncStatusResponse getStatus() {
        CatalogSyncStatusResponse response = new CatalogSyncStatusResponse();
        response.setRunning(syncRunRepository.existsByStatus(CatalogSyncStatus.RUNNING));

        CatalogSyncRun lastSuccess = syncRunRepository
                .findFirstByStatusOrderByFinishedAtDesc(CatalogSyncStatus.SUCCESS)
                .orElse(null);
        if (lastSuccess != null) {
            response.setLastSuccessAt(formatTime(lastSuccess.getFinishedAt()));
            response.setItemCount(lastSuccess.getItemCount());
        }

        CatalogSyncRun lastFail = syncRunRepository
                .findFirstByStatusOrderByFinishedAtDesc(CatalogSyncStatus.FAIL)
                .orElse(null);
        if (lastFail != null && (lastSuccess == null || lastFail.getFinishedAt() != null
                && lastSuccess.getFinishedAt() != null
                && lastFail.getFinishedAt().isAfter(lastSuccess.getFinishedAt()))) {
            response.setLastFailAt(formatTime(lastFail.getFinishedAt()));
            response.setLastError(lastFail.getErrorMessage());
        }
        return response;
    }

    @Transactional
    public void setVisibility(Long catalogItemId, boolean hiddenFromUsers) {
        SnackCatalogItem item = catalogItemRepository.findById(catalogItemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다."));
        item.setHiddenFromUsers(hiddenFromUsers);
        item.setHiddenLockedByAdmin(true);
        catalogItemRepository.save(item);
    }

    @Transactional
    public void setCategoryVisibility(SnackSsgCategory category, boolean hiddenFromUsers) {
        for (SnackCatalogItem item : catalogItemRepository.findByCategory(category)) {
            item.setHiddenFromUsers(hiddenFromUsers);
            item.setHiddenLockedByAdmin(true);
            catalogItemRepository.save(item);
        }
    }

    private void upsert(SsgParsedItem parsed, SnackSsgCategory category, int displayOrder, LocalDateTime seenAt) {
        SnackCatalogItem item = catalogItemRepository
                .findBySsgItemIdAndCategory(parsed.getSsgItemId(), category)
                .orElseGet(SnackCatalogItem::new);
        boolean isNew = item.getSsgItemId() == null;
        if (isNew) {
            item.setSsgItemId(parsed.getSsgItemId());
            item.setCategory(category);
            item.setHiddenLockedByAdmin(false);
        }
        item.setName(parsed.getName());
        item.setSsgUrl(parsed.getSsgUrl());
        item.setSsgImageUrl(parsed.getImageUrl());
        item.setDisplayOrder(displayOrder);
        item.setAvailable(true);
        item.setLastSeenAt(seenAt);
        if (!item.isHiddenLockedByAdmin()) {
            item.setHiddenFromUsers(SnackHideRules.matches(parsed.getName()));
        }
        // 이미지는 갱신 요청 밖에서 받는다(SnackCatalogImageFiller). 여기서는 SSG 원본 주소만 갱신한다.
        if (parsed.getSoldOut() != null) {
            SnackStockStatus judged = parsed.getSoldOut() ? SnackStockStatus.SOLD_OUT : SnackStockStatus.IN_STOCK;
            if (item.getStockStatus() != judged) {
                item.setStockStatus(judged);
                item.setStockChangedAt(seenAt);
            }
            item.setStockCheckedAt(seenAt);
        }
        catalogItemRepository.save(item);
    }

    /** 새 상품 행이 커밋된 뒤에 이미지 받기를 시작한다(비동기 스레드가 커밋 전 행을 못 보는 일 방지). */
    private void startImageFillAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    imageFiller.fillMissingImagesAsync();
                }
            });
        } else {
            imageFiller.fillMissingImagesAsync();
        }
    }

    private void fail(CatalogSyncRun run, String message) {
        run.setStatus(CatalogSyncStatus.FAIL);
        run.setFinishedAt(AppTime.nowUtc());
        run.setErrorMessage(truncate(message));
        syncRunRepository.save(run);
    }

    private static String formatTime(LocalDateTime time) {
        return AppTime.isoUtc(time);
    }

    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= 500 ? message : message.substring(0, 500);
    }
}
