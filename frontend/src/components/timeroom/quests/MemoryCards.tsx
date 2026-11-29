"use client";

import { useState, useEffect, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

const SYMBOLS = ["🌳", "🌲", "🌴", "🌵", "🌾", "🎄", "🌱", "🍀"];
const MIN_MOVES = 8;

const FREE_SEC = 15;
const TIME_PENALTY_PER_SEC = 2; // 0.5초에 1점

/** 서버 공식과 동일: 1000 - 10*(시도-8 초과분) - 2*max(0, 경과초-15) */
const estimateScore = (moves: number, ms: number) =>
  Math.max(
    0,
    Math.min(1000, Math.round(1000 - 10 * Math.max(0, moves - MIN_MOVES) - TIME_PENALTY_PER_SEC * Math.max(0, ms / 1000 - FREE_SEC)))
  );

export default function MemoryCards({ attempt, onSubmit, onClose }: QuestRunnerProps) {
  const layout = (attempt.payload.cardLayout as number[]) || [];
  const [matched, setMatched] = useState<boolean[]>(() => layout.map(() => false));
  const [flipped, setFlipped] = useState<number[]>([]);
  const [moves, setMoves] = useState(0);
  const [elapsedMs, setElapsedMs] = useState(0);
  const [phase, setPhase] = useState<"playing" | "submitting" | "done" | "error">("playing");
  const [result, setResult] = useState<{ score: number; best: number; improved: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const flipsRef = useRef<number[]>([]);
  const startRef = useRef(performance.now());
  const finalMsRef = useRef(0);
  const lockRef = useRef(false);

  const matchedPairs = matched.filter(Boolean).length / 2;

  // 표시용 타이머 (시작 시각은 performance.now 기준, 완료 시 고정)
  useEffect(() => {
    if (phase !== "playing") return;
    const id = setInterval(() => setElapsedMs(performance.now() - startRef.current), 50);
    return () => clearInterval(id);
  }, [phase]);

  const submit = async (ms: number) => {
    setPhase("submitting");
    setError(null);
    try {
      const res = await onSubmit({ flips: flipsRef.current, clientElapsedMs: ms });
      setResult(res);
      setPhase("done");
    } catch (e) {
      setError(e instanceof Error ? e.message : "제출 실패");
      setPhase("error");
    }
  };

  const handleCardClick = (idx: number) => {
    if (phase !== "playing" || lockRef.current) return;
    if (matched[idx] || flipped.includes(idx)) return;

    const next = [...flipped, idx];
    setFlipped(next);
    if (next.length < 2) return;

    const [a, b] = next;
    flipsRef.current.push(a, b);
    setMoves((m) => m + 1);

    if (layout[a] === layout[b]) {
      const nm = [...matched];
      nm[a] = true;
      nm[b] = true;
      setMatched(nm);
      setFlipped([]);
      if (nm.every(Boolean)) {
        // 마지막 짝을 맞추는 즉시 시간 고정 + 자동 제출
        const ms = Math.round(performance.now() - startRef.current);
        finalMsRef.current = ms;
        setElapsedMs(ms);
        void submit(ms);
      }
    } else {
      lockRef.current = true;
      setTimeout(() => {
        setFlipped([]);
        lockRef.current = false;
      }, 800);
    }
  };

  const shownMs = phase === "playing" ? elapsedMs : finalMsRef.current;
  const extra = Math.max(0, moves - MIN_MOVES);

  if (phase === "done" && result) {
    return (
      <div className="flex flex-col items-center py-4">
        <div className="text-5xl mb-3">🎉</div>
        <h2 className="text-2xl font-bold text-forest-700 mb-4">완성!</h2>
        <div className="bg-white rounded-xl shadow p-5 w-full max-w-sm mb-5 space-y-3 text-center">
          <div className="text-sm text-gray-600">
            시도 {moves}회{extra > 0 ? ` (8회 초과 ${extra}회 → -${extra * 10}점)` : " (감점 없음)"} · {(finalMsRef.current / 1000).toFixed(1)}초
            {finalMsRef.current / 1000 > FREE_SEC ? ` (-${Math.round(TIME_PENALTY_PER_SEC * (finalMsRef.current / 1000 - FREE_SEC))}점)` : " (감점 없음)"}
          </div>
          <div>
            <div className="text-xs text-gray-500">획득 점수</div>
            <div className="text-5xl font-bold text-forest-500">{result.score}</div>
            {result.improved && <div className="text-xs text-green-600 mt-1">✨ 최고 기록 갱신!</div>}
          </div>
          <div className="pt-3 border-t border-gray-100">
            <div className="text-xs text-gray-500">내 최고 점수</div>
            <div className="text-2xl font-bold text-indigo-600">{result.best}</div>
          </div>
        </div>
        <button onClick={onClose} className="w-full max-w-sm px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors">
          돌아가기
        </button>
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center py-4">
      <h2 className="text-2xl font-bold text-forest-700 mb-1">기억의 조각</h2>
      <p className="text-xs text-gray-500 mb-4">시도 8회까지·15초까지 감점 없음 · 초과 시 시도 회당 -10점 · 15초 이후 0.5초당 -1점</p>

      <div className="flex gap-6 justify-center text-sm mb-4">
        <div className="text-center">
          <div className="text-gray-600">시도</div>
          <div className={`text-xl font-bold ${extra > 0 ? "text-rose-500" : "text-forest-500"}`}>{moves}</div>
        </div>
        <div className="text-center">
          <div className="text-gray-600">매칭</div>
          <div className="text-xl font-bold text-forest-500">{matchedPairs} / 8</div>
        </div>
        <div className="text-center">
          <div className="text-gray-600">시간</div>
          <div className="text-xl font-bold text-forest-500 tabular-nums">{(shownMs / 1000).toFixed(1)}초</div>
        </div>
        <div className="text-center">
          <div className="text-gray-600">예상 점수</div>
          <div className="text-xl font-bold text-indigo-600 tabular-nums">{estimateScore(moves, shownMs)}</div>
        </div>
      </div>

      <div className="grid grid-cols-4 gap-3 mb-6 max-w-sm w-full">
        {layout.map((sym, idx) => {
          const open = matched[idx] || flipped.includes(idx);
          return (
            <button
              key={idx}
              onClick={() => handleCardClick(idx)}
              disabled={phase !== "playing" || matched[idx]}
              className={`aspect-square rounded-lg font-bold text-2xl transition-all shadow-md ${
                matched[idx]
                  ? "bg-forest-200 text-forest-700 opacity-60"
                  : open
                  ? "bg-forest-500 text-white"
                  : "bg-forest-300 hover:bg-forest-400 active:scale-95"
              }`}
            >
              {open ? SYMBOLS[sym] : "?"}
            </button>
          );
        })}
      </div>

      {phase === "submitting" && <p className="text-sm text-gray-600">점수 계산 중...</p>}
      {phase === "error" && (
        <div className="text-center space-y-3">
          <p className="text-sm text-red-600">{error}</p>
          <button onClick={() => void submit(finalMsRef.current)} className="px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold">
            다시 제출
          </button>
        </div>
      )}
    </div>
  );
}
