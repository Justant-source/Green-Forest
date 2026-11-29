"use client";

import { useState, useEffect, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

const FREE_SEC = 15;
const ZERO_SEC = 120;
const WRONG_PENALTY = 10;

/** 시간 점수: 15초까지 1000, 이후 가속하며 하락해 120초에 0 */
const timeScoreOf = (ms: number) => {
  const x = Math.max(0, Math.min(1, (ms / 1000 - FREE_SEC) / (ZERO_SEC - FREE_SEC)));
  return 1000 * (1 - x * x);
};

/** 서버 공식과 동일 (음수 없음) */
const estimate = (ms: number, wrong: number) =>
  Math.max(0, Math.min(1000, Math.round(timeScoreOf(ms) - WRONG_PENALTY * wrong)));

export default function NumberGrid({ attempt, onSubmit, onClose }: QuestRunnerProps) {
  const layout = ((attempt.payload as { layout?: number[] } | null)?.layout ?? []) as number[];
  const [phase, setPhase] = useState<"ready" | "playing" | "submitting" | "done" | "error">("ready");
  const [nextNum, setNextNum] = useState(1);
  const [wrong, setWrong] = useState(0);
  const [elapsedMs, setElapsedMs] = useState(0);
  const [flashCell, setFlashCell] = useState<number | null>(null);
  const [result, setResult] = useState<{ score: number; best: number; improved?: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const startRef = useRef(0);
  const tapsRef = useRef<number[]>([]);
  const finalMsRef = useRef(0);
  const flashTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    if (phase !== "playing") return;
    const id = setInterval(() => setElapsedMs(performance.now() - startRef.current), 50);
    return () => clearInterval(id);
  }, [phase]);

  useEffect(() => () => {
    if (flashTimerRef.current) clearTimeout(flashTimerRef.current);
  }, []);

  const start = () => {
    if (layout.length !== 25) {
      setError("게임 데이터를 불러올 수 없어요.");
      setPhase("error");
      return;
    }
    tapsRef.current = [];
    startRef.current = performance.now();
    setNextNum(1);
    setWrong(0);
    setElapsedMs(0);
    setPhase("playing");
  };

  const submit = async (ms: number) => {
    setPhase("submitting");
    setError(null);
    try {
      const res = await onSubmit({ taps: tapsRef.current, completed: true, clientElapsedMs: ms });
      setResult(res);
      setPhase("done");
    } catch (e) {
      setError(e instanceof Error ? e.message : "제출 중 오류가 발생했어요.");
      setPhase("error");
    }
  };

  const handleCellClick = (num: number, idx: number) => {
    if (phase !== "playing" || num < nextNum) return;
    tapsRef.current.push(num);

    if (num !== nextNum) {
      setWrong((w) => w + 1);
      setFlashCell(idx);
      if (flashTimerRef.current) clearTimeout(flashTimerRef.current);
      flashTimerRef.current = setTimeout(() => setFlashCell(null), 500);
      if (navigator.vibrate) navigator.vibrate(120);
      return;
    }

    if (navigator.vibrate) navigator.vibrate(30);
    if (num === 25) {
      const ms = Math.round(performance.now() - startRef.current);
      finalMsRef.current = ms;
      setElapsedMs(ms);
      setNextNum(26);
      void submit(ms);
    } else {
      setNextNum(num + 1);
    }
  };

  const shownMs = phase === "playing" ? elapsedMs : finalMsRef.current || elapsedMs;

  if (phase === "done" && result) {
    return (
      <div className="flex flex-col items-center py-4">
        <h2 className="text-2xl font-bold text-gray-800 mb-4">게임 완료!</h2>
        <div className="bg-white rounded-xl shadow p-6 max-w-sm w-full text-center space-y-3 mb-4">
          <div className="text-sm text-gray-600">
            {(finalMsRef.current / 1000).toFixed(1)}초
            {finalMsRef.current / 1000 > FREE_SEC && ` (-${Math.round(1000 - timeScoreOf(finalMsRef.current))}점)`} · 오답 {wrong}회
            {wrong > 0 && ` (-${wrong * WRONG_PENALTY}점)`}
          </div>
          <div>
            <div className="text-5xl font-bold text-blue-600">{result.score}</div>
            <div className="text-xs text-gray-500">이번 점수</div>
            {result.improved && <div className="text-xs text-green-600 mt-1">✨ 최고 기록 갱신!</div>}
          </div>
          <div className="pt-3 border-t border-gray-100">
            <div className="text-xs text-gray-500">내 최고 점수</div>
            <div className="text-2xl font-bold text-gray-800">{result.best}</div>
          </div>
        </div>
        <button onClick={onClose} className="max-w-sm w-full bg-blue-600 hover:bg-blue-700 text-white font-bold py-3 rounded-lg transition">
          돌아가기
        </button>
      </div>
    );
  }

  if (phase === "error") {
    return (
      <div className="flex flex-col items-center py-8 text-center space-y-4">
        <div className="text-red-600 font-bold">제출에 실패했어요</div>
        <div className="text-sm text-gray-700">{error}</div>
        {tapsRef.current.length >= 25 ? (
          <button onClick={() => void submit(finalMsRef.current)} className="px-6 py-3 bg-blue-600 text-white rounded-lg font-bold">
            다시 제출
          </button>
        ) : null}
        <button onClick={onClose} className="px-6 py-2 text-gray-600 underline">돌아가기</button>
      </div>
    );
  }

  if (phase === "ready") {
    return (
      <div className="flex flex-col items-center py-4">
        <div className="max-w-sm w-full bg-white rounded-xl shadow p-6 text-center">
          <h1 className="text-2xl font-bold mb-3 text-gray-800">시간의 숫자판</h1>
          <p className="text-gray-600 mb-4">1부터 25까지 순서대로 최대한 빠르게 터치하세요!</p>
          <div className="mb-5 p-4 bg-indigo-50 rounded text-sm text-left text-gray-700 space-y-1">
            <p>• {FREE_SEC}초까지는 감점 없음, 이후 점점 빠르게 감점돼 2분이 지나면 0점</p>
            <p>• 잘못 누르면 -{WRONG_PENALTY}점 (게임은 계속돼요)</p>
          </div>
          <button onClick={start} className="w-full bg-indigo-600 hover:bg-indigo-700 text-white font-bold py-3 rounded-lg transition">
            게임 시작
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center py-2">
      <div className="w-full max-w-sm">
        <div className="mb-3 flex justify-around text-center text-sm text-gray-600">
          <div>다음<div className="text-2xl font-bold text-indigo-600">{nextNum > 25 ? "-" : nextNum}</div></div>
          <div>경과<div className="text-2xl font-bold tabular-nums">{(shownMs / 1000).toFixed(1)}초</div></div>
          <div>오답<div className={`text-2xl font-bold ${wrong > 0 ? "text-rose-500" : ""}`}>{wrong}</div></div>
          <div>예상 점수<div className="text-2xl font-bold text-blue-600 tabular-nums">{estimate(shownMs, wrong)}</div></div>
        </div>

        <div className="bg-white rounded-lg shadow-lg p-2">
          <div className="grid grid-cols-5 gap-1 md:gap-2">
            {layout.map((num, idx) => {
              const done = num < nextNum;
              const flashing = flashCell === idx;
              return (
                <button
                  key={idx}
                  onClick={() => handleCellClick(num, idx)}
                  disabled={phase !== "playing"}
                  className={`relative aspect-square flex items-center justify-center font-bold text-lg md:text-xl rounded-lg transition active:scale-95 ${
                    flashing
                      ? "bg-rose-500 text-white animate-pulse"
                      : done
                      ? "bg-green-500 text-white"
                      : "bg-gray-200 text-gray-700 hover:bg-gray-300"
                  }`}
                >
                  {flashing ? <span className="text-sm font-extrabold">-{WRONG_PENALTY}점</span> : num}
                </button>
              );
            })}
          </div>
        </div>

        <div className="mt-3 text-center text-sm text-gray-600">{Math.min(nextNum - 1, 25)}개 / 25개 완료</div>
        {phase === "submitting" && <div className="mt-2 text-center text-sm text-gray-600">점수 계산 중...</div>}
      </div>
    </div>
  );
}
