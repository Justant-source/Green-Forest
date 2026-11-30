"use client";

import { useState, useEffect, useRef, type SyntheticEvent } from "react";
import { xmasBtn, xmasBtnSize, xmasInlineError, xmasStatusText } from "../christmas/theme";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { QuestHeader, QuestStatBar, QuestGuide, QuestResultCard, QuestActions, QuestSubmitError, formatElapsed } from "./common";
import { pushInput, countUntrusted, type InputEntry } from "./inputLog";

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
  onRanking,
  onBegin,
  retryCost = 10,
  myDrops = 0,
}: QuestRunnerProps) {
  const [elapsed, setElapsed] = useState(0);
  const [phase, setPhase] = useState<"ready" | "starting" | "playing" | "submitting" | "done" | "error">("ready");
  const [result, setResult] = useState<{ score: number; best: number; improved: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const startRef = useRef(0);
  const rafRef = useRef<number | null>(null);
  const finalMsRef = useRef(0);
  const inputsRef = useRef<InputEntry[]>([]);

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

  const beginPlay = () => {
    inputsRef.current = [];
    startRef.current = performance.now();
    setElapsed(0);
    setPhase("playing");
  };

  // 서버 시작 기록 성공 후에만 시계를 돌린다. 실패하면 준비 화면에 에러를 띄우고 다시 누르게 한다.
  const start = async () => {
    if (!onBegin) {
      beginPlay();
      return;
    }
    setError(null);
    setPhase("starting");
    try {
      await onBegin();
    } catch (e) {
      setError(e instanceof Error ? e.message : "게임을 시작하지 못했어요. 다시 눌러 주세요.");
      setPhase("ready");
      return;
    }
    beginPlay();
  };

  const idle = phase === "ready" || phase === "starting";

  const submit = async (ms: number) => {
    setPhase("submitting");
    setError(null);
    try {
      const res = await onSubmit({
        clientElapsedMs: ms,
        inputs: inputsRef.current,
        untrusted: countUntrusted(inputsRef.current),
      });
      setResult(res);
      setPhase("done");
    } catch (e) {
      setError(e instanceof Error ? e.message : "제출 실패");
      setPhase("error");
    }
  };

  // 멈추는 즉시 정지 + 자동 제출
  const stop = (e: SyntheticEvent) => {
    pushInput(inputsRef.current, startRef.current, e);
    const ms = Math.round(performance.now() - startRef.current);
    finalMsRef.current = ms;
    setElapsed(ms);
    void submit(ms);
  };

  const errMs = Math.abs(finalMsRef.current - TARGET_MS);
  const signed = finalMsRef.current - TARGET_MS;
  const showTimer = phase === "done" || phase === "submitting" || phase === "error" ? finalMsRef.current : elapsed;

  const guide = (
    <QuestGuide
      lines={[
        "‘시작’을 누르면 시계가 올라가요. 정확히 10.000초에 ‘멈추기’를 누르세요.",
        "멈추는 즉시 점수가 자동 제출돼요.",
        "10초에 가까울수록 높은 점수예요. 0.5초 차이 = 850점, 1초 차이 = 700점, 3초 차이 = 500점, 5초 차이 = 300점이에요.",
        "10초보다 일찍 멈추든 늦게 멈추든 같은 오차면 같은 점수예요.",
        "동점이면 그 점수를 더 최근에 낸 사람이 위예요. 밀려나도 같은 점수를 다시 내면 순위를 되찾아요.",
        "‘시작’을 누르기 전에는 나가도 무료 도전이 사라지지 않아요.",
        "게임을 시작한 뒤에 나가면 이번 도전 기회가 사용돼요. 준비가 되면 시작해 주세요.",
      ]}
    />
  );

  if (phase === "done" && result) {
    return (
      <div className="flex flex-col items-center py-4">
        <QuestHeader title="초침 멈추기" goal="기록 완료!" />
        <QuestResultCard
          score={result.score}
          best={result.best}
          improved={result.improved}
          detail={
            <>
              {formatTime(finalMsRef.current)}초 · 오차 {signed > 0 ? "+" : signed < 0 ? "-" : ""}
              {errMs}ms
            </>
          }
        />
        <QuestActions onRestart={onRestart} retryCost={retryCost} myDrops={myDrops} onClose={onClose} onRanking={onRanking} />
        {guide}
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center py-4">
      <QuestHeader title="초침 멈추기" goal="정확히 10.000초에 멈추세요!" />

      <QuestStatBar
        items={[
          { label: "시간", value: formatElapsed(showTimer) },
          { label: "예상 점수", value: idle ? "-" : estimateScore(showTimer), tone: "accent", testId: "stopwatch-estimate" },
        ]}
      />

      <div
        className={`font-mono text-6xl font-bold mb-2 px-6 py-5 rounded-2xl tabular-nums bg-[#0b1a3a] shadow-inner ring-4 ${
          idle ? "text-slate-500 ring-slate-300" : phase === "playing" ? "text-yellow-300 ring-red-500" : "text-green-300 ring-green-500"
        }`}
        data-testid="stopwatch-timer-display"
      >
        {formatTime(showTimer)}
      </div>
      <div className="text-sm font-semibold text-gray-500 mb-6">목표: 10.000초</div>

      {idle && error && <p className={xmasInlineError}>{error}</p>}

      {idle && (
        <button
          onClick={() => void start()}
          disabled={phase === "starting"}
          className={`max-w-sm ${xmasBtn.primary} ${xmasBtnSize.lg}`}
          data-testid="stopwatch-start-button"
        >
          {phase === "starting" ? "준비 중..." : "시작"}
        </button>
      )}

      {phase === "playing" && (
        <button onClick={(e) => stop(e)} className={`max-w-sm ${xmasBtn.primary} w-full px-6 py-6 text-xl ring-4 ring-yellow-300`} data-testid="stopwatch-stop-button">
          멈추기
        </button>
      )}

      {phase === "submitting" && <p className={xmasStatusText}>점수 계산 중...</p>}

      {phase === "error" && <QuestSubmitError message={error} onRetry={() => void submit(finalMsRef.current)} />}

      {guide}
    </div>
  );
}
