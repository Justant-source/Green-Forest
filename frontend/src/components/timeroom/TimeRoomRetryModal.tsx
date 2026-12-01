"use client";

import { useState } from "react";
import { xmasBtn, xmasModal, xmasNotice } from "./christmas/theme";
import type { TimeRoomQuest } from "@/lib/timeroom/api";

interface TimeRoomRetryModalProps {
  quest: TimeRoomQuest;
  cost: number;
  myDrops: number;
  onConfirm: () => Promise<void>;
  onCancel: () => void;
  /** 재도전 요청 실패 메시지(모달 안에 표시) */
  errorMessage?: string | null;
}

export default function TimeRoomRetryModal({
  quest,
  cost,
  myDrops,
  onConfirm,
  onCancel,
  errorMessage,
}: TimeRoomRetryModalProps) {
  const [loading, setLoading] = useState(false);
  const insufficientDrops = myDrops < cost;

  return (
    <div className={xmasModal.overlay}>
      <div className={`${xmasModal.panel} xmas-pop`}>
        <h2 className={xmasModal.title}>재도전 확인</h2>

        <div className={xmasModal.body}>
          <p>
            <span className="font-semibold">{quest.title}</span>에 재도전하시겠어요?
          </p>
          <p className="font-bold text-red-600">
            💧{cost} 물방울이 차감됩니다.
          </p>
          <p className="text-gray-600">
            현재 물방울: <span className="font-semibold">{myDrops}💧</span>
          </p>
        </div>

        {insufficientDrops && (
          <div className={xmasNotice.error}>
            물방울이 부족합니다. {cost - myDrops}💧 더 필요해요.
          </div>
        )}

        {errorMessage && (
          <div className={xmasNotice.error} role="alert">
            {errorMessage}
          </div>
        )}

        <div className={xmasModal.actions}>
          <button
            onClick={onCancel}
            disabled={loading}
            className={`flex-1 py-2.5 text-sm ${xmasBtn.ghost}`}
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
            className={`flex-1 py-2.5 text-sm ${xmasBtn.primary}`}
          >
            {loading ? "진행 중..." : "재도전"}
          </button>
        </div>
      </div>
    </div>
  );
}
