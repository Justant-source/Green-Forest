"use client";

import type { RankingSecondResponse, RankingMeResponse } from "@/lib/timeroom/api";

type RankingResult = RankingSecondResponse | RankingMeResponse;

function formatTimeAgo(dateString: string): string {
  const date = new Date(dateString);
  const now = new Date();
  const diffMs = now.getTime() - date.getTime();
  const diffSec = Math.floor(diffMs / 1000);
  const diffMin = Math.floor(diffSec / 60);
  const diffHour = Math.floor(diffMin / 60);
  const diffDay = Math.floor(diffHour / 24);

  if (diffSec < 60) return `${diffSec}초 전`;
  if (diffMin < 60) return `${diffMin}분 전`;
  if (diffHour < 24) return `${diffHour}시간 전`;
  return `${diffDay}일 전`;
}

interface TimeRoomRankingViewModalProps {
  title: string;
  type: "second" | "me";
  result: RankingResult;
  onClose: () => void;
}

export default function TimeRoomRankingViewModal({
  title,
  type,
  result,
  onClose,
}: TimeRoomRankingViewModalProps) {
  const isMeResult = type === "me";

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black bg-opacity-40">
      <div className="bg-white rounded-lg shadow-xl max-w-sm mx-4 p-6 space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-bold text-gray-900">{title}</h2>
          <button
            onClick={onClose}
            className="text-gray-400 hover:text-gray-600"
          >
            ✕
          </button>
        </div>

        <div className="space-y-3">
          {isMeResult ? (
            <div className="bg-indigo-50 border border-indigo-200 rounded p-4 space-y-2">
              <div className="flex justify-between items-center">
                <span className="text-sm text-gray-700">순위</span>
                <span className="text-lg font-bold text-indigo-600">
                  {(result as RankingMeResponse).rank}등
                </span>
              </div>
              <div className="flex justify-between items-center">
                <span className="text-sm text-gray-700">내 점수</span>
                <span className="text-lg font-bold text-indigo-600">
                  {(result as RankingMeResponse).score}
                </span>
              </div>
              <div className="flex justify-between items-center">
                <span className="text-sm text-gray-700">전체 참가자</span>
                <span className="text-lg font-bold text-indigo-600">
                  {(result as RankingMeResponse).total}명
                </span>
              </div>
            </div>
          ) : (
            <div className="bg-indigo-50 border border-indigo-200 rounded p-4 space-y-2">
              <div className="flex justify-between items-center">
                <span className="text-sm text-gray-700">2등 점수</span>
                <span className="text-lg font-bold text-indigo-600">
                  {(result as RankingSecondResponse).score ?? "없음"}
                </span>
              </div>
            </div>
          )}

          <div className="text-xs text-gray-500 text-center">
            조회 시각: {formatTimeAgo(result.viewedAt)}
          </div>
        </div>

        <button
          onClick={onClose}
          className="w-full py-2 px-4 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg font-semibold text-sm transition"
        >
          닫기
        </button>
      </div>
    </div>
  );
}
