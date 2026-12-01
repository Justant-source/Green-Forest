package com.vgc.service.request;

import com.vgc.entity.SnackCatalogItem;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.service.ImageStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 카탈로그 갱신 뒤 이미지가 없는 상품의 SSG 이미지를 받아 저장한다.
 * 갱신 요청(동기, nginx 60초 제한) 밖에서 돌도록 비동기로 실행한다. 한 번에 하나만 돈다.
 * 실패한 상품은 비워 두고 다음 갱신 때 다시 시도한다.
 */
@Component
public class SnackCatalogImageFiller {

    private static final Logger log = LoggerFactory.getLogger(SnackCatalogImageFiller.class);
    /** 연속 실패가 이만큼이면 SSG 차단으로 보고 이번 회차를 멈춘다. */
    static final int MAX_CONSECUTIVE_FAILURES = 20;

    private final SnackCatalogItemRepository catalogItemRepository;
    private final SsgSnackCatalogClient client;
    private final ImageStorageService imageStorageService;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public SnackCatalogImageFiller(SnackCatalogItemRepository catalogItemRepository,
                                   SsgSnackCatalogClient client,
                                   ImageStorageService imageStorageService) {
        this.catalogItemRepository = catalogItemRepository;
        this.client = client;
        this.imageStorageService = imageStorageService;
    }

    @Async
    public void fillMissingImagesAsync() {
        fillMissingImages();
    }

    /** @return 저장한 이미지 수. 이미 실행 중이면 -1. */
    int fillMissingImages() {
        if (!running.compareAndSet(false, true)) {
            return -1;
        }
        int stored = 0;
        int consecutiveFailures = 0;
        try {
            List<Long> ids = catalogItemRepository.findIdsMissingImage();
            for (Long id : ids) {
                SnackCatalogItem item = catalogItemRepository.findById(id).orElse(null);
                if (item == null || (item.getImageUrl() != null && !item.getImageUrl().isBlank())
                        || item.getSsgImageUrl() == null || item.getSsgImageUrl().isBlank()) {
                    continue;
                }
                try {
                    byte[] bytes = client.getBytes(item.getSsgImageUrl());
                    item.setImageUrl(imageStorageService.uploadBytes(bytes, filenameFromUrl(item.getSsgImageUrl())));
                    catalogItemRepository.save(item);
                    stored++;
                    consecutiveFailures = 0;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    consecutiveFailures++;
                    if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                        log.warn("SSG 이미지 받기 중단: 연속 {}회 실패, 마지막 오류 {}", consecutiveFailures, e.toString());
                        break;
                    }
                }
            }
            log.info("SSG 이미지 받기 완료: 대상 {}건, 저장 {}건", ids.size(), stored);
            return stored;
        } finally {
            running.set(false);
        }
    }

    static String filenameFromUrl(String url) {
        int q = url.indexOf('?');
        String path = q >= 0 ? url.substring(0, q) : url;
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        return name.isBlank() ? "ssg.jpg" : name;
    }
}
