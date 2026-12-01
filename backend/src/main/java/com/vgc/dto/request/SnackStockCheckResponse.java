package com.vgc.dto.request;

import java.util.List;

/** SSG 판매 상태 확인 결과. stockStatus 는 확인 후 저장된 값(판정 실패 시 기존 값 유지). */
public record SnackStockCheckResponse(int checked, List<Result> results) {

    public record Result(Long catalogItemId,
                         String ssgItemId,
                         String name,
                         String stockStatus,
                         String previousStatus,
                         boolean changed,
                         String error) {
    }
}
