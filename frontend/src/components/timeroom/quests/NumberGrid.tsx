"use client";

import { useState, useEffect, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { QuestHeader, QuestStatBar, QuestGuide, QuestResultCard, QuestActions, QuestSubmitError, formatElapsed } from "./common";

const FREE_SEC = 15;
const FAST_SEC = 30;
const WRONG_PENALTY = 10;

/** 시간 점수: 15초까지 1000, 15~30초 0.5초당 -1, 30초 이후 0.25초당 -1 */
const timeScoreOf = (ms: number) => {
  const sec = ms / 1000;
  const slow = Math.max(0, Math.min(sec, FAST_SEC) - FREE_SEC);
  const fast = Math.max(0, sec - FAST_SEC);
  return Math.max(0, 1000 - 2 * slow - 4 * fast);
};

const estimate = (ms: number, wrong: number) =>
  Math.max(0, Math.min(1000, Math.round(timeScoreOf(ms) - WRONG_PENALTY * wrong)));

export default function NumberGrid({ attempt, onSubmit, onClose, onRestart, onRanking, onBegin, retryCost = 10, myDrops = 0 }: QuestRunnerProps) {
  const layout = ((attempt.payload as { layout?: number[] } | null)?.layout ?? []) as number[];
  const [phase, setPhase] = useState<"ready" | "starting" | "playing" | "submitting" | "done" | "error">("ready");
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

  const beginPlay = () => {
    tapsRef.current = [];
    startRef.current = performance.now();
    setNextNum(1);
    setWrong(0);
    setElapsedMs(0);
    setPhase("playing");
  };

  // 서버 시작 기록 성공 후에만 게임을 시작한다. 실패하면 준비 화면에 에러를 띄우고 다시 누르게 한다.
  const start = async () => {
    if (layout.length !== 25) {
      setError("게임 데이터를 불러올 수 없어요.");
      setPhase("error");
      return;
    }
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

  const guide = (
    <QuestGuide
      lines={[
        "1부터 25까지 순서대로 최대한 빠르게 터치하세요.",
        `${FREE_SEC}초까지는 감점이 없고, 15~30초는 0.5초당 -1점, 30초부터는 0.25초당 -1점이에요.`,
        `잘못 누르면 1회당 -${WRONG_PENALTY}점이에요(게임은 계속돼요).`,
        "25를 누르는 즉시 시간이 멈추고 점수가 자동 제출돼요.",
        "‘게임 시작’을 누르기 전에는 나가도 무료 도전이 사라지지 않아요.",
        "게임을 시작한 뒤에 나가면 이번 도전 기회가 사용돼요. 준비가 되면 시작해 주세요.",
      ]}
    />
  );

  if (phase === "done" && result) {
    return (
      <div className="flex flex-col items-center py-4">
        <QuestHeader title="시간의 숫자판" goal="🎉 완료!" />
        <QuestResultCard
          score={result.score}
          best={result.best}
          improved={result.improved}
          detail={
            <>
              {formatElapsed(finalMsRef.current)}
              {finalMsRef.current / 1000 > FREE_SEC && ` (-${Math.round(1000 - timeScoreOf(finalMsRef.current))}점)`} · 오답 {wrong}회
              {wrong > 0 && ` (-${wrong * WRONG_PENALTY}점)`}
            </>
          }
        />
        <QuestActions onRestart={onRestart} retryCost={retryCost} myDrops={myDrops} onClose={onClose} onRanking={onRanking} />
        {guide}
      </div>
    );
  }

  if (phase === "error" && tapsRef.current.length < 25) {
    return (
      <div className="flex flex-col items-center py-4">
        <QuestHeader title="시간의 숫자판" />
        <p className="text-sm text-red-600 mb-4">{error}</p>
        <QuestActions onClose={onClose} onRanking={onRanking} />
      </div>
    );
  }

  if (phase === "ready" || phase === "starting") {
    return (
      <div className="flex flex-col items-center py-4">
        <QuestHeader title="시간의 숫자판" goal="1부터 25까지 순서대로 최대한 빠르게 터치하세요!" />
        {error && <p className="text-sm text-red-600 mb-3 text-center">{error}</p>}
        <button
          onClick={() => void start()}
          disabled={phase === "starting"}
          className="w-full max-w-sm bg-forest-500 hover:bg-forest-600 disabled:bg-gray-300 text-white font-bold py-3 rounded-lg transition active:scale-95 disabled:active:scale-100"
        >
          {phase === "starting" ? "준비 중..." : "게임 시작"}
        </button>
        {guide}
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center py-4">
      <QuestHeader title="시간의 숫자판" goal="1부터 25까지 순서대로 터치하세요" />
      <div className="w-full max-w-sm">
        <QuestStatBar
          items={[
            { label: "시간", value: formatElapsed(shownMs) },
            { label: "예상 점수", value: estimate(shownMs, wrong), tone: "accent" },
            { label: "다음", value: nextNum > 25 ? "-" : nextNum },
            { label: "오답", value: wrong, tone: wrong > 0 ? "warn" : "default" },
          ]}
        />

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
        {phase === "error" && <QuestSubmitError message={error} onRetry={() => void submit(finalMsRef.current)} />}
      </div>
      {guide}
    </div>
  );
}
