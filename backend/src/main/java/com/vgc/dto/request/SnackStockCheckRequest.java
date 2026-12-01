package com.vgc.dto.request;

import java.util.List;

/** POST /api/admin/requests/catalog/stock-check 본문. catalogItemIds 가 비면 자동 대상. */
public record SnackStockCheckRequest(List<Long> catalogItemIds) {
}
