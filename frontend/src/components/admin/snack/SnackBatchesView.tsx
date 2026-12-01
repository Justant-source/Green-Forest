"use client";

import { useState } from "react";
import { adminUpdateSnackOrderBatch, toMediaUrl } from "@/lib/api";
import { formatKstDateTime } from "@/lib/datetime";
import { SNACK_DELIVERY_LABELS, SnackOrderBatch } from "@/types";
import SnackBatchForm, { BatchFormItem, BatchFormState, toBatchInput } from "./SnackBatchForm";

interface Props {
  batches: SnackOrderBatch[];
  busy: boolean;
  run: (fn: () => Promise<unknown>) => Promise<void>;
  setError: (msg: string | null) => void;
  setNotice: (msg: string | null) => void;
}

function formFromBatch(b: SnackOrderBatch): BatchFormState {
  const qty: Record<number, string> = {};
  b.items.forEach((it) => {
    qty[it.catalogItemId] = String(it.orderQty);
  });
  return {
    ssgOrderNo: b.ssgOrderNo ?? "",
    totalAmount: b.totalAmount != null ? String(b.totalAmount) : "",
    deliveryType: b.deliveryType ?? "",
    expectedArrivalDate: b.expectedArrivalDate ?? "",
    memo: b.memo ?? "",
    qty,
  };
}

export default function SnackBatchesView({ batches, busy, run, setError, setNotice }: Props) {
  const [editing, setEditing] = useState<SnackOrderBatch | null>(null);
  const [form, setForm] = useState<BatchFormState | null>(null);

  const editItems: BatchFormItem[] = editing
    ? editing.items.map((it) => ({
        catalogItemId: it.catalogItemId,
        name: it.name,
        imageUrl: it.imageUrl,
        requestedQty: it.requestedQty,
      }))
    : [];

  const submit = async () => {
    if (!editing || !form) return;
    let body;
    try {
      body = toBatchInput(form, editItems);
    } catch (e) {
      setError(e instanceof Error ? e.message : "입력값을 확인하세요.");
      return;
    }
    await run(async () => {
      await adminUpdateSnackOrderBatch(editing.id, body);
      setNotice(`회차 #${editing.id} 수정했습니다.`);
      setEditing(null);
      setForm(null);
    });
  };

  if (batches.length === 0) {
    return <div className="text-center py-12 text-gray-400 text-sm">기록된 주문 회차가 없습니다.</div>;
  }

  return (
    <div className="space-y-3">
      {batches.map((b) => {
        const orderTotal = b.items.reduce((n, it) => n + it.orderQty, 0);
        return (
          <div key={b.id} className="bg-white border rounded-xl p-3 sm:p-4 space-y-2">
            <div className="flex flex-wrap items-start gap-2">
              <div className="flex-1 min-w-0">
                <div className="font-medium text-gray-800">
                  회차 #{b.id}
                  {b.ssgOrderNo ? <span className="ml-2 text-sm text-gray-500">주문 {b.ssgOrderNo}</span> : null}
                </div>
                <div className="text-xs text-gray-500 mt-0.5 flex flex-wrap gap-x-2">
                  <span>{b.totalAmount != null ? `${b.totalAmount.toLocaleString("ko-KR")}원` : "금액 미기록"}</span>
                  {b.deliveryType && <span>{SNACK_DELIVERY_LABELS[b.deliveryType]}</span>}
                  {b.expectedArrivalDate && <span>도착 예정 {b.expectedArrivalDate}</span>}
                  <span>신청 {b.requestCount}건 · 주문 {orderTotal}개</span>
                </div>
                <div className="text-[11px] text-gray-400 mt-0.5">
                  {formatKstDateTime(b.createdAt)}
                  {b.createdByNickname ? ` · ${b.createdByNickname}` : ""}
                </div>
              </div>
              <button
                type="button"
                disabled={busy}
                onClick={() => {
                  setEditing(b);
                  setForm(formFromBatch(b));
                }}
                className="text-xs px-3 py-1.5 rounded-lg bg-gray-100 text-gray-700 disabled:opacity-50"
              >
                편집
              </button>
            </div>
            {b.memo && <div className="text-xs text-gray-600 whitespace-pre-wrap">{b.memo}</div>}
            <ul className="divide-y divide-gray-50">
              {b.items.map((it) => (
                <li key={it.catalogItemId} className="flex items-center gap-2 py-1.5">
                  <div className="w-8 h-8 rounded bg-gray-100 overflow-hidden shrink-0">
                    {it.imageUrl ? (
                      <img src={toMediaUrl(it.imageUrl, "sm")} alt={it.name} className="w-full h-full object-cover" />
                    ) : null}
                  </div>
                  <span className="flex-1 min-w-0 text-sm truncate">{it.name}</span>
                  <span className="text-xs text-gray-500 whitespace-nowrap">
                    주문 <b className="text-gray-800">{it.orderQty}</b> / 신청 {it.requestedQty}
                  </span>
                </li>
              ))}
            </ul>
          </div>
        );
      })}

      {editing && form && (
        <div className="fixed inset-0 z-50 bg-black/40 flex items-end sm:items-center justify-center p-4">
          <div className="bg-white rounded-xl p-4 w-full max-w-lg space-y-3 max-h-[90vh] overflow-y-auto">
            <h3 className="font-semibold">회차 #{editing.id} 편집</h3>
            <SnackBatchForm form={form} onChange={setForm} items={editItems} disabled={busy} />
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => {
                  setEditing(null);
                  setForm(null);
                }}
                className="px-3 py-1.5 text-sm text-gray-500"
              >
                닫기
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={submit}
                className="px-3 py-1.5 text-sm bg-forest-500 text-white rounded-lg disabled:opacity-50"
              >
                저장
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
