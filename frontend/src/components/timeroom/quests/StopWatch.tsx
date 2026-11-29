"use client";

import { useState, useEffect, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

const TARGET_MS = 10000;

/** 서버 공식과 동일: 0초 0점 → 10초 1000점 → 20초 0점 (9.5초/10.5초=850, 9초/11초=700, 7초/13초=500, 5초/15초=300) */
const estimateScore = (ms: number) => {
  const e = Math.abs(ms - TARGET_MS);
  let score: number;
  if (e <= 500) score = 1000 - 150 * Math.sqrt(e / 500);
  else if (e <= 1000) score = 850 - (150 * (e - 500)) / 500;
  else if (e <= 3000) score = 700 - (200 * (e - 1000)) / 2000;
  else if (e <= 5000) score = 500 - (200 * (e - 3000)) / 2000;
  else if (e <= 10000) score = 300 - (300 * (e - 5000)) / 5000;
  else score = 0;
  return Math.max(0, Math.min(1000, Math.round(score)));
};

const formatTime = (ms: number) => {
  const m = Math.max(0, Math.floor(ms));
  return `${Math.floor(m / 1000).toString().padStart(2, "0")}.${(m % 1000).toString().padStart(3, "0")}`;
};

export default function StopWatch({
  onSubmit,
  onClose,
  onRestart,
  retryCost = 10,
  myDrops = 0,
}: QuestRunnerProps) {
  const [elapsed, setElapsed] = useState(0);
  const [phase, setPhase] = useState<"ready" | "playing" | "submitting" | "done" | "error">("ready");
  const [result, setResult] = useState<{ score: number; best: number; improved: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [restarting, setRestarting] = useState(false);
  const [restartError, setRestartError] = useState<string | null>(null);

  const startRef = useRef(0);
  const rafRef = useRef<number | null>(null);
  const finalMsRef = useRef(0);

  // 화면 표시용 루프 (실제 값은 performance.now 차이로 매 프레임 계산)
  useEffect(() => {
    if (phase !== "playing") return;
    const tick = () => {
      setElapsed(performance.now() - startRef.current);
      rafRef.current = requestAnimationFrame(tick);
    };
    rafRef.current = requestAnimationFrame(tick);
    return () => {
      if (rafRef.current !== null) cancelAnimationFrame(rafRef.current);
    };
  }, [phase]);

  const start = () => {
    startRef.current = performance.now();
    setElapsed(0);
    setPhase("playing");
  };

  const submit = async (ms: number) => {
    setPhase("submitting");
    setError(null);
    try {
      const res = await onSubmit({ clientElapsedMs: ms });
      setResult(res);
      setPhase("done");
    } catch (e) {
      setError(e instanceof Error ? e.message : "제출 실패");
      setPhase("error");
    }
  };

  // 멈추는 즉시 정지 + 자동 제출
  const stop = () => {
    const ms = Math.round(performance.now() - startRef.current);
    finalMsRef.current = ms;
    setElapsed(ms);
    void submit(ms);
  };

  const confirmRestart = async () => {
    if (!onRestart) return;
    setRestarting(true);
    setRestartError(null);
    try {
      await onRestart(); // 새 시도 발급(물방울 차감) → 부모가 key 로 이 컴포넌트를 초기화
    } catch (e) {
      setRestartError(e instanceof Error ? e.message : "재도전을 시작하지 못했어요.");
      setRestarting(false);
    }
  };

  const errMs = Math.abs(finalMsRef.current - TARGET_MS);
  const signed = finalMsRef.current - TARGET_MS;
  const showTimer = phase === "done" || phase === "submitting" || phase === "error" ? finalMsRef.current : elapsed;
  const lackDrops = myDrops < retryCost;

  return (
    <div className="flex flex-col items-center py-4">
      <h2 className="text-2xl font-bold text-forest-700 mb-1">초침 멈추기</h2>
      <p className="text-sm text-gray-600 mb-6">정확히 10.000초에 멈추세요!</p>

      <div
        className={`font-mono text-6xl font-bold mb-2 px-6 py-5 rounded-2xl tabular-nums ${
          phase === "ready" ? "text-gray-400 bg-gray-100" : phase === "playing" ? "text-forest-600 bg-forest-50" : "text-forest-700 bg-forest-100"
        }`}
        data-testid="stopwatch-timer-display"
      >
        {formatTime(showTimer)}
      </div>
      <div className="text-sm text-gray-500 mb-2">목표: 10.000초</div>
      <div className="mb-6 text-center" data-testid="stopwatch-estimate">
        <span className="text-xs text-gray-500">예상 점수 </span>
        <span className="text-2xl font-extrabold text-indigo-600 tabular-nums">
          {phase === "ready" ? "-" : estimateScore(showTimer)}
        </span>
        {phase === "playing" && <span className="block text-[11px] text-gray-400">지금 멈추면 받는 점수예요</span>}
      </div>

      {phase === "ready" && (
        <button onClick={start} className="w-full max-w-sm px-6 py-4 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 active:scale-95 transition" data-testid="stopwatch-start-button">
          시작
        </button>
      )}

      {phase === "playing" && (
        <button onClick={stop} className="w-full max-w-sm px-6 py-6 bg-rose-500 text-white text-xl rounded-lg font-bold hover:bg-rose-600 active:scale-95 transition" data-testid="stopwatch-stop-button">
          멈추기
        </button>
      )}

      {phase === "submitting" && <p className="text-sm text-gray-600">점수 계산 중...</p>}

      {phase === "error" && (
        <div className="w-full max-w-sm text-center space-y-3">
          <p className="text-sm text-red-600">{error}</p>
          <button onClick={() => void submit(finalMsRef.current)} className="w-full px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold">
            다시 제출
          </button>
        </div>
      )}

      {phase === "done" && result && (
        <div className="w-full max-w-sm space-y-4">
          <div className="bg-white rounded-xl shadow p-5 text-center space-y-3">
            <div className="text-sm text-gray-500">
              오차 {signed > 0 ? "+" : signed < 0 ? "-" : ""}
              {errMs}ms
            </div>
            <div>
              <div className="text-xs text-gray-500">이번 점수</div>
              <div className="text-5xl font-bold text-forest-500">{result.score}</div>
              {result.improved && <div className="text-xs text-green-600 mt-1">✨ 최고 기록 갱신! 자동 반영됐어요</div>}
            </div>
            <div className="pt-3 border-t border-gray-100">
              <div className="text-xs text-gray-500">내 최고 점수 (자동 반영)</div>
              <div className="text-2xl font-bold text-indigo-600">{result.best}</div>
            </div>
          </div>

          {onRestart && (
            <button onClick={() => setConfirmOpen(true)} className="w-full px-6 py-3 bg-amber-500 text-white rounded-lg font-semibold hover:bg-amber-600 active:scale-95 transition" data-testid="stopwatch-reset-button">
              재시작 (💧{retryCost})
            </button>
          )}
          <button onClick={onClose} className="w-full px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition" data-testid="stopwatch-complete-close-button">
            돌아가기
          </button>
        </div>
      )}

      {confirmOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40">
          <div className="bg-white rounded-lg shadow-xl max-w-sm mx-4 p-6 space-y-4">
            <h3 className="text-lg font-bold text-gray-900">재시작 확인</h3>
            <p className="text-sm text-gray-700">
              다시 도전하면 <span className="font-bold text-orange-600">💧{retryCost}</span>이 차감돼요. 계속할까요?
            </p>
            <p className="text-xs text-gray-500">현재 물방울: {myDrops}💧 · 지금까지 가장 높은 점수가 자동으로 반영돼요.</p>
            {lackDrops && <p className="text-xs text-red-600">물방울이 부족해요. {retryCost - myDrops}💧 더 필요해요.</p>}
            {restartError && <p className="text-xs text-red-600">{restartError}</p>}
            <div className="flex gap-3">
              <button onClick={() => setConfirmOpen(false)} disabled={restarting} className="flex-1 py-2 border border-gray-300 rounded-lg text-gray-700 font-semibold text-sm">
                취소
              </button>
              <button onClick={confirmRestart} disabled={restarting || lackDrops} className="flex-1 py-2 bg-amber-500 hover:bg-amber-600 disabled:bg-gray-300 text-white rounded-lg font-semibold text-sm">
                {restarting ? "진행 중..." : `💧${retryCost} 쓰고 재시작`}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
