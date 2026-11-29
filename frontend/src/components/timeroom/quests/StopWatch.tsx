"use client";

import { useState, useEffect, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

export default function StopWatch({
  attempt,
  onSubmit,
  onClose,
}: QuestRunnerProps) {
  const [elapsed, setElapsed] = useState(0); // UI 표시용 elapsed (밀리초)
  const [isRunning, setIsRunning] = useState(false);
  const [gameState, setGameState] = useState<"ready" | "playing" | "stopped" | "submitting" | "completed" | "error">("ready");
  const [finalScore, setFinalScore] = useState<number | null>(null);
  const [bestScore, setBestScore] = useState<number | null>(null);
  const [measuredElapsedMs, setMeasuredElapsedMs] = useState<number | null>(null); // 실제 측정된 elapsed
  const [errorMs, setErrorMs] = useState<number | null>(null); // 오차
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [improved, setImproved] = useState(false);

  const intervalRef = useRef<NodeJS.Timeout | null>(null);
  const startTimeRef = useRef<number | null>(null); // performance.now() 기준 시작 시간
  const startAttemptTimeRef = useRef<number | null>(null); // attempt 응답 도착 시간 (startedAt 타이밍)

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
    // 타이머 시작: performance.now() 기준으로 측정 시작
    startTimeRef.current = performance.now();
    startAttemptTimeRef.current = performance.now();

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
      // 클라이언트 측정 elapsed 계산 (performance.now 기준)
      const clientElapsedMs = startTimeRef.current
        ? Math.round(performance.now() - startTimeRef.current)
        : null;

      // 제출 (clientElapsedMs 포함)
      const submission: Record<string, unknown> = {};
      if (clientElapsedMs !== null) {
        submission.clientElapsedMs = clientElapsedMs;
      }

      const result = await onSubmit(submission);
      setFinalScore(result.score);
      setBestScore(result.best);
      setImproved(result.improved);

      // 결과 화면에서 표시할 measured elapsed
      setMeasuredElapsedMs(clientElapsedMs);
      const error = Math.abs((clientElapsedMs || 0) - 10000);
      setErrorMs(error);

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
    startTimeRef.current = null;
    startAttemptTimeRef.current = null;
  };

  /**
   * UI 표시용 포맷 (3 decimals: X.XXX 형식)
   * 화면을 가리는 동안에는 이 형식으로 표시
   */
  const formatTimeThreeDecimals = (ms: number) => {
    const seconds = Math.floor(ms / 1000);
    const decimals = Math.floor(ms % 1000);
    return `${seconds.toString().padStart(2, "0")}.${decimals.toString().padStart(3, "0")}`;
  };

  /**
   * 오차 표시 (부호 포함)
   */
  const formatError = (ms: number) => {
    const sign = ms === 0 ? "" : ms > 0 ? "+" : "";
    return `${sign}${ms.toFixed(0)}ms`;
  };

  /**
   * 점수 대역 판정
   */
  const getScoreBand = (error: number) => {
    if (error <= 100) {
      return "900점 이상 (9.900~10.100초 안)";
    } else if (error <= 200) {
      return "250점 이상 (10.200초 이내)";
    } else {
      return "점수 급감 구간";
    }
  };

  if (gameState === "completed" && finalScore !== null && measuredElapsedMs !== null && errorMs !== null) {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-forest-50 to-white p-4">
        <div className="text-6xl mb-6">⏱️</div>
        <h2 className="text-2xl font-bold text-forest-700 mb-4">완료!</h2>

        <div className="bg-white rounded-lg shadow-lg p-6 w-full max-w-sm mb-6">
          {/* 측정된 시간 */}
          <div className="mb-4 pb-4 border-b border-gray-200">
            <div className="text-sm text-gray-600 mb-1">측정 시간</div>
            <div className="font-mono text-2xl font-bold text-forest-700">
              {formatTimeThreeDecimals(measuredElapsedMs)}초
            </div>
            <div className="text-sm text-gray-500 mt-1">
              오차: {errorMs > 0 ? "+" : ""}{errorMs.toFixed(0)}ms
            </div>
          </div>

          {/* 획득 점수 */}
          <div className="mb-4">
            <div className="text-sm text-gray-600 mb-1">획득 점수</div>
            <div className="text-4xl font-bold text-forest-500">{finalScore}</div>
            {improved && (
              <div className="text-xs text-green-600 mt-1">✨ 최고 기록 갱신!</div>
            )}
          </div>

          {/* 최고 점수 */}
          <div className="mb-4 pb-4 border-b border-gray-200">
            <div className="text-sm text-gray-600 mb-1">최고 점수</div>
            <div className="text-2xl font-bold text-forest-600">{bestScore}</div>
          </div>

          {/* 점수 대역 정보 */}
          <div className="bg-blue-50 p-3 rounded">
            <div className="text-xs text-gray-700">
              <div className="font-semibold mb-1">점수 대역:</div>
              {getScoreBand(errorMs)}
            </div>
          </div>
        </div>

        <button
          onClick={onClose}
          className="w-full px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors"
          data-testid="stopwatch-complete-close-button"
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
          data-testid="stopwatch-error-retry-button"
        >
          다시 시도
        </button>
        <button
          onClick={onClose}
          className="px-6 py-2 text-forest-500 hover:text-forest-600"
          data-testid="stopwatch-error-close-button"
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
        <p className="text-sm text-gray-600">정확히 10.000초에 멈추세요!</p>
      </div>

      {/* 타이머 디스플레이 (화면을 가리는 동안에만 표시, 3 decimals) */}
      <div className="mb-12 text-center">
        <div
          className={`font-mono text-7xl font-bold mb-4 p-6 rounded-2xl ${
            gameState === "ready"
              ? "text-gray-400 bg-gray-100"
              : gameState === "playing"
              ? "text-forest-500 bg-forest-50"
              : "text-forest-600 bg-forest-100"
          }`}
          data-testid="stopwatch-timer-display"
        >
          {formatTimeThreeDecimals(elapsed)}
        </div>

        {/* 목표 표시 */}
        <div className="text-sm text-gray-600">목표: 10.000초</div>
      </div>

      {/* 컨트롤 버튼 */}
      <div className="flex gap-4 w-full max-w-sm mb-6">
        {gameState === "ready" && (
          <button
            onClick={startGame}
            className="flex-1 px-6 py-4 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors active:scale-95"
            data-testid="stopwatch-start-button"
          >
            시작
          </button>
        )}

        {gameState === "playing" && (
          <button
            onClick={stopGame}
            className="flex-1 px-6 py-4 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors active:scale-95"
            data-testid="stopwatch-stop-button"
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
              data-testid="stopwatch-reset-button"
            >
              재시작
            </button>
            <button
              onClick={handleSubmit}
              disabled={isSubmitting}
              className="flex-1 px-6 py-4 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors active:scale-95 disabled:opacity-50 disabled:cursor-not-allowed"
              data-testid="stopwatch-submit-button"
            >
              {isSubmitting ? "제출 중..." : "제출"}
            </button>
          </>
        )}
      </div>

      {/* 힌트 (멈추고 난 후) */}
      {gameState === "stopped" && (
        <div className="text-center text-sm text-gray-600 max-w-sm" data-testid="stopwatch-hint">
          <div className="mb-2">
            {Math.abs(elapsed - 10000) <= 100
              ? "🎯 거의 다 왔어요!"
              : Math.abs(elapsed - 10000) <= 500
              ? "⚠️ 조금 차이가 나요"
              : "❌ 더 조정이 필요해요"}
          </div>
          <div>오차: {Math.abs(elapsed - 10000)}ms</div>
        </div>
      )}
    </div>
  );
}
