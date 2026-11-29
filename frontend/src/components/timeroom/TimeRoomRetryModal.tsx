"use client";

import { useState } from "react";
import type { TimeRoomQuest } from "@/lib/timeroom/api";

interface TimeRoomRetryModalProps {
  quest: TimeRoomQuest;
  cost: number;
  myDrops: number;
  onConfirm: () => Promise<void>;
  onCancel: () => void;
}

export default function TimeRoomRetryModal({
  quest,
  cost,
  myDrops,
  onConfirm,
  onCancel,
}: TimeRoomRetryModalProps) {
  const [loading, setLoading] = useState(false);
  const insufficientDrops = myDrops < cost;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black bg-opacity-40">
      <div className="bg-white rounded-lg shadow-xl max-w-sm mx-4 p-6 space-y-4">
        <h2 className="text-lg font-bold text-gray-900">재도전 확인</h2>

        <div className="space-y-2 text-sm text-gray-700">
          <p>
            <span className="font-semibold">{quest.title}</span>에 재도전하시겠어요?
          </p>
          <p className="text-orange-600 font-semibold">
            💧{cost} 물방울이 차감됩니다.
          </p>
          <p className="text-gray-600">
            현재 물방울: <span className="font-semibold">{myDrops}💧</span>
          </p>
        </div>

        {insufficientDrops && (
          <div className="bg-red-50 border border-red-200 rounded p-3 text-xs text-red-700">
            물방울이 부족합니다. {cost - myDrops}💧 더 필요해요.
          </div>
        )}

        <div className="flex gap-3 pt-2">
          <button
            onClick={onCancel}
            disabled={loading}
            className="flex-1 py-2 px-4 border border-gray-300 rounded-lg text-gray-700 hover:bg-gray-50 disabled:bg-gray-100 font-semibold text-sm transition"
          >
            취소
          </button>
          <button
            onClick={async () => {
              setLoading(true);
              try {
                await onConfirm();
              } finally {
                setLoading(false);
              }
            }}
            disabled={loading || insufficientDrops}
            className="flex-1 py-2 px-4 bg-indigo-600 hover:bg-indigo-700 disabled:bg-gray-300 text-white rounded-lg font-semibold text-sm transition"
          >
            {loading ? "진행 중..." : "재도전"}
          </button>
        </div>
      </div>
    </div>
  );
}
