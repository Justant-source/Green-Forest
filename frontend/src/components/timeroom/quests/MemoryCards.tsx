"use client";

import { useState, useEffect, useRef, type ComponentType, type SyntheticEvent } from "react";
import { ChristmasTree, GiftBox } from "../christmas/ChristmasDecor";
import { IconSantaHat, IconStar, IconBell, IconSnowman, IconCandyCane, IconHolly, IconSnowflake } from "../christmas/XmasIcons";
import { xmasBtn, xmasBtnSize, xmasInlineError, xmasStatusText } from "../christmas/theme";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { QuestHeader, QuestStatBar, QuestGuide, QuestResultCard, QuestActions, QuestSubmitError, formatElapsed } from "./common";
import { pushInput, countUntrusted, type InputEntry } from "./inputLog";
import { timeRoomFlip, type FlipResponse } from "@/lib/timeroom/questApi";

// 카드 그림 8종 (서버가 주는 0~7 번호에 대응). 이모지는 기기마다 달라 보여서 SVG 로 고정한다.
const SYMBOLS: Array<ComponentType<{ className?: string }>> = [
  IconSantaHat,
  ChristmasTree,
  GiftBox,
  IconStar,
  IconBell,
  IconSnowman,
  IconCandyCane,
  IconHolly,
];
const MIN_MOVES = 8;

const FREE_SEC = 15;
const TIME_PENALTY_PER_SEC = 2; // 0.5초에 1점

/** 서버 공식과 동일: 1000 - 10*(시도-8 초과분) - 2*max(0, 경과초-15) */
const estimateScore = (moves: number, ms: number) =>
  Math.max(
    0,
    Math.min(1000, Math.round(1000 - 10 * Math.max(0, moves - MIN_MOVES) - TIME_PENALTY_PER_SEC * Math.max(0, ms / 1000 - FREE_SEC)))
  );

