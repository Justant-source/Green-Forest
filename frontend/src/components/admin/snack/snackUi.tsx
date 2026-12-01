"use client";

import { useState } from "react";
import { adminDownloadSnackExport } from "@/lib/api";
import { formatKstMonthDayTime } from "@/lib/datetime";
import {
  SnackBulkResult,
  SnackExportStatus,
  SnackGroupedPending,
  SnackStockStatus,
} from "@/types";

/** 권장 주문 수량. 백엔드가 아직 필드를 안 주면 totalQty/defaultOrderQty 로 계산한다. */
export function suggestedQty(g: SnackGroupedPending): number {
  if (typeof g.suggestedOrderQty === "number") return g.suggestedOrderQty;
  return Math.max(g.totalQty, g.defaultOrderQty ?? 1);
}

/** SOLD_OUT 만 눈에 띄게, IN_STOCK 은 작게, UNKNOWN 은 표시하지 않는다. */
export function StockBadge({
  status,
  checkedAt,
  showInStock = true,
}: {
  status: SnackStockStatus | null | undefined;
  checkedAt?: string | null;
  showInStock?: boolean;
}) {
  const at = checkedAt ? formatKstMonthDayTime(checkedAt) : "";
  const title = at ? `재고 확인 ${at} (KST)` : undefined;
  if (status === "SOLD_OUT") {
    return (
      <span
        title={title}
        className="text-[10px] font-medium px-2 py-0.5 rounded-full bg-amber-100 text-amber-700 whitespace-nowrap"
      >
        품절 의심
      </span>
    );
  }
  if (status === "IN_STOCK" && showInStock) {
    return (
      <span
        title={title}
        className="text-[10px] px-1.5 py-0.5 rounded-full bg-gray-100 text-gray-500 whitespace-nowrap"
      >
        판매중
      </span>
    );
  }
  return null;
}

export function describeBulkResult(label: string, r: SnackBulkResult): string {
  const lines = [`${label}: ${r.affected}건 처리${r.batchId ? ` · 회차 #${r.batchId}` : ""}`];
  if (r.skipped?.length) {
    lines.push(`건너뜀 ${r.skipped.length}건`);
    r.skipped.slice(0, 10).forEach((s) => lines.push(`- #${s.requestId} ${s.reason}`));
    if (r.skipped.length > 10) lines.push(`- 외 ${r.skipped.length - 10}건`);
  }
  return lines.join("\n");
}

export function ExportButtons({
  status,
  onError,
}: {
  status: SnackExportStatus;
  onError: (msg: string) => void;
}) {
  const [downloading, setDownloading] = useState(false);
  const download = async (format: "csv" | "json") => {
    setDownloading(true);
    try {
      await adminDownloadSnackExport(status, format);
    } catch (e) {
      onError(e instanceof Error && e.message ? e.message : "내보내기 실패");
    } finally {
      setDownloading(false);
    }
  };
  return (
    <div className="flex gap-1">
      <button
        type="button"
        disabled={downloading}
        onClick={() => download("csv")}
        className="text-xs px-2.5 py-1.5 rounded-lg bg-gray-100 text-gray-700 disabled:opacity-50"
      >
        CSV
      </button>
      <button
        type="button"
        disabled={downloading}
        onClick={() => download("json")}
        className="text-xs px-2.5 py-1.5 rounded-lg bg-gray-100 text-gray-700 disabled:opacity-50"
      >
        JSON
      </button>
    </div>
  );
}
