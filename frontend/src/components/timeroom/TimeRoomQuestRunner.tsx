"use client";

import { useState, useRef } from "react";
import { useRouter } from "next/navigation";
import { QUEST_COMPONENTS } from "./quests";
import { timeRoomSubmit, timeRoomState, timeRoomStartAttempt, TimeRoomError } from "@/lib/timeroom/api";
import type { TimeRoomState, QuestAttempt } from "@/lib/timeroom/api";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

interface TimeRoomQuestRunnerProps {
  eventId: number;
  questKey: string;
  attempt: QuestAttempt;
  state: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
  onClose: () => void;
}

export default function TimeRoomQuestRunner({
  eventId,
  questKey,
  attempt: initialAttempt,
  state,
  onStateChange,
  onClose,
}: TimeRoomQuestRunnerProps) {
  const [attempt, setAttempt] = useState(initialAttempt);
  const router = useRouter();
  const [result, setResult] = useState<{ score: number; best: number; improved: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const submitInFlightRef = useRef(false);

  const handleClose = () => {
    onClose();
    router.back();
  };

  const QuestComponent = QUEST_COMPONENTS[questKey];

  if (!QuestComponent) {
    return (
      <div className="bg-red-50 border border-red-200 rounded-lg p-4 text-red-700 text-center">
        <p>지원하지 않는 퀘스트입니다.</p>
        <button
          onClick={handleClose}
          className="mt-3 px-4 py-2 bg-red-600 text-white rounded hover:bg-red-700"
        >
          돌아가기
        </button>
      </div>
    );
  }

  const handleSubmit: QuestRunnerProps["onSubmit"] = async (submission) => {
    if (submitInFlightRef.current) {
      throw new Error("제출 진행 중입니다.");
    }

    submitInFlightRef.current = true;
    try {
      setLoading(true);
      setError(null);

      const response = await timeRoomSubmit(
        eventId,
        questKey,
        attempt.attemptId,
        submission
      );

      // 초침 멈추기는 컴포넌트가 결과 화면을 직접 보여준다
      if (questKey !== "STOP_WATCH") setResult(response);

      // state 갱신 (제출 후 최신 상태 조회)
      try {
        const updatedState = await timeRoomState(eventId);
        onStateChange(updatedState);
      } catch {
        // state 갱신 실패는 무시, 결과는 표시
      }

      return response;
    } catch (err) {
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "제출 실패";
      setError(msg);
      throw err;
    } finally {
      setLoading(false);
      submitInFlightRef.current = false;
    }
  };

  const handleRestart = async () => {
    const next = await timeRoomStartAttempt(eventId, questKey);
    setAttempt(next);
    onStateChange({ ...state, myDrops: next.myDrops });
  };

  if (result) {
    return (
      <div className="space-y-5">
        <div className="text-xl font-bold text-gray-900">채점 완료</div>
        <div className="bg-gradient-to-r from-emerald-50 to-teal-50 border border-emerald-200 rounded-lg p-6 space-y-4">
          <div className="grid grid-cols-2 gap-4">
            <div>
              <p className="text-xs text-gray-600">이번 점수</p>
              <p className="text-3xl font-bold text-emerald-600">{result.score}</p>
            </div>
            <div className="text-right">
              <p className="text-xs text-gray-600">최고 점수</p>
              <p className="text-3xl font-bold text-indigo-600">{result.best}</p>
            </div>
          </div>

          {result.improved && (
            <div className="bg-yellow-50 border border-yellow-200 rounded p-3 text-center text-sm">
              <p className="font-semibold text-yellow-800">🎉 새로운 최고 점수!</p>
            </div>
          )}
        </div>

        <button
          onClick={handleClose}
          className="w-full py-3 px-4 bg-indigo-600 hover:bg-indigo-700 text-white font-semibold rounded-lg transition"
        >
          시간의 방으로 돌아가기
        </button>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="text-xl font-bold text-gray-900">{questKey}</div>

      {error && (
        <div className="bg-red-50 border border-red-200 rounded-lg p-3 text-red-700 text-sm">
          <p>{error}</p>
          <button
            onClick={() => setError(null)}
            className="mt-2 underline hover:no-underline"
          >
            닫기
          </button>
        </div>
      )}

      <div className="bg-white border border-gray-200 rounded-lg p-4">
        <QuestComponent
          key={attempt.attemptId}
          attempt={attempt}
          onSubmit={handleSubmit}
          onClose={handleClose}
          onRestart={handleRestart}
          retryCost={state.policy.retryCost}
          myDrops={state.myDrops}
        />
      </div>

      {loading && (
        <div className="text-center text-sm text-gray-600">
          제출 중...
        </div>
      )}
    </div>
  );
}
