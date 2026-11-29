"use client";

import { useState, useRef } from "react";
import TimeRoomRankingViewModal from "./TimeRoomRankingViewModal";
import {
  timeRoomRankingSecond,
  timeRoomRankingMe,
  TimeRoomError,
  type TimeRoomState,
  type RankingSecondResponse,
  type RankingMeResponse,
} from "@/lib/timeroom/api";

interface TimeRoomRankingPanelProps {
  eventId: number;
  state: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
  onClose: () => void;
}

export default function TimeRoomRankingPanel({
  eventId,
  state,
  onStateChange,
  onClose,
}: TimeRoomRankingPanelProps) {
  const [activeTab, setActiveTab] = useState<"OVERALL" | string>("OVERALL");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [secondResult, setSecondResult] = useState<RankingSecondResponse | null>(null);
  const [meResult, setMeResult] = useState<RankingMeResponse | null>(null);
  const [showSecondModal, setShowSecondModal] = useState(false);
  const [showMeModal, setShowMeModal] = useState(false);
  const inFlightRef = useRef(false);

  const handleViewSecond = async () => {
    if (inFlightRef.current || state.myDrops < state.policy.secondViewCost)
      return;
    inFlightRef.current = true;

    try {
      setLoading(true);
      setError(null);

      const result = await timeRoomRankingSecond(eventId, activeTab);
      setSecondResult(result);

      // state 갱신
      onStateChange({
        ...state,
        myDrops: result.myDrops,
      });

      setShowSecondModal(true);
    } catch (err) {
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
    } finally {
      setLoading(false);
      inFlightRef.current = false;
    }
  };

  const handleViewMe = async () => {
    if (inFlightRef.current || state.myDrops < state.policy.selfViewCost)
      return;
    inFlightRef.current = true;

    try {
      setLoading(true);
      setError(null);

      const result = await timeRoomRankingMe(eventId, activeTab);
      setMeResult(result);

      // state 갱신
      onStateChange({
        ...state,
        myDrops: result.myDrops,
      });

      setShowMeModal(true);
    } catch (err) {
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
    } finally {
      setLoading(false);
      inFlightRef.current = false;
    }
  };

  const insufficientSecond = state.myDrops < state.policy.secondViewCost;
  const insufficientMe = state.myDrops < state.policy.selfViewCost;

  const tabs = [
    { id: "OVERALL", label: "종합" },
    ...state.quests.map((q) => ({ id: q.key, label: q.title })),
  ];

  return (
    <>
      {error && (
        <div className="bg-red-50 border border-red-200 rounded-lg p-3 text-red-700 text-sm mb-4">
          {error}
          <button
            onClick={() => setError(null)}
            className="ml-2 underline hover:no-underline"
          >
            닫기
          </button>
        </div>
      )}

      {/* 탭 */}
      <div className="flex gap-2 overflow-x-auto pb-3 mb-4 border-b border-gray-200">
        {tabs.map((tab) => (
          <button
            key={tab.id}
            onClick={() => setActiveTab(tab.id)}
            className={`px-4 py-2 font-semibold text-sm whitespace-nowrap transition ${
              activeTab === tab.id
                ? "text-indigo-600 border-b-2 border-indigo-600"
                : "text-gray-600 hover:text-gray-900"
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {/* 조회 버튼 */}
      <div className="bg-blue-50 border border-blue-200 rounded-lg p-4 space-y-3">
        <p className="text-xs text-gray-700 font-semibold">
          💡 랭킹은 실시간으로 변합니다. 다시 확인하려면 물방울이 다시 필요합니다.
        </p>

        <div className="space-y-2">
          <button
            onClick={handleViewSecond}
            disabled={loading || insufficientSecond}
            className="w-full py-2 px-4 bg-white border border-indigo-300 hover:bg-indigo-50 disabled:bg-gray-100 disabled:border-gray-300 text-indigo-700 disabled:text-gray-500 rounded-lg font-semibold text-sm transition"
          >
            {insufficientSecond
              ? `💧${state.policy.secondViewCost} 부족 (필요: ${state.policy.secondViewCost - state.myDrops})`
              : `💧${state.policy.secondViewCost} 2등 점수 보기`}
          </button>

          <button
            onClick={handleViewMe}
            disabled={loading || insufficientMe}
            className="w-full py-2 px-4 bg-white border border-indigo-300 hover:bg-indigo-50 disabled:bg-gray-100 disabled:border-gray-300 text-indigo-700 disabled:text-gray-500 rounded-lg font-semibold text-sm transition"
          >
            {insufficientMe
              ? `💧${state.policy.selfViewCost} 부족 (필요: ${state.policy.selfViewCost - state.myDrops})`
              : `💧${state.policy.selfViewCost} 내 순위 보기`}
          </button>
        </div>

        <p className="text-xs text-gray-600">
          현재 물방울: <span className="font-semibold">{state.myDrops}💧</span>
        </p>
      </div>

      {/* 정보 */}
      <div className="mt-4 text-center">
        <button
          onClick={onClose}
          className="text-indigo-600 hover:text-indigo-700 font-semibold text-sm"
        >
          ← 허브로 돌아가기
        </button>
      </div>

      {/* 모달 */}
      {showSecondModal && secondResult && (
        <TimeRoomRankingViewModal
          title="2등 점수"
          type="second"
          result={secondResult}
          onClose={() => setShowSecondModal(false)}
        />
      )}

      {showMeModal && meResult && (
        <TimeRoomRankingViewModal
          title="내 순위"
          type="me"
          result={meResult}
          onClose={() => setShowMeModal(false)}
        />
      )}
    </>
  );
}
