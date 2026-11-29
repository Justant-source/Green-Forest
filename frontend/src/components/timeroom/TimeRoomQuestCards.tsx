"use client";

import { useState, useRef } from "react";
import TimeRoomRetryModal from "./TimeRoomRetryModal";
import { timeRoomStartAttempt, TimeRoomError } from "@/lib/timeroom/api";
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

export default function TimeRoomQuestCards({
  eventId,
  quests,
  policy,
  myDrops,
  state,
  onQuestSelect,
  onStateChange,
}: TimeRoomQuestCardsProps) {
  const [selectedQuest, setSelectedQuest] = useState<TimeRoomQuest | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const inFlightRef = useRef(false);

  const handleQuestStart = async (quest: TimeRoomQuest) => {
    if (loading) return;

    // 재도전이 필요한 경우 비용 확인 모달 표시
    if (quest.attempts > 0 && quest.retryable && policy.retryCost > 0) {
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
        {quests.map((quest) => (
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
              {quest.attempts > 0 && quest.retryable && (
                <span className="font-semibold text-orange-600">
                  💧{quest.nextAttemptCost} 재도전
                </span>
              )}
            </div>

            <button
              disabled={loading}
              className="mt-3 w-full py-2 px-3 bg-indigo-500 hover:bg-indigo-600 disabled:bg-gray-300 text-white text-xs font-semibold rounded transition"
            >
              {loading ? "진행 중..." : "도전"}
            </button>
          </div>
        ))}
      </div>

      {/* 재도전 비용 확인 모달 */}
      {selectedQuest && selectedQuest.attempts > 0 && selectedQuest.retryable && (
        <TimeRoomRetryModal
          quest={selectedQuest}
          cost={policy.retryCost}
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
