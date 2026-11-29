"use client";

import { useState, useEffect, useMemo, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

interface CardState {
  id: number;
  symbolId: number;
  isFlipped: boolean;
  isMatched: boolean;
}

export default function MemoryCards({
  attempt,
  onSubmit,
  onClose,
}: QuestRunnerProps) {
  const [cards, setCards] = useState<CardState[]>([]);
  const [moves, setMoves] = useState(0);
  const flipsRef = useRef<number[]>([]);
  const [matchedPairs, setMatchedPairs] = useState(0);
  const [flipped, setFlipped] = useState<number[]>([]);
  const [gameState, setGameState] = useState<"playing" | "completed" | "submitting" | "error">("playing");
  const [finalScore, setFinalScore] = useState<number | null>(null);
  const [bestScore, setBestScore] = useState<number | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [elapsedMs, setElapsedMs] = useState(0);

  const startTimeRef = useRef<number | null>(null);
  const timerRef = useRef<NodeJS.Timeout | null>(null);

  const SYMBOLS = ["🌳", "🌲", "🌴", "🌵", "🌾", "🎄", "🌱", "🍀"];

  // 초기화: 카드 배치 및 타이머 시작
  useEffect(() => {
    const layout = (attempt.payload.cardLayout as number[]) || [];
    const initialCards = layout.map((symbolId, idx) => ({
      id: idx,
      symbolId,
      isFlipped: false,
      isMatched: false,
    }));
    setCards(initialCards);

    // 타이머 시작
    startTimeRef.current = Date.now();
    if (timerRef.current) clearInterval(timerRef.current);
    timerRef.current = setInterval(() => {
      if (startTimeRef.current !== null) {
        setElapsedMs(Date.now() - startTimeRef.current);
      }
    }, 100);

    return () => {
      if (timerRef.current) clearInterval(timerRef.current);
    };
  }, [attempt.payload]);

  // 카드 클릭 핸들러
  const handleCardClick = (cardId: number) => {
    if (gameState !== "playing") return;
    if (flipped.length === 2) return;
    if (flipped.includes(cardId)) return;

    const card = cards[cardId];
    if (card.isMatched) return;

    const newFlipped = [...flipped, cardId];
    setFlipped(newFlipped);

    // 2개 카드가 뒤집혔을 때 비교
    if (newFlipped.length === 2) {
      setMoves((m) => m + 1);
      flipsRef.current.push(newFlipped[0], newFlipped[1]);

      const [firstId, secondId] = newFlipped;
      const firstCard = cards[firstId];
      const secondCard = cards[secondId];

      if (firstCard.symbolId === secondCard.symbolId) {
        // 매칭 성공
        const newCards = [...cards];
        newCards[firstId].isMatched = true;
        newCards[secondId].isMatched = true;
        setCards(newCards);

        const newMatchedPairs = matchedPairs + 1;
        setMatchedPairs(newMatchedPairs);

        setFlipped([]);

        // 게임 완료 확인
        if (newMatchedPairs === 8) {
          setGameState("completed");
        }
      } else {
        // 매칭 실패: 1초 후 카드 뒤로 뒤집기
        setTimeout(() => {
          setFlipped([]);
        }, 1000);
      }
    }
  };

  // 제출 핸들러
  const handleSubmit = async () => {
    setIsSubmitting(true);
    if (timerRef.current) clearInterval(timerRef.current);
    try {
      const result = await onSubmit({
        flips: flipsRef.current,
        clientElapsedMs: elapsedMs,
      });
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

  if (gameState === "completed" && finalScore !== null) {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-forest-50 to-white p-4">
        <div className="text-6xl mb-6">🎉</div>
        <h2 className="text-2xl font-bold text-forest-700 mb-4">완성!</h2>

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
          onClick={() => {
            setGameState("playing");
            setSubmitError(null);
          }}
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
      <div className="mb-6 text-center">
        <h2 className="text-2xl font-bold text-forest-700 mb-2">기억의 조각</h2>
        <div className="flex gap-8 justify-center text-sm mb-2">
          <div>
            <div className="text-gray-600">시도</div>
            <div className="text-xl font-bold text-forest-500">{moves}</div>
          </div>
          <div>
            <div className="text-gray-600">매칭</div>
            <div className="text-xl font-bold text-forest-500">
              {matchedPairs} / 8
            </div>
          </div>
          <div>
            <div className="text-gray-600">시간</div>
            <div className="text-xl font-bold text-forest-500">
              {(elapsedMs / 1000).toFixed(3)}초
            </div>
          </div>
        </div>
      </div>

      {/* 카드 그리드 */}
      <div className="grid grid-cols-4 gap-3 mb-8 max-w-sm w-full">
        {cards.map((card) => (
          <button
            key={card.id}
            onClick={() => handleCardClick(card.id)}
            disabled={gameState !== "playing" || card.isMatched || flipped.includes(card.id)}
            className={`aspect-square rounded-lg font-bold text-2xl transition-all transform ${
              card.isMatched
                ? "bg-forest-200 text-forest-300 opacity-50"
                : flipped.includes(card.id)
                ? "bg-forest-500 text-white"
                : "bg-forest-300 hover:bg-forest-400 active:scale-95"
            } shadow-md`}
          >
            {flipped.includes(card.id) || card.isMatched
              ? SYMBOLS[card.symbolId]
              : "?"}
          </button>
        ))}
      </div>

      {/* 완료 버튼 */}
      {matchedPairs === 8 && finalScore === null && (
        <button
          onClick={handleSubmit}
          disabled={isSubmitting}
          className="px-8 py-3 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 transition-colors disabled:opacity-50 disabled:cursor-not-allowed"
        >
          {isSubmitting ? "제출 중..." : "완료"}
        </button>
      )}
    </div>
  );
}
