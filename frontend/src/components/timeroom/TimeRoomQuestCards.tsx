"use client";

import { parseKstWall } from "@/lib/datetime";
import { useState, useRef, useEffect } from "react";
import TimeRoomRetryModal from "./TimeRoomRetryModal";
import { timeRoomStartAttempt, timeRoomState, TimeRoomError } from "@/lib/timeroom/api";
import type { TimeRoomState, TimeRoomQuest, TimeRoomPolicy, QuestAttempt } from "@/lib/timeroom/api";

interface TimeRoomQuestCardsProps {
  eventId: number;
  quests: TimeRoomQuest[];
  policy: TimeRoomPolicy;
  myDrops: number;
  state: TimeRoomState;
  onQuestSelect: (quest: TimeRoomQuest, attempt: QuestAttempt) => void;
  onStateChange: (state: TimeRoomState) => void;
}

function LockedQuestCard({ quest, state, onOpen }: { quest: TimeRoomQuest; state: TimeRoomState; onOpen: () => void }) {
  const [countdown, setCountdown] = useState<string>("");
  const [opened, setOpened] = useState(false);
  const countdownIntervalRef = useRef<NodeJS.Timeout | null>(null);

  useEffect(() => {
    // serverNow는 KST 벽시계 문자열 → 실제 epoch로 변환해 기기 시계와의 오프셋을 한 번 계산
    const serverBase = parseKstWall(state.serverNow)?.getTime() ?? Date.now();
    const offset = serverBase - Date.now();
    const updateCountdown = () => {
      if (!quest.openAtMs) return;

      const serverNow = Date.now() + offset;
      const msUntilOpen = quest.openAtMs - serverNow;

      if (msUntilOpen <= 0) {
        setOpened(true);
        // Could trigger refresh here
        return;
      }

      const hours = Math.floor(msUntilOpen / (1000 * 60 * 60));
      const minutes = Math.floor((msUntilOpen % (1000 * 60 * 60)) / (1000 * 60));
      const seconds = Math.floor((msUntilOpen % (1000 * 60)) / 1000);

      setOpened(false);
      setCountdown(`${hours}시간 ${String(minutes).padStart(2, '0')}분 ${String(seconds).padStart(2, '0')}초 후 오픈`);
    };

    updateCountdown();
    countdownIntervalRef.current = setInterval(updateCountdown, 1000);

    return () => {
      if (countdownIntervalRef.current) {
        clearInterval(countdownIntervalRef.current);
      }
    };
  }, [quest.openAtMs, state]);

  // 오픈 시각은 항상 KST(UTC+9)로 표시 (기기 시간대 무관)
  const openHour = quest.openAtMs ? new Date(quest.openAtMs + 9 * 3600 * 1000).getUTCHours() : 0;

  return (
    <div className="bg-gradient-to-br from-purple-900 via-purple-800 to-indigo-900 border border-purple-500 rounded-lg p-4 hover:shadow-lg transition relative overflow-hidden">
      {/* Shimmer effect background */}
      <div className="absolute inset-0 opacity-20 animate-pulse"></div>

      <div className="absolute top-3 right-3 z-10 text-right text-purple-200">
        <div className="text-2xl leading-none mb-1">🔒</div>
        <p className="text-xs">{String(openHour).padStart(2, '0')}:00 오픈</p>
      </div>

      <div className="relative z-10 flex items-center justify-center py-4">
        <div className="text-8xl font-black text-purple-100 leading-none drop-shadow-[0_0_18px_rgba(216,180,254,0.8)]">?</div>
      </div>

      <div className="relative z-10">
        <button
          type="button"
          disabled={!opened}
          onClick={onOpen}
          className={`w-full py-2.5 rounded-lg text-sm font-bold tabular-nums transition ${
            opened
              ? "bg-gradient-to-r from-yellow-300 to-amber-400 text-indigo-950 shadow-lg hover:from-yellow-200 hover:to-amber-300"
              : "bg-purple-950/60 text-purple-300 cursor-not-allowed"
          }`}
        >
          {opened ? "입장하기" : countdown || "…"}
        </button>
      </div>
    </div>
  );
}

