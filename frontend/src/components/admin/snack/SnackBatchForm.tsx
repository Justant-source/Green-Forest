"use client";

import { toMediaUrl } from "@/lib/api";
import { todayKstDateString } from "@/lib/datetime";
import {
  SNACK_DELIVERY_LABELS,
  SnackDeliveryType,
  SnackOrderBatchInput,
} from "@/types";

export interface BatchFormItem {
  catalogItemId: number;
  name: string;
  imageUrl: string | null;
  /** 이 회차에 묶이는 신청 수량(참고용) */
  requestedQty: number;
}

export interface BatchFormState {
  ssgOrderNo: string;
  totalAmount: string;
  deliveryType: SnackDeliveryType | "";
  expectedArrivalDate: string;
  memo: string;
  /** catalogItemId → 주문 수량 입력값 */
  qty: Record<number, string>;
}

export const DELIVERY_TYPES: SnackDeliveryType[] = ["DAY", "PARCEL", "MIXED"];

export function emptyBatchForm(qty: Record<number, string>): BatchFormState {
  return { ssgOrderNo: "", totalAmount: "", deliveryType: "", expectedArrivalDate: "", memo: "", qty };
}

/**
 * 폼 → API 입력. 잘못된 값이면 에러 문자열을 던진다.
 * 서버 PATCH 는 null = 유지, "" = 비움이라 문자열 필드는 빈 문자열로 보낸다.
 * 금액·배송 구분은 비우면 null(유지)이다.
 */
export function toBatchInput(form: BatchFormState, items: BatchFormItem[]): SnackOrderBatchInput {
  const out: SnackOrderBatchInput = {};
  const orderNo = form.ssgOrderNo.trim();
  out.ssgOrderNo = orderNo;
  const amountRaw = form.totalAmount.replace(/[,\s원]/g, "");
  if (amountRaw) {
    const n = Number(amountRaw);
    if (!Number.isInteger(n) || n < 0) throw new Error("총 결제금액은 0 이상의 정수로 입력하세요.");
    out.totalAmount = n;
  } else {
    out.totalAmount = null;
  }
  out.deliveryType = form.deliveryType || null;
  if (form.expectedArrivalDate && !/^\d{4}-\d{2}-\d{2}$/.test(form.expectedArrivalDate)) {
    throw new Error("도착 예정일 형식이 올바르지 않습니다.");
  }
  out.expectedArrivalDate = form.expectedArrivalDate;
  out.memo = form.memo.trim();
  out.items = items.map((it) => {
    const n = Number(form.qty[it.catalogItemId]);
    if (!Number.isInteger(n) || n < 1 || n > 999) {
      throw new Error(`${it.name}: 주문 수량은 1~999 정수로 입력하세요.`);
    }
    return { catalogItemId: it.catalogItemId, orderQty: n };
  });
  return out;
}

export default function SnackBatchForm({
  form,
  onChange,
  items,
  disabled,
}: {
  form: BatchFormState;
  onChange: (next: BatchFormState) => void;
  items: BatchFormItem[];
  disabled?: boolean;
}) {
  const set = <K extends keyof BatchFormState>(key: K, value: BatchFormState[K]) =>
    onChange({ ...form, [key]: value });

  return (
    <div className="space-y-3">
      <div className="space-y-2 max-h-56 overflow-y-auto pr-1">
        {items.map((it) => (
          <div key={it.catalogItemId} className="flex items-center gap-2">
            <div className="w-9 h-9 rounded bg-gray-100 overflow-hidden shrink-0">
              {it.imageUrl ? (
                <img src={toMediaUrl(it.imageUrl, "sm")} alt={it.name} className="w-full h-full object-cover" />
              ) : null}
            </div>
            <div className="flex-1 min-w-0">
              <div className="text-sm truncate">{it.name}</div>
              <div className="text-[11px] text-gray-400">신청 {it.requestedQty}개</div>
            </div>
            <input
              type="number"
              inputMode="numeric"
              min={1}
              max={999}
              disabled={disabled}
              value={form.qty[it.catalogItemId] ?? ""}
              onChange={(e) => set("qty", { ...form.qty, [it.catalogItemId]: e.target.value })}
              aria-label={`${it.name} 주문 수량`}
              className="w-16 px-2 py-1 border rounded text-sm text-right"
            />
            <span className="text-xs text-gray-400">개</span>
          </div>
        ))}
      </div>
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
        <label className="text-xs text-gray-500 space-y-1">
          <span>SSG 주문번호</span>
          <input
            type="text"
            maxLength={40}
            disabled={disabled}
            value={form.ssgOrderNo}
            onChange={(e) => set("ssgOrderNo", e.target.value)}
            className="w-full px-2 py-1.5 border rounded text-sm text-gray-800"
          />
        </label>
        <label className="text-xs text-gray-500 space-y-1">
          <span>총 결제금액(원)</span>
          <input
            type="text"
            inputMode="numeric"
            disabled={disabled}
            value={form.totalAmount}
            onChange={(e) => set("totalAmount", e.target.value)}
            className="w-full px-2 py-1.5 border rounded text-sm text-gray-800"
          />
        </label>
        <label className="text-xs text-gray-500 space-y-1">
          <span>도착 예정일</span>
          <input
            type="date"
            min={todayKstDateString()}
            disabled={disabled}
            value={form.expectedArrivalDate}
            onChange={(e) => set("expectedArrivalDate", e.target.value)}
            className="w-full px-2 py-1.5 border rounded text-sm text-gray-800"
          />
        </label>
        <div className="text-xs text-gray-500 space-y-1">
          <span>배송 구분</span>
          <div className="flex flex-wrap gap-1">
            {DELIVERY_TYPES.map((d) => (
              <button
                key={d}
                type="button"
                disabled={disabled}
                onClick={() => set("deliveryType", form.deliveryType === d ? "" : d)}
                className={`px-2.5 py-1 rounded-full text-xs ${
                  form.deliveryType === d ? "bg-forest-500 text-white" : "bg-gray-100 text-gray-600"
                }`}
              >
                {SNACK_DELIVERY_LABELS[d]}
              </button>
            ))}
          </div>
        </div>
      </div>
      <label className="block text-xs text-gray-500 space-y-1">
        <span>메모</span>
        <textarea
          maxLength={200}
          rows={2}
          disabled={disabled}
          value={form.memo}
          onChange={(e) => set("memo", e.target.value)}
          className="w-full px-2 py-1.5 border rounded text-sm text-gray-800"
        />
      </label>
    </div>
  );
}
