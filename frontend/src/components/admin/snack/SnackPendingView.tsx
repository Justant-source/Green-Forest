"use client";

import { useEffect, useMemo, useState } from "react";
import { nickWithName } from "@/lib/displayName";
import {
  adminBulkSnackRequests,
  adminCheckSnackStock,
  adminPurchaseSnackRequest,
  adminSetSnackDefaultOrderQty,
  toMediaUrl,
} from "@/lib/api";
import { formatKstDateTime, formatKstMonthDayTime } from "@/lib/datetime";
import { SnackGroupedPending, SnackStockCheckResult } from "@/types";
import SsgItemImageLink from "@/components/requests/SsgItemImageLink";
import SnackBatchForm, {
  BatchFormItem,
  BatchFormState,
  emptyBatchForm,
  toBatchInput,
} from "./SnackBatchForm";
import { ExportButtons, StockBadge, describeBulkResult, suggestedQty } from "./snackUi";

export interface SnackSelection {
  requestIds: number[];
  catalogItemIds: number[];
}

interface Props {
  grouped: SnackGroupedPending[];
  busy: boolean;
  run: (fn: () => Promise<unknown>) => Promise<void>;
  onRejectOne: (requestId: number) => void;
  /** 일괄 거절: 부모의 거절 사유 모달을 연다. 성공하면 onDone 호출. */
  onRejectBulk: (sel: SnackSelection, onDone: () => void) => void;
  setError: (msg: string | null) => void;
  setNotice: (msg: string | null) => void;
}

function describeStockCheck(r: SnackStockCheckResult): string {
  const results = r.results ?? [];
  const soldOut = results.filter((x) => x.stockStatus === "SOLD_OUT").length;
  const changed = results.filter((x) => x.changed);
  const errors = results.filter((x) => x.error);
  const lines = [
    `재고 확인 ${r.checked}개 · 품절 의심 ${soldOut} · 변경 ${changed.length} · 판단 불가 ${errors.length}`,
  ];
  changed.slice(0, 10).forEach((x) => lines.push(`- ${x.name}: ${x.previousStatus} → ${x.stockStatus}`));
  return lines.join("\n");
}

function DefaultQtyInput({
  group,
  disabled,
  onCommit,
}: {
  group: SnackGroupedPending;
  disabled: boolean;
  onCommit: (qty: number) => void;
}) {
  const current = group.defaultOrderQty ?? 1;
  const [value, setValue] = useState(String(current));
  useEffect(() => setValue(String(current)), [current]);

  const commit = () => {
    const n = Number(value);
    if (!Number.isInteger(n) || n < 1 || n > 50) {
      setValue(String(current));
      return;
    }
    if (n !== current) onCommit(n);
  };

  return (
    <input
      type="number"
      inputMode="numeric"
      min={1}
      max={50}
      disabled={disabled}
      value={value}
      onChange={(e) => setValue(e.target.value)}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === "Enter") (e.target as HTMLInputElement).blur();
      }}
      aria-label="기본 주문 수량"
      title="기본 주문 수량 (1~50)"
      className="w-12 px-1 py-0.5 border rounded text-xs text-right"
    />
  );
}

