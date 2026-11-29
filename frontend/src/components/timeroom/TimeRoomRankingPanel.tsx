"use client";

import { useState, useRef, useEffect } from "react";
import { useRouter } from "next/navigation";
import {
  timeRoomRanking,
  timeRoomRankingTop,
  TimeRoomError,
  type TimeRoomState,
  type TimeRoomRankingList,
} from "@/lib/timeroom/api";

interface ConfirmationState {
  type: "first" | null;
  questKey: string;
  cost: number;
  rank: number;
}

interface TimeRoomRankingPanelProps {
  eventId: number;
  state: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
  onClose: () => void;
  /** 이벤트 종료 후: 점수가 항상 공개되므로 잠금/물방울 UI와 자동 새로고침을 끈다 */
  ended?: boolean;
}

export default function TimeRoomRankingPanel({
  eventId,
  state,
  onStateChange,
  onClose,
  ended = false,
}: TimeRoomRankingPanelProps) {
  const router = useRouter();
  const [activeTab, setActiveTab] = useState<"OVERALL" | string>("OVERALL");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [rankingList, setRankingList] = useState<TimeRoomRankingList | null>(null);
  const [recvAt, setRecvAt] = useState(0);
  const [, setTick] = useState(0);
  const [confirmation, setConfirmation] = useState<ConfirmationState>({ type: null, questKey: "", cost: 0, rank: 1 });
  const inFlightRef = useRef(false);
  const refreshIntervalRef = useRef<ReturnType<typeof setInterval> | null>(null);

  // "시간의 방으로 돌아가기": 항상 /time-room/{id} 로 이동 (직접 링크로 진입해도 사이트를 벗어나지 않게)
  const handleClose = () => {
    onClose();
    router.replace(`/time-room/${eventId}`);
  };

  // Fetch ranking list for current tab
  const fetchSeqRef = useRef(0);
  const fetchRankingList = async (questKey: string) => {
    const seq = ++fetchSeqRef.current;
    try {
      const data = await timeRoomRanking(eventId, questKey);
      // 탭을 바꾼 뒤 늦게 도착한 이전 탭 응답은 무시 (느린 네트워크에서 목록이 뒤섞이는 문제 방지)
      if (seq !== fetchSeqRef.current) return;
      setRankingList(data);
      setRecvAt(Date.now());
      setError(null);
    } catch (err) {
      if (seq !== fetchSeqRef.current) return;
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
    }
  };

  // Load ranking list on tab change (이전 탭 목록은 즉시 비우고 로딩 표시)
  useEffect(() => {
    setRankingList(null);
    fetchRankingList(activeTab);
  }, [activeTab, eventId]);

  // Set up 10s refresh interval (종료 후에는 결과가 확정되어 자동 새로고침하지 않는다)
  useEffect(() => {
    if (ended) return undefined;
    if (refreshIntervalRef.current) clearInterval(refreshIntervalRef.current);
    refreshIntervalRef.current = setInterval(() => {
      fetchRankingList(activeTab);
    }, 10000);

    return () => {
      if (refreshIntervalRef.current) clearInterval(refreshIntervalRef.current);
    };
  }, [activeTab, eventId, ended]);

  // 잠금 해제 남은 시간(초) 표시용 1초 틱, 만료 시 목록 재조회
  useEffect(() => {
    const id = setInterval(() => {
      setTick((t) => t + 1);
    }, 1000);
    return () => clearInterval(id);
  }, []);
  // 순위별 잠금 해제 남은 시간(ms). 해제되지 않은 순위는 0
  const remainMsOf = (rank: number) => {
    const until = rankingList?.unlockedUntilMsByRank?.[String(rank)];
    return until && rankingList?.serverNowMs ? until - rankingList.serverNowMs - (Date.now() - recvAt) : 0;
  };
  const remains = [1, 2, 3].map(remainMsOf);
  const unlockedKey = remains.map((r) => (r > 0 ? 1 : 0)).join("");
  const wasUnlockedKeyRef = useRef("000");
  useEffect(() => {
    // 해제 중이던 순위가 만료되면 목록을 다시 불러와 점수를 다시 가린다
    const prev = wasUnlockedKeyRef.current;
    if ([0, 1, 2].some((i) => prev[i] === "1" && unlockedKey[i] === "0")) fetchRankingList(activeTab);
    wasUnlockedKeyRef.current = unlockedKey;
  }, [unlockedKey]);
  const anyUnlockedRemainMs = Math.max(0, ...remains);

  const handleConfirmViewFirst = async () => {
    if (inFlightRef.current || state.myDrops < state.policy.topViewCost)
      return;
    inFlightRef.current = true;

    try {
      setLoading(true);
      setError(null);

      const result = await timeRoomRankingTop(eventId, activeTab, confirmation.rank);

      // state 갱신
      onStateChange({
        ...state,
        myDrops: result.myDrops,
      });

      await fetchRankingList(activeTab);
      setConfirmation({ type: null, questKey: "", cost: 0, rank: 1 });
    } catch (err) {
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
      setConfirmation({ type: null, questKey: "", cost: 0, rank: 1 });
    } finally {
      setLoading(false);
      inFlightRef.current = false;
    }
  };

  const handleViewRank = (rank: number) => {
    if (ended) return;
    setConfirmation({
      type: "first",
      questKey: activeTab,
      cost: state.policy.topViewCost,
      rank,
    });
  };

  const insufficientFirst = state.myDrops < state.policy.topViewCost;

  const tabs = [
    { id: "OVERALL", label: "종합" },
    ...state.quests
      .filter((q) => q.key !== "GOOD_WORDS")
      .map((q) => ({ id: q.key, label: q.title })),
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

      {!rankingList && !error && (
        <div className="text-center py-10 text-gray-500 text-sm">불러오는 중...</div>
      )}
      {!rankingList && error && (
        <div className="text-center py-6">
          <button
            onClick={() => fetchRankingList(activeTab)}
            className="px-4 py-2 rounded-lg border border-indigo-300 text-indigo-700 text-sm font-semibold"
          >
            다시 불러오기
          </button>
        </div>
      )}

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
                        {entry.rank <= 3 ? (
                          <span className="text-2xl leading-none" aria-label={`${entry.rank}등`}>
                            {getMedalEmoji(entry.rank)}
                          </span>
                        ) : (
                          entry.rank
                        )}
                      </td>
                      <td className="py-3 px-2 text-gray-900">
                        {entry.nickname}
                      </td>
                      <td className="py-3 px-2 text-right font-semibold text-gray-900">
                        {entry.score !== null ? (
                          entry.score
                        ) : ended ? (
                          <span className="text-gray-400">—</span>
                        ) : (
                          <button
                            type="button"
                            onClick={() => handleViewRank(entry.rank)}
                            disabled={loading || isActiveQuestLocked}
                            aria-label={`${entry.rank}위 점수 잠금 해제`}
                            className="text-2xl leading-none bg-transparent border-0 p-0 cursor-pointer hover:scale-110 transition-transform disabled:opacity-50"
                          >
                            🔒
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {!ended && (
          <div className="pt-2 space-y-1">
            {anyUnlockedRemainMs > 0 ? (
              <p className="text-xs text-green-700 text-center font-semibold">
                🔓 공개 중 ·{" "}
                {remains
                  .map((r, i) => (r > 0 ? `${i + 1}위 ${Math.ceil(r / 1000)}초` : null))
                  .filter(Boolean)
                  .join(" · ")}{" "}
                남음
              </p>
            ) : (
              <p className="text-xs text-gray-600 text-center">
                순위의 🔒를 누르면 💧{state.policy.topViewCost}로 그 순위의 점수를 1분간 볼 수 있어요. 랭킹은 실시간으로 변해요.
              </p>
            )}
          </div>
          )}
        </div>
      )}

      {/* 정보 */}
      {!ended && (
      <div className="mt-4 text-center">
        <button
          onClick={handleClose}
          className="text-indigo-600 hover:text-indigo-700 font-semibold text-sm"
        >
          ← 시간의 방으로 돌아가기
        </button>
      </div>
      )}

      {/* 확인 모달 (종료 후에는 잠금 해제 자체가 없음) */}
      {!ended && confirmation.type && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black bg-opacity-40">
          <div className="bg-white rounded-lg shadow-xl max-w-sm mx-4 p-6 space-y-4">
            <h2 className="text-lg font-bold text-gray-900">
              {confirmation.rank}위 점수 잠금 해제
            </h2>

            <div className="space-y-2 text-sm text-gray-700">
              <p>
                물방울 <span className="font-semibold">{confirmation.cost}개</span>가 차감돼요.
              </p>
              <p className="text-gray-600">
                {confirmation.rank}위 점수를 1분 동안 볼 수 있어요. 해제할까요?
              </p>
            </div>

            <div className="flex gap-3 pt-2">
              <button
                onClick={() => setConfirmation({ type: null, questKey: "", cost: 0, rank: 1 })}
                disabled={loading}
                className="flex-1 py-2 px-4 border border-gray-300 rounded-lg text-gray-700 hover:bg-gray-50 disabled:bg-gray-100 font-semibold text-sm transition"
              >
                취소
              </button>
              <button
                onClick={handleConfirmViewFirst}
                disabled={loading || state.myDrops < confirmation.cost}
                className="flex-1 py-2 px-4 bg-indigo-600 hover:bg-indigo-700 disabled:bg-gray-300 text-white rounded-lg font-semibold text-sm transition"
              >
                {state.myDrops < confirmation.cost ? "물방울 부족" : loading ? "진행 중..." : "확인"}
              </button>
            </div>
          </div>
        </div>
      )}

    </>
  );
}
