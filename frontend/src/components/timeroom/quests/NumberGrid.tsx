"use client";

import { useState, useEffect, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

type GameState = "ready" | "playing" | "complete" | "error";

export default function NumberGrid({ attempt, onSubmit, onClose }: QuestRunnerProps) {
  const [gameState, setGameState] = useState<GameState>("ready");
  const [layout, setLayout] = useState<number[]>([]);
  const [taps, setTaps] = useState<number[]>([]);
  const [currentStep, setCurrentStep] = useState(1);
  const [elapsedSeconds, setElapsedSeconds] = useState(0);
  const [result, setResult] = useState<{ score: number; best: number } | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const startTimeRef = useRef<number>(0);
  const timerRef = useRef<NodeJS.Timeout | null>(null);
  const elapsedMsRef = useRef<number>(0);

  const payload = attempt.payload as { layout?: number[] } | null;

  // 게임 시작
  const startGame = () => {
    if (!payload?.layout) {
      setError("게임 데이터를 로드할 수 없습니다.");
      return;
    }

    setLayout([...payload.layout]);
    setTaps([]);
    setCurrentStep(1);
    setElapsedSeconds(0);
    setError(null);
    setGameState("playing");
    startTimeRef.current = Date.now();
    elapsedMsRef.current = 0;

    // 경과시간 타이머
    if (timerRef.current) clearInterval(timerRef.current);
    timerRef.current = setInterval(() => {
      elapsedMsRef.current = Date.now() - startTimeRef.current;
      setElapsedSeconds(Math.floor(elapsedMsRef.current / 1000));
    }, 100);
  };

  // 셀 클릭
  const handleCellClick = (number: number) => {
    if (gameState !== "playing") return;

    // 올바른 순서 확인
    if (number !== currentStep) {
      setError(`잘못된 순서입니다. 다음은 ${currentStep}을(를) 눌러야 합니다.`);
      setGameState("error");
      if (timerRef.current) clearInterval(timerRef.current);
      return;
    }

    // 진동 피드백 (optional)
    if (navigator.vibrate) {
      navigator.vibrate(50);
    }

    const newTaps = [...taps, number];
    setTaps(newTaps);
    setCurrentStep(currentStep + 1);

    // 완성했는지 확인
    if (newTaps.length === 25) {
      finishGame(newTaps);
    }
  };

  // 게임 완료
  const finishGame = async (finalTaps: number[]) => {
    if (timerRef.current) clearInterval(timerRef.current);

    setGameState("complete");
    setLoading(true);

    try {
      const res = await onSubmit({
        taps: finalTaps,
        completed: true,
        clientElapsedMs: elapsedMsRef.current,
      });
      setResult({ score: res.score, best: res.best });
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "제출 중 오류가 발생했습니다. 다시 시도해주세요."
      );
      setGameState("error");
    }
    setLoading(false);
  };

  const handleRetry = () => {
    startGame();
  };

  if (gameState === "complete" && result) {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-blue-50 to-blue-100 p-4">
        <div className="bg-white rounded-lg shadow-lg p-8 max-w-sm w-full text-center">
          <h2 className="text-2xl font-bold mb-4 text-gray-800">게임 완료!</h2>

          <div className="mb-6">
            <div className="text-5xl font-bold text-blue-600 mb-2">{result.score}</div>
            <div className="text-sm text-gray-500">이번 점수</div>
          </div>

          <div className="mb-6 p-4 bg-gray-50 rounded">
            <div className="text-sm text-gray-600 mb-1">최고 점수</div>
            <div className="text-3xl font-bold text-gray-800">{result.best}</div>
          </div>

          <button
            onClick={onClose}
            className="w-full bg-blue-600 hover:bg-blue-700 text-white font-bold py-3 rounded-lg transition"
          >
            허브로 돌아가기
          </button>
        </div>
      </div>
    );
  }

  if (gameState === "error") {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-red-50 to-red-100 p-4">
        <div className="bg-white rounded-lg shadow-lg p-8 max-w-sm w-full text-center">
          <h2 className="text-2xl font-bold mb-4 text-red-600">게임 오버!</h2>
          <div className="mb-6 text-gray-700">{error}</div>

          <div className="flex flex-col gap-3">
            <button
              onClick={handleRetry}
              className="w-full bg-blue-600 hover:bg-blue-700 text-white font-bold py-2 rounded-lg transition"
            >
              다시 시도
            </button>
            <button
              onClick={onClose}
              className="w-full bg-gray-500 hover:bg-gray-600 text-white font-bold py-2 rounded-lg transition"
            >
              포기
            </button>
          </div>
        </div>
      </div>
    );
  }

  if (gameState === "ready") {
    return (
      <div className="min-h-screen bg-gradient-to-b from-indigo-50 to-indigo-100 p-4 flex flex-col items-center justify-center">
        <div className="max-w-sm w-full bg-white rounded-lg shadow-lg p-8 text-center">
          <h1 className="text-2xl font-bold mb-4 text-gray-800">시간의 숫자판</h1>
          <p className="text-gray-600 mb-6">1부터 25까지 순서대로 최대한 빠르게 터치하세요!</p>

          <div className="mb-6 p-4 bg-indigo-50 rounded text-sm text-left text-gray-700">
            <ul className="space-y-2">
              <li>• 1번부터 25번까지 차례대로</li>
              <li>• 큰 숫자판 버튼을 터치</li>
              <li>• 시간이 짧을수록 높은 점수!</li>
            </ul>
          </div>

          <button
            onClick={startGame}
            className="w-full bg-indigo-600 hover:bg-indigo-700 text-white font-bold py-3 rounded-lg transition"
          >
            게임 시작
          </button>
        </div>
      </div>
    );
  }

  // 게임 플레이 화면
  return (
    <div className="min-h-screen bg-gradient-to-b from-indigo-50 to-indigo-100 p-2 md:p-4 flex flex-col items-center justify-center">
      <div className="w-full max-w-sm">
        {/* 헤더 */}
        <div className="mb-4 text-center">
          <div className="text-sm text-gray-600">다음: <span className="text-2xl font-bold text-indigo-600">{currentStep}</span></div>
          <div className="text-sm text-gray-600">경과: <span className="font-bold">{(elapsedMsRef.current / 1000).toFixed(3)}초</span></div>
        </div>

        {/* 5x5 그리드 */}
        <div className="bg-white rounded-lg shadow-lg p-2 md:p-4">
          <div className="grid grid-cols-5 gap-1 md:gap-2">
            {layout.map((number, idx) => (
              <button
                key={idx}
                onClick={() => handleCellClick(number)}
                className={`aspect-square flex items-center justify-center font-bold text-lg md:text-xl rounded-lg transition transform active:scale-95 ${
                  taps.includes(number)
                    ? "bg-green-500 text-white"
                    : "bg-gray-200 text-gray-700 hover:bg-gray-300"
                }`}
              >
                {number}
              </button>
            ))}
          </div>
        </div>

        {/* 진행 상황 */}
        <div className="mt-4 text-center text-sm text-gray-600">
          {taps.length}개 / 25개 완료
        </div>
      </div>
    </div>
  );
}
