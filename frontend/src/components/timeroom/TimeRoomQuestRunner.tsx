"use client";

import { useState, useRef } from "react";
import { xmasBtn, xmasBtnSize, xmasNoticeOnDark } from "./christmas/theme";
import { QUEST_COMPONENTS } from "./quests";
import { timeRoomSubmit, timeRoomState, timeRoomStartAttempt, timeRoomBeginAttempt, TimeRoomError, newIdempotencyKey } from "@/lib/timeroom/api";
import type { TimeRoomState, QuestAttempt } from "@/lib/timeroom/api";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { PLAYABLE_QUEST_KEYS } from "@/lib/timeroom/questTypes";
import { StringLights } from "./christmas/ChristmasDecor";

const SELF_RESULT_QUESTS = new Set<string>(PLAYABLE_QUEST_KEYS);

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
  // 재도전(유료) 의도당 하나의 Idempotency-Key. 현재 시도 기준으로 묶고 성공/확정 실패 후에만 갱신
  const restartKeyRef = useRef<{ sig: string; key: string } | null>(null);

  // 허브 복귀는 부모(Hub)가 처리한다. 여기서 router.back() 을 또 부르면 두 번 뒤로 가므로 호출하지 않는다.
  const handleClose = onClose;

  const QuestComponent = QUEST_COMPONENTS[questKey];

  if (!QuestComponent) {
    return (
      <div className="bg-white/95 rounded-2xl shadow-xl p-5 text-red-700 text-center">
        <p>지원하지 않는 퀘스트입니다.</p>
        <button
          onClick={handleClose}
          className={`mt-3 px-5 py-2.5 text-sm ${xmasBtn.nav}`}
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
    const sig = `${questKey}:${attempt.attemptId}`;
    if (!restartKeyRef.current || restartKeyRef.current.sig !== sig) {
      restartKeyRef.current = { sig, key: newIdempotencyKey() };
    }
    let next: QuestAttempt;
    try {
      next = await timeRoomStartAttempt(eventId, questKey, restartKeyRef.current.key);
    } catch (err) {
      if (err instanceof TimeRoomError && !err.retryable) restartKeyRef.current = null;
      throw err;
    }
    restartKeyRef.current = null;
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
        <div className="text-center text-2xl font-black text-white drop-shadow">채점 완료</div>
        <div className="xmas-candy-border rounded-2xl p-6 space-y-4 shadow-2xl">
          <div className="grid grid-cols-2 gap-4">
            <div>
              <p className="text-xs text-gray-600">이번 점수</p>
              <p className="text-3xl font-black text-red-600">{result.score}</p>
            </div>
            <div className="text-right">
              <p className="text-xs text-gray-600">최고 점수</p>
              <p className="text-3xl font-black text-green-700">{result.best}</p>
            </div>
          </div>

          {result.improved && (
            <div className="bg-yellow-50 border border-yellow-200 rounded p-3 text-center text-sm">
              <p className="font-semibold text-yellow-800">새로운 최고 점수!</p>
            </div>
          )}
        </div>

        <button
          onClick={handleClose}
          className={`${xmasBtn.nav} ${xmasBtnSize.lg} ring-2 ring-yellow-300/80`}
        >
          시간의 방으로 돌아가기
        </button>
      </div>
    );
  }

  return (
    <div className="space-y-4">
      {error && (
        <div className={xmasNoticeOnDark}>
          <p>{error}</p>
          <button
            onClick={() => setError(null)}
            className="mt-2 underline hover:no-underline"
          >
            닫기
          </button>
        </div>
      )}

      <div className="xmas-candy-border overflow-hidden rounded-3xl shadow-2xl">
        <StringLights className="bg-white" />
        <div className="px-4 pb-5 pt-2">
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
      </div>

      {loading && (
        <div className="text-center text-sm font-semibold text-white/90" role="status">
          점수 계산 중...
        </div>
      )}
    </div>
  );
}