export default function MemoryCards({ attempt, onSubmit, onClose, onRestart, onRanking, onBegin, retryCost = 10, myDrops = 0 }: QuestRunnerProps) {
  // 카드 배치는 서버만 안다. 카드를 누를 때마다 서버(flip API)가 그 카드의 그림 번호를 알려 준다.
  const cardCount = (attempt.payload.cardCount as number) || 16;
  const eventId = attempt.payload.eventId as number;
  const [matched, setMatched] = useState<boolean[]>(() => Array.from({ length: cardCount }, () => false));
  const [flipped, setFlipped] = useState<number[]>([]);
  // 지금 보이는(열려 있거나 맞춘) 카드의 그림 번호. 서버가 flip 응답으로 준 것만 담는다.
  const [symbols, setSymbols] = useState<Record<number, number>>({});
  const [flipError, setFlipError] = useState<string | null>(null);
  const [moves, setMoves] = useState(0);
  const [elapsedMs, setElapsedMs] = useState(0);
  const [phase, setPhase] = useState<"ready" | "starting" | "playing" | "submitting" | "done" | "error">("ready");
  const [result, setResult] = useState<{ score: number; best: number; improved: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const seqRef = useRef(0); // 서버에 기록된 뒤집기 수(다음 flip 요청의 seq)
  const busyRef = useRef(false); // flip 요청 진행 중에는 다른 카드를 누르지 못하게 한다
  const inputsRef = useRef<InputEntry[]>([]);
  const startRef = useRef(0);
  const finalMsRef = useRef(0);
  const lockRef = useRef(false);

  const matchedPairs = matched.filter(Boolean).length / 2;

  // 표시용 타이머 (시작 시각은 performance.now 기준, 완료 시 고정)
  useEffect(() => {
    if (phase !== "playing") return;
    const id = setInterval(() => setElapsedMs(performance.now() - startRef.current), 50);
    return () => clearInterval(id);
  }, [phase]);

  const beginPlay = () => {
    inputsRef.current = [];
    startRef.current = performance.now();
    setElapsedMs(0);
    setPhase("playing");
  };

  // 서버 시작 기록 성공 후에만 카드를 열고 시간을 잰다. 실패하면 준비 화면에 에러를 띄우고 다시 누르게 한다.
  const start = async () => {
    if (typeof eventId !== "number") {
      setError("게임 데이터를 불러올 수 없어요. 허브로 나갔다가 다시 들어와 주세요.");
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

  const handleCardClick = async (idx: number, e: SyntheticEvent) => {
    if (phase === "playing") pushInput(inputsRef.current, startRef.current, e);
    if (phase !== "playing" || lockRef.current || busyRef.current) return;
    if (matched[idx] || flipped.includes(idx)) return;

    busyRef.current = true;
    setFlipError(null);
    let res: FlipResponse;
    try {
      res = await timeRoomFlip(eventId, attempt.questKey, attempt.attemptId, idx, seqRef.current);
    } catch (err) {
      // 실패하면 아무 것도 바꾸지 않고 다시 누를 수 있게 한다(같은 seq 로 다시 보내도 서버가 중복 기록하지 않는다)
      setFlipError(err instanceof Error ? err.message : "카드를 뒤집지 못했어요. 다시 눌러 주세요.");
      busyRef.current = false;
      return;
    }
    busyRef.current = false;
    seqRef.current = res.seq + 1;
    setSymbols((prev) => ({ ...prev, [idx]: res.symbol }));

    const next = [...flipped, idx];
    setFlipped(next);
    if (next.length < 2) return;

    const [a, b] = next;
    setMoves((m) => m + 1);

    if (res.matched) {
      const nm = [...matched];
      nm[a] = true;
      nm[b] = true;
      setMatched(nm);
      setFlipped([]);
      if (nm.every(Boolean)) {
        // 마지막 짝을 맞추는 즉시 시간 고정 + 자동 제출 (점수는 서버가 기록한 뒤집기로 계산한다)
        const ms = Math.round(performance.now() - startRef.current);
        finalMsRef.current = ms;
        setElapsedMs(ms);
        void submit(ms);
      }
    } else {
      lockRef.current = true;
      setTimeout(() => {
        setFlipped([]);
        setSymbols((prev) => {
          const keep: Record<number, number> = {};
          for (const k of Object.keys(prev)) {
            const i = Number(k);
            if (matched[i] || (i !== a && i !== b)) keep[i] = prev[i];
          }
          return keep;
        });
        lockRef.current = false;
      }, 800);
    }
  };

  const shownMs = phase === "playing" ? elapsedMs : finalMsRef.current;
  const extra = Math.max(0, moves - MIN_MOVES);

  const guide = (
    <QuestGuide
      lines={[
        "4x4 카드를 뒤집어 같은 그림 8쌍을 모두 맞추면 끝나요.",
        "시도(카드 2장 뒤집기)는 8회까지 감점이 없고, 초과하면 1회당 -10점이에요.",
        "시간은 15초까지 감점이 없고, 이후 0.5초당 -1점이에요.",
        "마지막 짝을 맞추는 즉시 시간이 멈추고 점수가 자동 제출돼요.",
        "동점이면 그 점수를 더 최근에 낸 사람이 위예요. 밀려나도 같은 점수를 다시 내면 순위를 되찾아요.",
        "‘게임 시작’을 누르기 전에는 나가도 무료 도전이 사라지지 않아요.",
        "게임을 시작한 뒤에 나가면 이번 도전 기회가 사용돼요. 준비가 되면 시작해 주세요.",
      ]}
    />
  );

  if (phase === "done" && result) {
    return (
      <div className="flex flex-col items-center py-4">
        <QuestHeader title="기억의 조각" goal="완성!" />
        <QuestResultCard
          score={result.score}
          best={result.best}
          improved={result.improved}
          detail={
            <>
              시도 {moves}회{extra > 0 ? ` (8회 초과 ${extra}회 → -${extra * 10}점)` : " (감점 없음)"} · {formatElapsed(finalMsRef.current)}
              {finalMsRef.current / 1000 > FREE_SEC ? ` (-${Math.round(TIME_PENALTY_PER_SEC * (finalMsRef.current / 1000 - FREE_SEC))}점)` : " (감점 없음)"}
            </>
          }
        />
        <QuestActions onRestart={onRestart} retryCost={retryCost} myDrops={myDrops} onClose={onClose} onRanking={onRanking} />
        {guide}
      </div>
    );
  }

  if (phase === "ready" || phase === "starting") {
    return (
      <div className="flex flex-col items-center py-4">
        <QuestHeader title="기억의 조각" goal="같은 그림 8쌍을 모두 맞추세요!" />
        {error && <p className={xmasInlineError}>{error}</p>}
        <button
          onClick={() => void start()}
          disabled={phase === "starting"}
          className={`max-w-sm ${xmasBtn.primary} ${xmasBtnSize.lg}`}
          data-testid="memory-start-button"
        >
          {phase === "starting" ? "준비 중..." : "게임 시작"}
        </button>
        {guide}
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center py-4">
      <QuestHeader title="기억의 조각" goal="같은 그림 8쌍을 모두 맞추세요" />

      <QuestStatBar
        items={[
          { label: "시간", value: formatElapsed(shownMs) },
          { label: "예상 점수", value: estimateScore(moves, shownMs), tone: "accent" },
          { label: "시도", value: moves, tone: extra > 0 ? "warn" : "default" },
          { label: "매칭", value: `${matchedPairs}/8` },
        ]}
      />

      <div className="grid grid-cols-4 gap-2.5 mb-6 max-w-sm w-full rounded-2xl bg-green-800 p-2.5 shadow-inner">
        {Array.from({ length: cardCount }, (_, idx) => {
          const open = matched[idx] || flipped.includes(idx);
          const Symbol = SYMBOLS[symbols[idx]] ?? IconStar;
          return (
            <button
              key={idx}
              onClick={(e) => void handleCardClick(idx, e)}
              disabled={phase !== "playing" || matched[idx]}
              className={`aspect-square flex items-center justify-center rounded-xl transition-all shadow-md ${
                matched[idx]
                  ? "bg-green-100 ring-2 ring-green-400 opacity-70"
                  : open
                  ? "bg-white ring-2 ring-yellow-300"
                  : "xmas-wrap bg-red-600 text-white/80 ring-1 ring-white/50 active:scale-95"
              }`}
            >
              {open ? <Symbol className="h-[68%] w-[68%]" /> : <IconSnowflake className="h-[42%] w-[42%]" />}
            </button>
          );
        })}
      </div>

      {flipError && <p className={xmasInlineError}>{flipError}</p>}
      {phase === "submitting" && <p className={xmasStatusText}>점수 계산 중...</p>}
      {phase === "error" && <QuestSubmitError message={error} onRetry={() => void submit(finalMsRef.current)} />}

      {guide}
    </div>
  );
}
