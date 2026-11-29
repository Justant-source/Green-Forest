"use client";

import { useState, useEffect, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

export default function StopWatch({
  onSubmit,
  onClose,
}: QuestRunnerProps) {
  const [elapsed, setElapsed] = useState(0); // 밀리초
  const [isRunning, setIsRunning] = useState(false);
  const [gameState, setGameState] = useState<"ready" | "playing" | "stopped" | "submitting" | "completed" | "error">("ready");
  const [finalScore, setFinalScore] = useState<number | null>(null);
  const [bestScore, setBestScore] = useState<number | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const intervalRef = useRef<NodeJS.Timeout | null>(null);

  // 타이머 로직
  useEffect(() => {
    if (isRunning) {
      intervalRef.current = setInterval(() => {
        setElapsed((e) => e + 10);
      }, 10);
    } else {
      if (intervalRef.current) clearInterval(intervalRef.current);
    }
    return () => {
      if (intervalRef.current) clearInterval(intervalRef.current);
    };
  }, [isRunning]);

  const startGame = () => {
    setElapsed(0);
    setIsRunning(true);
    setGameState("playing");
  };

  const stopGame = () => {
    setIsRunning(false);
    setGameState("stopped");
  };

  const handleSubmit = async () => {
    setIsSubmitting(true);
    try {
      const result = await onSubmit({}); // 클라이언트 제출값 무시, 서버가 판정
      setFinalScore(result.score);
      setBestScore(result.best);
      setGameState("completed");
    } catch (error) {
      setSubmitError(
        error instanceof Error
          ? error.message
          : "제출 실패. 다시 시도해주세요."
      );
      setGameState("error");
    } finally {
      setIsSubmitting(false);
    }
  };

  const reset = () => {
    setElapsed(0);
    setIsRunning(false);
    setGameState("ready");
    setSubmitError(null);
  };

  const formatTime = (ms: number) => {
    const totalSeconds = Math.floor(ms / 1000);
    const milliseconds = Math.floor((ms % 1000) / 10);
    return `${totalSeconds.toString().padStart(2, "0")}.${milliseconds.toString().padStart(2, "0")}`;
  };

  if (gameState === "completed" && finalScore !== null) {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-forest-50 to-white p-4">
        <div className="text-6xl mb-6">⏱️</div>
        <h2 className="text-2xl font-bold text-forest-700 mb-4">완료!</h2>

        <div className="bg-white rounded-lg shadow-lg p-6 w-full max-w-sm mb-6">
          <div className="mb-4">
            <div className="text-sm text-gray-600 mb-1">획득 점수</div>
            <div className="text-4xl font-bold text-forest-500">{finalScore}</div>
          </div>
          <div>
            <div className="text-sm text-gray-600 mb-1">최고 점수</div>
            <div className="text-2xl font-bold text-forest-600">{bestScore}</div>
          </div>
        </div>

        <button
          onClick={onClose}
          className="w-full px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors"
        >
          돌아가기
        </button>
      </div>
    );
  }

  if (gameState === "error") {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-white p-4">
        <div className="text-4xl mb-4">❌</div>
        <h2 className="text-xl font-bold text-gray-700 mb-4">제출 실패</h2>
        <p className="text-gray-600 mb-6 text-center">{submitError}</p>

        <button
          onClick={reset}
          className="px-6 py-2 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors mb-2"
        >
          다시 시도
        </button>
        <button
          onClick={onClose}
          className="px-6 py-2 text-forest-500 hover:text-forest-600"
        >
          돌아가기
        </button>
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-forest-50 to-white p-4">
      <div className="mb-8 text-center">
        <h2 className="text-2xl font-bold text-forest-700 mb-4">초침 멈추기</h2>
        <p className="text-sm text-gray-600">정확히 10.00초에 멈추세요!</p>
      </div>

      {/* 타이머 디스플레이 */}
      <div className="mb-12 text-center">
        <div
          className={`font-mono text-7xl font-bold mb-4 p-6 rounded-2xl ${
            gameState === "ready"
              ? "text-gray-400 bg-gray-100"
              : gameState === "playing"
              ? "text-forest-500 bg-forest-50"
              : "text-forest-600 bg-forest-100"
          }`}
        >
          {formatTime(elapsed)}
        </div>

        {/* 목표 표시 */}
        <div className="text-sm text-gray-600">목표: 10.00초</div>
      </div>

      {/* 컨트롤 버튼 */}
      <div className="flex gap-4 w-full max-w-sm mb-6">
        {gameState === "ready" && (
          <button
            onClick={startGame}
            className="flex-1 px-6 py-4 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors active:scale-95"
          >
            시작
          </button>
        )}

        {gameState === "playing" && (
          <button
            onClick={stopGame}
            className="flex-1 px-6 py-4 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors active:scale-95"
          >
            멈추기
          </button>
        )}

        {gameState === "stopped" && finalScore === null && (
          <>
            <button
              onClick={reset}
              disabled={isSubmitting}
              className="flex-1 px-6 py-4 bg-gray-400 text-white rounded-lg font-semibold hover:bg-gray-500 transition-colors active:scale-95 disabled:opacity-50"
            >
              재시작
            </button>
            <button
              onClick={handleSubmit}
              disabled={isSubmitting}
              className="flex-1 px-6 py-4 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors active:scale-95 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              {isSubmitting ? "제출 중..." : "제출"}
            </button>
          </>
        )}
      </div>

      {/* 힌트 */}
      {gameState === "stopped" && (
        <div className="text-center text-sm text-gray-600 max-w-sm">
          <div className="mb-2">
            {Math.abs(elapsed - 10000) <= 100
              ? "🎯 거의 다 왔어요!"
              : Math.abs(elapsed - 10000) <= 500
              ? "⚠️ 조금 차이가 나요"
              : "❌ 더 조정이 필요해요"}
          </div>
          <div>오차: {Math.abs(elapsed - 10000)} ms</div>
        </div>
      )}
    </div>
  );
}