export default function SnackPendingView({
  grouped,
  busy,
  run,
  onRejectOne,
  onRejectBulk,
  setError,
  setNotice,
}: Props) {
  const [selItems, setSelItems] = useState<Set<number>>(new Set());
  const [selLines, setSelLines] = useState<Set<number>>(new Set());
  const [purchaseOpen, setPurchaseOpen] = useState(false);
  const [withBatch, setWithBatch] = useState(true);
  const [form, setForm] = useState<BatchFormState>(() => emptyBatchForm({}));
  const [stockBusy, setStockBusy] = useState(false);

  // 목록이 바뀌면 사라진 품목/신청은 선택에서 뺀다.
  useEffect(() => {
    const itemIds = new Set(grouped.map((g) => g.catalogItemId));
    const lineIds = new Set(grouped.flatMap((g) => g.lines.map((l) => l.id)));
    setSelItems((prev) => new Set(Array.from(prev).filter((id) => itemIds.has(id))));
    setSelLines((prev) => new Set(Array.from(prev).filter((id) => lineIds.has(id))));
  }, [grouped]);

  const clearSelection = () => {
    setSelItems(new Set());
    setSelLines(new Set());
  };

  const selection: SnackSelection = useMemo(() => {
    const requestIds: number[] = [];
    grouped.forEach((g) => {
      if (selItems.has(g.catalogItemId)) return;
      g.lines.forEach((l) => {
        if (selLines.has(l.id)) requestIds.push(l.id);
      });
    });
    return { requestIds, catalogItemIds: Array.from(selItems) };
  }, [grouped, selItems, selLines]);

  /** 선택에 걸린 품목별 요약 (모달·재고 확인용) */
  const selectedGroups = useMemo(() => {
    return grouped
      .map((g) => {
        if (selItems.has(g.catalogItemId)) {
          return { g, lines: g.lines, whole: true };
        }
        const lines = g.lines.filter((l) => selLines.has(l.id));
        return lines.length ? { g, lines, whole: false } : null;
      })
      .filter((x): x is { g: SnackGroupedPending; lines: SnackGroupedPending["lines"]; whole: boolean } => !!x);
  }, [grouped, selItems, selLines]);

  const selectedCount = selectedGroups.reduce((n, s) => n + s.lines.length, 0);
  const allSelected = grouped.length > 0 && grouped.every((g) => selItems.has(g.catalogItemId));

  const toggleItem = (g: SnackGroupedPending) => {
    setSelItems((prev) => {
      const next = new Set(prev);
      if (next.has(g.catalogItemId)) next.delete(g.catalogItemId);
      else next.add(g.catalogItemId);
      return next;
    });
    setSelLines((prev) => {
      const next = new Set(prev);
      g.lines.forEach((l) => next.delete(l.id));
      return next;
    });
  };

  const toggleLine = (id: number) => {
    setSelLines((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const toggleAll = () => {
    if (allSelected) clearSelection();
    else {
      setSelItems(new Set(grouped.map((g) => g.catalogItemId)));
      setSelLines(new Set());
    }
  };

  const batchItems: BatchFormItem[] = selectedGroups.map(({ g, lines }) => ({
    catalogItemId: g.catalogItemId,
    name: g.name,
    imageUrl: g.imageUrl,
    requestedQty: lines.reduce((n, l) => n + l.quantity, 0),
  }));

  const openPurchase = () => {
    const qty: Record<number, string> = {};
    selectedGroups.forEach(({ g, lines, whole }) => {
      const selQty = lines.reduce((n, l) => n + l.quantity, 0);
      qty[g.catalogItemId] = String(whole ? suggestedQty(g) : Math.max(selQty, g.defaultOrderQty ?? 1));
    });
    setForm(emptyBatchForm(qty));
    setWithBatch(true);
    setPurchaseOpen(true);
  };

  const submitPurchase = async () => {
    let batch;
    try {
      batch = withBatch ? toBatchInput(form, batchItems) : undefined;
    } catch (e) {
      setError(e instanceof Error ? e.message : "입력값을 확인하세요.");
      return;
    }
    const body = {
      action: "PURCHASE" as const,
      requestIds: selection.requestIds,
      catalogItemIds: selection.catalogItemIds,
      ...(batch ? { batch } : {}),
    };
    await run(async () => {
      const r = await adminBulkSnackRequests(body);
      setNotice(describeBulkResult("일괄 구매 완료", r));
      setPurchaseOpen(false);
      clearSelection();
    });
  };

  const checkStock = async () => {
    const ids = selectedGroups.map((s) => s.g.catalogItemId);
    setStockBusy(true);
    try {
      await run(async () => {
        const r = await adminCheckSnackStock(ids.length ? ids : undefined);
        setNotice(describeStockCheck(r));
      });
    } finally {
      setStockBusy(false);
    }
  };

  const totals = useMemo(
    () => ({
      items: grouped.length,
      requests: grouped.reduce((n, g) => n + g.requesterCount, 0),
      suggested: grouped.reduce((n, g) => n + suggestedQty(g), 0),
    }),
    [grouped]
  );

  return (
    <div className="space-y-3">
      <div className="sticky top-0 z-10 bg-white/95 backdrop-blur border rounded-xl px-3 py-2 flex flex-wrap items-center gap-2">
        <label className="flex items-center gap-1.5 text-xs text-gray-600">
          <input type="checkbox" checked={allSelected} onChange={toggleAll} disabled={grouped.length === 0} />
          전체
        </label>
        <span className="text-xs text-gray-500">
          선택 <b className="text-gray-800">{selectedCount}</b>건
          {selectedGroups.length > 0 ? ` · ${selectedGroups.length}품목` : ""}
        </span>
        <div className="flex flex-wrap gap-1 ml-auto">
          <button
            type="button"
            disabled={busy || selectedCount === 0}
            onClick={openPurchase}
            className="px-3 py-1.5 text-xs font-medium bg-forest-500 text-white rounded-lg disabled:opacity-50"
          >
            일괄 구매 완료
          </button>
          <button
            type="button"
            disabled={busy || selectedCount === 0}
            onClick={() => onRejectBulk(selection, clearSelection)}
            className="px-3 py-1.5 text-xs font-medium text-red-500 border border-red-200 rounded-lg disabled:opacity-50"
          >
            일괄 거절
          </button>
          <button
            type="button"
            disabled={busy || stockBusy}
            onClick={checkStock}
            title={selectedGroups.length ? "선택한 품목의 SSG 판매 상태 확인" : "대기·최근 품절 거절 품목의 SSG 판매 상태 확인"}
            className="px-3 py-1.5 text-xs font-medium bg-gray-100 text-gray-700 rounded-lg disabled:opacity-50"
          >
            {stockBusy ? "확인 중..." : selectedGroups.length ? "선택 재고 확인" : "재고 확인"}
          </button>
          <ExportButtons status="PENDING" onError={(m) => setError(m)} />
        </div>
      </div>

      {grouped.length > 0 && (
        <div className="text-xs text-gray-500 px-1">
          {totals.items}품목 · 신청 {totals.requests}명 · 권장 주문 합계 {totals.suggested}개
        </div>
      )}

      {grouped.length === 0 ? (
        <div className="text-center py-12 text-gray-400 text-sm">대기 중인 간식 요청이 없습니다.</div>
      ) : (
        grouped.map((g) => {
          const whole = selItems.has(g.catalogItemId);
          const soldOut = g.stockStatus === "SOLD_OUT";
          return (
            <div
              key={g.catalogItemId}
              className={`bg-white border rounded-xl p-3 sm:p-4 ${whole ? "border-forest-400" : ""} ${
                soldOut ? "bg-amber-50/40" : ""
              }`}
            >
              <div className="flex gap-3">
                <input
                  type="checkbox"
                  className="mt-1 shrink-0"
                  checked={whole}
                  onChange={() => toggleItem(g)}
                  aria-label={`${g.name} 전체 선택`}
                />
                <SsgItemImageLink
                  href={g.ssgUrl}
                  className="w-16 h-16 rounded-lg bg-gray-100 overflow-hidden shrink-0 block"
                >
                  {g.imageUrl ? (
                    <img src={toMediaUrl(g.imageUrl, "sm")} alt={g.name} className="w-full h-full object-cover" />
                  ) : null}
                </SsgItemImageLink>
                <div className="flex-1 min-w-0">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="font-medium text-gray-800">{g.name}</span>
                    <StockBadge status={g.stockStatus} checkedAt={g.stockCheckedAt} />
                  </div>
                  <a href={g.ssgUrl} target="_blank" rel="noreferrer" className="text-xs text-forest-500">
                    SSG에서 보기
                  </a>
                  <div className="text-sm text-gray-500 mt-1">
                    신청 {g.requesterCount}명 · {g.totalQty}개
                  </div>
                  <div className="flex flex-wrap items-center gap-x-3 gap-y-1 mt-1 text-xs text-gray-500">
                    <span>
                      권장 주문 <b className="text-forest-600 text-sm">{suggestedQty(g)}</b>개
                    </span>
                    <span className="flex items-center gap-1">
                      기본
                      <DefaultQtyInput
                        group={g}
                        disabled={busy}
                        onCommit={(n) => run(() => adminSetSnackDefaultOrderQty(g.catalogItemId, n))}
                      />
                    </span>
                    {g.stockCheckedAt && (
                      <span className="text-[11px] text-gray-400">
                        재고 확인 {formatKstMonthDayTime(g.stockCheckedAt)}
                      </span>
                    )}
                  </div>
                </div>
              </div>
              <div className="mt-3 overflow-x-auto">
                <table className="w-full text-sm">
                  <thead>
                    <tr className="text-left text-gray-400 border-b">
                      <th className="py-2 pr-2 w-6"></th>
                      <th className="py-2 pr-2">닉네임</th>
                      <th className="py-2 pr-2">시각</th>
                      <th className="py-2">처리</th>
                    </tr>
                  </thead>
                  <tbody>
                    {g.lines.map((line) => (
                      <tr key={line.id} className="border-b border-gray-50">
                        <td className="py-2 pr-2">
                          <input
                            type="checkbox"
                            checked={whole || selLines.has(line.id)}
                            disabled={whole}
                            onChange={() => toggleLine(line.id)}
                            aria-label="신청 선택"
                          />
                        </td>
                        <td className="py-2 pr-2">
                          {nickWithName(line.nickname, line.userName)}
                          {line.quantity > 1 ? <span className="text-xs text-gray-400"> ×{line.quantity}</span> : null}
                        </td>
                        <td className="py-2 pr-2 text-xs text-gray-500 whitespace-nowrap">
                          {formatKstDateTime(line.createdAt)}
                        </td>
                        <td className="py-2 whitespace-nowrap">
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => run(() => adminPurchaseSnackRequest(line.id))}
                            className="text-xs text-forest-500 mr-2"
                          >
                            구매 완료
                          </button>
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => onRejectOne(line.id)}
                            className="text-xs text-red-500"
                          >
                            거절
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          );
        })
      )}

      {purchaseOpen && (
        <div className="fixed inset-0 z-50 bg-black/40 flex items-end sm:items-center justify-center p-4">
          <div className="bg-white rounded-xl p-4 w-full max-w-lg space-y-3 max-h-[90vh] overflow-y-auto">
            <h3 className="font-semibold">일괄 구매 완료</h3>
            <p className="text-xs text-gray-500">
              {selectedCount}건 · {batchItems.length}품목을 구매 완료로 바꾸고 신청자에게 알림을 보냅니다.
              {batchItems.some((it) => grouped.find((g) => g.catalogItemId === it.catalogItemId)?.stockStatus === "SOLD_OUT") && (
                <span className="block text-amber-700 mt-1">품절 의심 품목이 포함되어 있습니다.</span>
              )}
            </p>
            <label className="flex items-center gap-2 text-sm">
              <input type="checkbox" checked={!withBatch} onChange={(e) => setWithBatch(!e.target.checked)} />
              회차 기록 없이 완료
            </label>
            {withBatch ? (
              <SnackBatchForm form={form} onChange={setForm} items={batchItems} disabled={busy} />
            ) : (
              <ul className="text-sm text-gray-600 list-disc pl-5">
                {batchItems.map((it) => (
                  <li key={it.catalogItemId}>
                    {it.name} · 신청 {it.requestedQty}개
                  </li>
                ))}
              </ul>
            )}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setPurchaseOpen(false)}
                className="px-3 py-1.5 text-sm text-gray-500"
              >
                닫기
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={submitPurchase}
                className="px-3 py-1.5 text-sm bg-forest-500 text-white rounded-lg disabled:opacity-50"
              >
                구매 완료 ({selectedCount}건)
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
