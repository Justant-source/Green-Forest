"use client";

import { useState, useRef } from "react";
import { QUEST_COMPONENTS } from "./quests";
import { timeRoomSubmit, timeRoomState, timeRoomStartAttempt, timeRoomBeginAttempt, TimeRoomError } from "@/lib/timeroom/api";
import type { TimeRoomState, QuestAttempt } from "@/lib/timeroom/api";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

const SELF_RESULT_QUESTS = new Set(["MEMORY_CARDS", "STOP_WATCH", "NUMBER_GRID", "TERRITORY"]);

interface TimeRoomQuestRunnerProps {
  eventId: number;
  questKey: string;
  attempt: QuestAttempt;
  state: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
  onClose: () => void;
  onRanking: () => void;
}

export default function TimeRoomQuestRunner({
  eventId,
  questKey,
  attempt: initialAttempt,
  state,
  onStateChange,
  onClose,
  onRanking,
}: TimeRoomQuestRunnerProps) {
  const [attempt, setAttempt] = useState(initialAttempt);
  const [result, setResult] = useState<{ score: number; best: number; improved: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const submitInFlightRef = useRef(false);

  // 허브 복귀는 부모(Hub)가 처리한다. 여기서 router.back() 을 또 부르면 두 번 뒤로 가므로 호출하지 않는다.
  const handleClose = onClose;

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

      // 4개 미니게임은 컴포넌트가 결과 화면(재시작/돌아가기/랭킹보기)을 직접 보여준다
      if (!SELF_RESULT_QUESTS.has(questKey)) setResult(response);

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

  // 현재 시도(attempt) 기준으로 시작 시각 기록. 재시작 시 attempt 가 바뀌므로 렌더마다 새 클로저를 쓴다.
  const handleBegin = async () => {
    await timeRoomBeginAttempt(eventId, questKey, attempt.attemptId);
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
          onRanking={onRanking}
          onRestart={handleRestart}
          onBegin={handleBegin}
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
