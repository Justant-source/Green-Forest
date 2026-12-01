"use client";

import { useEffect, useState } from "react";
import { nickWithName } from "@/lib/displayName";
import {
  adminBulkSnackRequests,
  adminRestoreSnackRequest,
  adminSetSnackMemo,
} from "@/lib/api";
import { formatKstDateTime, formatKstMonthDayTime } from "@/lib/datetime";
import { AdminSnackHistoryItem, SnackHistoryStatusFilter } from "@/types";
import { ExportButtons, StockBadge, describeBulkResult } from "./snackUi";

const FILTERS: { key: SnackHistoryStatusFilter; label: string }[] = [
  { key: "ALL", label: "전체" },
  { key: "PURCHASED", label: "구매 완료" },
  { key: "REJECTED", label: "거절" },
];

type RestoreTarget = { row: AdminSnackHistoryItem; target: "PENDING" | "PURCHASED" } | null;

interface Props {
  rows: AdminSnackHistoryItem[];
  status: SnackHistoryStatusFilter;
  onStatusChange: (s: SnackHistoryStatusFilter) => void;
  busy: boolean;
  run: (fn: () => Promise<unknown>) => Promise<void>;
  onRejectPurchased: (id: number) => void;
  setError: (msg: string | null) => void;
  setNotice: (msg: string | null) => void;
}