export default function TimeRoomQuestCards({
  eventId,
  quests,
  myDrops,
  state,
  onQuestSelect,
  onStateChange,
}: TimeRoomQuestCardsProps) {
  const [selectedQuest, setSelectedQuest] = useState<TimeRoomQuest | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [state_, setState_] = useState<TimeRoomState>(state);
  const inFlightRef = useRef(false);
  const countdownCheckIntervalRef = useRef<NodeJS.Timeout | null>(null);

  // Monitor for quest unlock: when a countdown reaches zero, refetch state
  const stateRecvAtRef = useRef<number>(Date.now());
  useEffect(() => {
    stateRecvAtRef.current = Date.now();
    setState_(state);
  }, [state]);

  useEffect(() => {
    const checkForUnlock = async () => {
      const lockedQuests = state_.quests.filter((q) => q.locked && q.openAtMs);
      if (lockedQuests.length === 0) return;

      const serverNow =
        Date.now() + ((parseKstWall(state_.serverNow)?.getTime() ?? Date.now()) - stateRecvAtRef.current);
      const shouldRefresh = lockedQuests.some((q) => q.openAtMs && q.openAtMs <= serverNow);

      if (shouldRefresh) {
        try {
          const updatedState = await timeRoomState(eventId);
          setState_(updatedState);
          onStateChange(updatedState);
        } catch {
          // Ignore refresh errors
        }
      }
    };

    // Check every second
    countdownCheckIntervalRef.current = setInterval(checkForUnlock, 1000);

    return () => {
      if (countdownCheckIntervalRef.current) {
        clearInterval(countdownCheckIntervalRef.current);
      }
    };
  }, [eventId, state_, onStateChange]);

  // Handle visibility change to refetch state
  useEffect(() => {
    const handleVisibilityChange = async () => {
      if (document.hidden) return;

      try {
        const updatedState = await timeRoomState(eventId);
        setState_(updatedState);
        onStateChange(updatedState);
      } catch {
        // Ignore refresh errors
      }
    };

    document.addEventListener("visibilitychange", handleVisibilityChange);
    return () => {
      document.removeEventListener("visibilitychange", handleVisibilityChange);
    };
  }, [eventId, onStateChange]);

  const handleQuestStart = async (quest: TimeRoomQuest) => {
    if (loading) return;

    // 재도전 비용이 실제로 발생하는 경우에만 비용 확인 모달 표시 (직전 시도가 시작되지 않았으면 nextAttemptCost = 0)
    if (quest.attempts > 0 && quest.retryable && quest.nextAttemptCost > 0) {
      setSelectedQuest(quest);
      return;
    }

    // 비용 확인이 필요 없는 경우 즉시 시작
    await startAttempt(quest);
  };

  const startAttempt = async (quest: TimeRoomQuest) => {
    if (inFlightRef.current) return;
    inFlightRef.current = true;

    try {
      setLoading(true);
      setError(null);

      // ACTIVITY(재도전 없음) 퀘스트는 시도 시작 없이 컴포넌트가 자체 API로 진행한다.
      if (!quest.retryable) {
        onQuestSelect(quest, {
          attemptId: 0,
          questKey: quest.key,
          attemptNo: 0,
          payload: {},
          startedAt: "",
          cost: 0,
          myDrops: state.myDrops,
        });
        return;
      }

      const attempt = await timeRoomStartAttempt(eventId, quest.key);

      // state 갱신 (drop은 응답에서 반영)
      const updatedState: TimeRoomState = {
        ...state,
        myDrops: attempt.myDrops,
      };
      onStateChange(updatedState);

      onQuestSelect(quest, attempt);
      setSelectedQuest(null);
    } catch (err) {
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "시도 시작 실패";
      setError(msg);
    } finally {
      setLoading(false);
      inFlightRef.current = false;
    }
  };

  return (
    <>
      {error && (
        <div className="bg-red-50 border border-red-200 rounded-lg p-3 text-red-700 text-sm">
          {error}
          <button
            onClick={() => setError(null)}
            className="ml-2 underline hover:no-underline"
          >
            닫기
          </button>
        </div>
      )}

      <div className="grid grid-cols-1 gap-3">
        {state_.quests.map((quest) => {
          if (quest.locked) {
            return <LockedQuestCard
                key={quest.key}
                quest={quest}
                state={state_}
                onOpen={() => {
                  timeRoomState(eventId)
                    .then((st) => {
                      setState_(st);
                      onStateChange(st);
                    })
                    .catch(() => {});
                }}
              />;
          }

          return (
            <div
              key={quest.key}
              className="bg-white border border-gray-200 rounded-lg p-4 hover:shadow-md transition cursor-pointer"
              onClick={() => handleQuestStart(quest)}
            >
              <div className="flex items-start justify-between gap-3">
                <div className="flex-1 min-w-0">
                  <h3 className="font-semibold text-gray-900 text-sm">{quest.title}</h3>
                  <p className="text-xs text-gray-600 mt-1 line-clamp-2">
                    {quest.description}
                  </p>
                </div>
                <div className="text-right flex-shrink-0">
                  <p className="text-xs text-gray-500">최고점</p>
                  <p className="font-bold text-base text-indigo-600">
                    {quest.myBest ?? "—"}
                  </p>
                </div>
              </div>

              <div className="mt-3 flex items-center justify-between text-xs text-gray-600">
                <span>시도: {quest.attempts}</span>
                {quest.attempts > 0 && quest.retryable && quest.nextAttemptCost > 0 && (
                  <span className="font-semibold text-orange-600">
                    💧{quest.nextAttemptCost} 재도전
                  </span>
                )}
              </div>

              <button
                disabled={loading}
                className="mt-3 w-full py-2 px-3 bg-indigo-500 hover:bg-indigo-600 disabled:bg-gray-300 text-white text-xs font-semibold rounded transition"
              >
                {loading ? "진행 중..." : "입장하기"}
              </button>
            </div>
          );
        })}
      </div>

      {/* 재도전 비용 확인 모달 */}
      {selectedQuest && selectedQuest.attempts > 0 && selectedQuest.retryable && selectedQuest.nextAttemptCost > 0 && (
        <TimeRoomRetryModal
          quest={selectedQuest}
          cost={selectedQuest.nextAttemptCost}
          myDrops={myDrops}
          onConfirm={async () => {
            await startAttempt(selectedQuest);
          }}
          onCancel={() => setSelectedQuest(null)}
        />
      )}
    </>
  );
}
