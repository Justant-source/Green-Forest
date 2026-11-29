"use client";

import { useState, useRef, useEffect } from "react";
import { useRouter } from "next/navigation";
import {
  timeRoomRanking,
  timeRoomRankingFirst,
  TimeRoomError,
  type TimeRoomState,
  type TimeRoomRankingList,
  type RankingFirstResponse,
} from "@/lib/timeroom/api";

interface ConfirmationState {
  type: "first" | null;
  questKey: string;
  cost: number;
}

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
  const router = useRouter();
  const [activeTab, setActiveTab] = useState<"OVERALL" | string>("OVERALL");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [rankingList, setRankingList] = useState<TimeRoomRankingList | null>(null);
  const [firstResult, setFirstResult] = useState<RankingFirstResponse | null>(null);
  const [showFirstModal, setShowFirstModal] = useState(false);
  const [confirmation, setConfirmation] = useState<ConfirmationState>({ type: null, questKey: "", cost: 0 });
  const inFlightRef = useRef(false);
  const refreshIntervalRef = useRef<ReturnType<typeof setInterval> | null>(null);

  // "시간의 방으로 돌아가기": 항상 /time-room/{id} 로 이동 (직접 링크로 진입해도 사이트를 벗어나지 않게)
  const handleClose = () => {
    onClose();
    router.replace(`/time-room/${eventId}`);
  };

  // Fetch ranking list for current tab
  const fetchRankingList = async (questKey: string) => {
    try {
      const data = await timeRoomRanking(eventId, questKey);
      setRankingList(data);
      setError(null);
    } catch (err) {
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
    }
  };

  // Load ranking list on tab change
  useEffect(() => {
    fetchRankingList(activeTab);
  }, [activeTab, eventId]);

  // Set up 10s refresh interval
  useEffect(() => {
    if (refreshIntervalRef.current) clearInterval(refreshIntervalRef.current);
    refreshIntervalRef.current = setInterval(() => {
      fetchRankingList(activeTab);
    }, 10000);

    return () => {
      if (refreshIntervalRef.current) clearInterval(refreshIntervalRef.current);
    };
  }, [activeTab, eventId]);

  const handleConfirmViewFirst = async () => {
    if (inFlightRef.current || state.myDrops < state.policy.firstViewCost)
      return;
    inFlightRef.current = true;

    try {
      setLoading(true);
      setError(null);

      const result = await timeRoomRankingFirst(eventId, activeTab);
      setFirstResult(result);

      // state 갱신
      onStateChange({
        ...state,
        myDrops: result.myDrops,
      });

      setShowFirstModal(true);
      setConfirmation({ type: null, questKey: "", cost: 0 });
    } catch (err) {
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
      setConfirmation({ type: null, questKey: "", cost: 0 });
    } finally {
      setLoading(false);
      inFlightRef.current = false;
    }
  };

  const handleViewFirst = () => {
    if (state.myDrops < state.policy.firstViewCost) return;
    setConfirmation({
      type: "first",
      questKey: activeTab,
      cost: state.policy.firstViewCost,
    });
  };

  const insufficientFirst = state.myDrops < state.policy.firstViewCost;

  const tabs = [
    { id: "OVERALL", label: "종합" },
    ...state.quests.map((q) => ({ id: q.key, label: q.title })),
  ];

  const getTabDisplayLabel = (tabId: string) => {
    const tab = tabs.find((t) => t.id === tabId);
    if (!tab) return "";
    const quest = state.quests.find((q) => q.key === tabId);
    const isLocked = quest?.locked ?? false;
    return isLocked ? "???" : tab.label;
  };

  const getMedalEmoji = (rank: number): string => {
    if (rank === 1) return "🥇";
    if (rank === 2) return "🥈";
    if (rank === 3) return "🥉";
    return "";
  };

  const isActiveQuestLocked = activeTab !== "OVERALL" && (state.quests.find((q) => q.key === activeTab)?.locked ?? false);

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
        {tabs.map((tab) => {
          const quest = state.quests.find((q) => q.key === tab.id);
          const isLocked = quest?.locked ?? false;
          const displayLabel = isLocked ? "???" : tab.label;

          return (
            <button
              key={tab.id}
              onClick={() => setActiveTab(tab.id)}
              className={`px-4 py-2 font-semibold text-sm whitespace-nowrap transition ${
                activeTab === tab.id
                  ? "text-indigo-600 border-b-2 border-indigo-600"
                  : "text-gray-600 hover:text-gray-900"
              }`}
            >
              {displayLabel}
            </button>
          );
        })}
      </div>

      {/* 랭킹 리스트 */}
      {rankingList && (
        <div className="bg-white rounded-lg border border-gray-200 p-4 space-y-4">
          <div className="text-sm font-semibold text-gray-700">
            참여자 {rankingList.participants}명
          </div>

          {rankingList.entries.length === 0 ? (
            <div className="text-center py-8 text-gray-500 text-sm">
              아직 참여자가 없어요
            </div>
          ) : (
            <div className="space-y-2 overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-xs text-gray-600 border-b border-gray-200">
                    <th className="text-left py-2 px-2 font-semibold w-12">순위</th>
                    <th className="text-left py-2 px-2 font-semibold flex-1">닉네임</th>
                    <th className="text-right py-2 px-2 font-semibold w-20">점수</th>
                  </tr>
                </thead>
                <tbody>
                  {rankingList.entries.map((entry) => (
                    <tr
                      key={entry.userId}
                      className={`border-b border-gray-100 ${
                        entry.me
                          ? "bg-indigo-50"
                          : "hover:bg-gray-50"
                      }`}
                    >
                      <td className="py-3 px-2 text-center font-semibold">
                        {getMedalEmoji(entry.rank)}{entry.rank}
                      </td>
                      <td className="py-3 px-2 text-gray-900">
                        {entry.nickname}
                      </td>
                      <td className="py-3 px-2 text-right font-semibold text-gray-900">
                        {entry.score !== null ? entry.score : "🔒 비공개"}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {/* 1위 점수 보기 버튼 */}
          <div className="pt-2 space-y-2">
            <button
              onClick={handleViewFirst}
              disabled={loading || insufficientFirst || isActiveQuestLocked || rankingList.entries.length === 0}
              className="w-full py-2 px-4 bg-white border border-indigo-300 hover:bg-indigo-50 disabled:bg-gray-100 disabled:border-gray-300 text-indigo-700 disabled:text-gray-500 rounded-lg font-semibold text-sm transition"
            >
              {insufficientFirst
                ? `💧${state.policy.firstViewCost} 부족 (필요: ${state.policy.firstViewCost - state.myDrops})`
                : `1위 점수 보기 (💧${state.policy.firstViewCost})`}
            </button>

            <p className="text-xs text-gray-600 text-center">
              1위의 점수는 물방울 {state.policy.firstViewCost}개로 확인할 수 있어요. 랭킹은 실시간으로 변해요.
            </p>
          </div>
        </div>
      )}

      {/* 정보 */}
      <div className="mt-4 text-center">
        <button
          onClick={handleClose}
          className="text-indigo-600 hover:text-indigo-700 font-semibold text-sm"
        >
          ← 시간의 방으로 돌아가기
        </button>
      </div>

      {/* 확인 모달 */}
      {confirmation.type && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black bg-opacity-40">
          <div className="bg-white rounded-lg shadow-xl max-w-sm mx-4 p-6 space-y-4">
            <h2 className="text-lg font-bold text-gray-900">
              1위 점수 보기
            </h2>

            <div className="space-y-2 text-sm text-gray-700">
              <p>
                물방울 <span className="font-semibold">{confirmation.cost}개</span>가 차감돼요.
              </p>
              <p className="text-gray-600">
                1위 점수를 볼까요?
              </p>
            </div>

            <div className="flex gap-3 pt-2">
              <button
                onClick={() => setConfirmation({ type: null, questKey: "", cost: 0 })}
                disabled={loading}
                className="flex-1 py-2 px-4 border border-gray-300 rounded-lg text-gray-700 hover:bg-gray-50 disabled:bg-gray-100 font-semibold text-sm transition"
              >
                취소
              </button>
              <button
                onClick={handleConfirmViewFirst}
                disabled={loading}
                className="flex-1 py-2 px-4 bg-indigo-600 hover:bg-indigo-700 disabled:bg-gray-300 text-white rounded-lg font-semibold text-sm transition"
              >
                {loading ? "진행 중..." : "확인"}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* 1위 점수 모달 */}
      {showFirstModal && firstResult && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black bg-opacity-40">
          <div className="bg-white rounded-lg shadow-xl max-w-sm mx-4 p-6 space-y-4">
            <h2 className="text-lg font-bold text-gray-900">
              {getTabDisplayLabel(activeTab)} 1위 점수
            </h2>

            <div className="bg-indigo-50 border border-indigo-200 rounded p-4 py-8 text-center space-y-2">
              {firstResult.score !== null ? (
                <div className="text-4xl font-bold text-indigo-600">
                  {firstResult.score}
                </div>
              ) : (
                <div className="text-lg text-gray-600">
                  아직 1위가 없어요
                </div>
              )}
            </div>

            <div className="text-xs text-gray-600 text-center">
              랭킹은 실시간으로 변해요. 다시 보려면 물방울이 다시 필요해요.
            </div>

            <button
              onClick={() => setShowFirstModal(false)}
              className="w-full py-2 px-4 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg font-semibold text-sm transition"
            >
              닫기
            </button>
          </div>
        </div>
      )}
    </>
  );
}