export default function SnackHistoryView({
  rows,
  status,
  onStatusChange,
  busy,
  run,
  onRejectPurchased,
  setError,
  setNotice,
}: Props) {
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [memoRow, setMemoRow] = useState<AdminSnackHistoryItem | null>(null);
  const [memoText, setMemoText] = useState("");
  const [memoNotify, setMemoNotify] = useState(true);
  const [restore, setRestore] = useState<RestoreTarget>(null);
  const [restoreMemo, setRestoreMemo] = useState("");

  useEffect(() => {
    const rejected = new Set(rows.filter((r) => r.status === "REJECTED").map((r) => r.id));
    setSelected((prev) => new Set(Array.from(prev).filter((id) => rejected.has(id))));
  }, [rows]);

  const rejectedRows = rows.filter((r) => r.status === "REJECTED");
  const allSelected = rejectedRows.length > 0 && rejectedRows.every((r) => selected.has(r.id));

  const toggle = (id: number) =>
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });

  const bulkRestore = () => {
    const ids = Array.from(selected);
    if (ids.length === 0) return;
    if (!confirm(`거절된 ${ids.length}건을 대기로 되돌릴까요?`)) return;
    run(async () => {
      const r = await adminBulkSnackRequests({ action: "RESTORE_PENDING", requestIds: ids });
      setNotice(describeBulkResult("대기로 복구", r));
      setSelected(new Set());
    });
  };

  const openMemo = (row: AdminSnackHistoryItem) => {
    setMemoRow(row);
    setMemoText(row.adminMemo ?? "");
    setMemoNotify(true);
  };

  const submitMemo = async () => {
    if (!memoRow) return;
    const text = memoText.trim();
    if (!text && memoNotify) {
      setError("메모를 입력하세요. 메모를 지우려면 알림 전송을 끄세요.");
      return;
    }
    await run(async () => {
      await adminSetSnackMemo(memoRow.id, text, memoNotify);
      setNotice(text ? (memoNotify ? "메모를 저장하고 알림을 보냈습니다." : "메모를 저장했습니다.") : "메모를 지웠습니다.");
      setMemoRow(null);
    });
  };

  const submitRestore = async () => {
    if (!restore) return;
    const memo = restoreMemo.trim();
    await run(async () => {
      await adminRestoreSnackRequest(restore.row.id, restore.target, memo || undefined);
      setNotice(restore.target === "PENDING" ? "대기로 복구했습니다." : "구매 완료로 변경했습니다.");
      setRestore(null);
      setRestoreMemo("");
    });
  };

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        {FILTERS.map((f) => (
          <button
            key={f.key}
            type="button"
            onClick={() => onStatusChange(f.key)}
            className={`px-3 py-1 rounded-full text-xs ${
              status === f.key ? "bg-gray-800 text-white" : "bg-gray-100 text-gray-600"
            }`}
          >
            {f.label}
          </button>
        ))}
        <div className="flex flex-wrap items-center gap-1 ml-auto">
          <button
            type="button"
            disabled={busy || selected.size === 0}
            onClick={bulkRestore}
            className="px-3 py-1.5 text-xs font-medium bg-forest-500 text-white rounded-lg disabled:opacity-50"
          >
            대기로 복구{selected.size ? ` (${selected.size})` : ""}
          </button>
          <ExportButtons status={status} onError={(m) => setError(m)} />
        </div>
      </div>

      <div className="overflow-x-auto">
        {rows.length === 0 ? (
          <div className="text-center py-12 text-gray-400 text-sm">처리된 간식 이력이 없습니다.</div>
        ) : (
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-gray-400 border-b">
                <th className="py-2 pr-2 w-6">
                  <input
                    type="checkbox"
                    checked={allSelected}
                    disabled={rejectedRows.length === 0}
                    onChange={() =>
                      setSelected(allSelected ? new Set() : new Set(rejectedRows.map((r) => r.id)))
                    }
                    aria-label="거절 전체 선택"
                  />
                </th>
                <th className="py-2 pr-2">처리</th>
                <th className="py-2 pr-2">상태</th>
                <th className="py-2 pr-2">닉네임</th>
                <th className="py-2 pr-2">상품</th>
                <th className="py-2 pr-2">사유 · 메모</th>
                <th className="py-2"></th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => {
                const rejected = row.status === "REJECTED";
                return (
                  <tr key={row.id} className="border-b border-gray-50 align-top">
                    <td className="py-2 pr-2">
                      {rejected && (
                        <input
                          type="checkbox"
                          checked={selected.has(row.id)}
                          onChange={() => toggle(row.id)}
                          aria-label="선택"
                        />
                      )}
                    </td>
                    <td className="py-2 pr-2 whitespace-nowrap text-xs text-gray-500">
                      {formatKstDateTime(row.purchasedAt || row.rejectedAt || row.createdAt)}
                    </td>
                    <td className="py-2 pr-2 whitespace-nowrap">
                      {row.status === "PURCHASED" ? "구매 완료" : rejected ? "거절" : "대기"}
                      {row.orderBatchId ? (
                        <span className="block text-[10px] text-gray-400">회차 #{row.orderBatchId}</span>
                      ) : null}
                    </td>
                    <td className="py-2 pr-2">{nickWithName(row.nickname, row.userName)}</td>
                    <td className="py-2 pr-2 min-w-[8rem]">
                      <div>{row.name}</div>
                      <div className="flex flex-wrap gap-1 mt-0.5">
                        {row.restockSuspected && (
                          <span className="text-[10px] font-medium px-2 py-0.5 rounded-full bg-forest-50 text-forest-600 whitespace-nowrap">
                            재입고됨
                          </span>
                        )}
                        <StockBadge status={row.stockStatus} checkedAt={row.stockCheckedAt} showInStock={false} />
                      </div>
                    </td>
                    <td className="py-2 pr-2 text-xs text-gray-500 min-w-[8rem]">
                      {rejected
                        ? `${row.rejectReasonLabel || ""}${row.rejectNote ? ` · ${row.rejectNote}` : ""}`
                        : "—"}
                      {row.adminMemo && (
                        <div className="mt-1 text-gray-700" title={row.adminMemoAt ? formatKstDateTime(row.adminMemoAt) : undefined}>
                          메모: {row.adminMemo}
                          {row.adminMemoAt ? (
                            <span className="text-gray-400"> · {formatKstMonthDayTime(row.adminMemoAt)}</span>
                          ) : null}
                        </div>
                      )}
                    </td>
                    <td className="py-2 whitespace-nowrap text-right">
                      <div className="flex flex-col items-end gap-1">
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => openMemo(row)}
                          className="text-xs text-gray-600"
                        >
                          메모
                        </button>
                        {rejected && (
                          <>
                            <button
                              type="button"
                              disabled={busy}
                              onClick={() => setRestore({ row, target: "PENDING" })}
                              className="text-xs text-forest-500"
                            >
                              대기로 복구
                            </button>
                            <button
                              type="button"
                              disabled={busy}
                              onClick={() => setRestore({ row, target: "PURCHASED" })}
                              className="text-xs text-forest-600"
                            >
                              구매 완료로 변경
                            </button>
                          </>
                        )}
                        {row.status === "PURCHASED" && (
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => onRejectPurchased(row.id)}
                            className="text-xs text-red-500"
                          >
                            거절로 변경
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </div>

      {memoRow && (
        <div className="fixed inset-0 z-50 bg-black/40 flex items-end sm:items-center justify-center p-4">
          <div className="bg-white rounded-xl p-4 w-full max-w-sm space-y-3">
            <h3 className="font-semibold">관리자 메모</h3>
            <div className="text-xs text-gray-500">
              {nickWithName(memoRow.nickname, memoRow.userName)} · {memoRow.name}
            </div>
            <textarea
              maxLength={200}
              rows={3}
              value={memoText}
              onChange={(e) => setMemoText(e.target.value)}
              placeholder="신청자에게 보여 줄 메모 (최대 200자)"
              className="w-full px-3 py-2 border rounded-lg text-sm"
            />
            <label className="flex items-center gap-2 text-sm">
              <input type="checkbox" checked={memoNotify} onChange={(e) => setMemoNotify(e.target.checked)} />
              신청자에게 알림 보내기
            </label>
            <p className="text-[11px] text-gray-400">메모를 비우고 알림을 끄면 메모가 지워집니다.</p>
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setMemoRow(null)} className="px-3 py-1.5 text-sm text-gray-500">
                닫기
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={submitMemo}
                className="px-3 py-1.5 text-sm bg-forest-500 text-white rounded-lg disabled:opacity-50"
              >
                저장
              </button>
            </div>
          </div>
        </div>
      )}

      {restore && (
        <div className="fixed inset-0 z-50 bg-black/40 flex items-end sm:items-center justify-center p-4">
          <div className="bg-white rounded-xl p-4 w-full max-w-sm space-y-3">
            <h3 className="font-semibold">
              {restore.target === "PENDING" ? "대기로 복구" : "구매 완료로 변경"}
            </h3>
            <div className="text-xs text-gray-500">
              {nickWithName(restore.row.nickname, restore.row.userName)} · {restore.row.name}
              {restore.row.restockSuspected ? " · 재입고됨" : ""}
            </div>
            <textarea
              maxLength={200}
              rows={2}
              value={restoreMemo}
              onChange={(e) => setRestoreMemo(e.target.value)}
              placeholder="메모 (선택, 알림에 함께 표시)"
              className="w-full px-3 py-2 border rounded-lg text-sm"
            />
            <p className="text-[11px] text-gray-400">신청자에게 알림이 갑니다.</p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => {
                  setRestore(null);
                  setRestoreMemo("");
                }}
                className="px-3 py-1.5 text-sm text-gray-500"
              >
                닫기
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={submitRestore}
                className="px-3 py-1.5 text-sm bg-forest-500 text-white rounded-lg disabled:opacity-50"
              >
                {restore.target === "PENDING" ? "대기로 복구" : "구매 완료로 변경"}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
