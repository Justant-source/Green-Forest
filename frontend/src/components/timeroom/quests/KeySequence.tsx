"use client";

import { useState, useRef } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";

const BUTTON_COLORS = ["bg-red-500", "bg-blue-500", "bg-green-500", "bg-yellow-500"];
const BUTTON_LABELS = ["빨강", "파랑", "초록", "노랑"];
const MAX_SEQUENCE_LENGTH = 20;
const SHOW_SEQUENCE_DELAY = 1000; // 버튼 쇼 사이 딜레이 (ms)

type GameState = "ready" | "showing" | "playing" | "gameover" | "result";

export default function KeySequence({ attempt, onSubmit, onClose }: QuestRunnerProps) {
  const [gameState, setGameState] = useState<GameState>("ready");
  const [currentLevel, setCurrentLevel] = useState(0);
  const [userInputs, setUserInputs] = useState<number[]>([]);
  const [result, setResult] = useState<{ score: number; best: number } | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [activButton, setActiveButton] = useState<number | null>(null);
  const sequenceRef = useRef<number[]>([]);
  const startTimeRef = useRef<number>(0);

  const payload = attempt.payload as {
    numButtons?: number;
    maxLevels?: number;
    sequence?: number[];
  } | null;
  const numButtons = payload?.numButtons || 4;

  // 게임 시작
  const startGame = () => {
    // 서버에서 받은 sequence 사용
    if (payload?.sequence) {
      sequenceRef.current = payload.sequence;
    } else {
      // 혹시 없으면 임시로 생성 (에러 처리)
      sequenceRef.current = Array.from({ length: MAX_SEQUENCE_LENGTH }, () =>
        Math.floor(Math.random() * numButtons)
      );
    }

    setUserInputs([]);
    setCurrentLevel(0);
    setError(null);
    startTimeRef.current = Date.now();
    showNextLevel();
  };

  // 다음 레벨 표시
  const showNextLevel = async () => {
    setGameState("showing");
    const newLevel = currentLevel + 1;
    setCurrentLevel(newLevel);

    // 전체 순서를 보여준다
    for (let i = 0; i < newLevel && i < sequenceRef.current.length; i++) {
      const btn = sequenceRef.current[i];
      await new Promise((resolve) => {
        setTimeout(() => {
          setActiveButton(btn);
        }, SHOW_SEQUENCE_DELAY * i);

        setTimeout(() => {
          setActiveButton(null);
          resolve(null);
        }, SHOW_SEQUENCE_DELAY * i + 300);
      });
    }

    setUserInputs([]);
    setGameState("playing");
  };

  // 버튼 클릭 처리
  const handleButtonClick = async (buttonIndex: number) => {
    if (gameState !== "playing") return;

    setActiveButton(buttonIndex);
    setTimeout(() => setActiveButton(null), 200);

    const newInputs = [...userInputs, buttonIndex];
    setUserInputs(newInputs);

    // 정답 확인
    if (buttonIndex !== sequenceRef.current[userInputs.length]) {
      // 틀렸다
      setGameState("gameover");
      return;
    }

    // 맞았는지 확인
    if (newInputs.length === sequenceRef.current.length) {
      if (currentLevel >= MAX_SEQUENCE_LENGTH) {
        // 최대 레벨 도달
        finishGame(true);
      } else {
        // 다음 레벨
        await new Promise((resolve) => setTimeout(resolve, 500));
        showNextLevel();
      }
    }
  };

  // 게임 완료
  const finishGame = async (willSubmit: boolean = false) => {
    setGameState("result");
    setLoading(true);

    try {
      const res = await onSubmit({
        inputs: userInputs.length > 0 ? sequenceRef.current : [],
        reachedLevel: currentLevel,
      });
      setResult({ score: res.score, best: res.best });
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "제출 중 오류가 발생했습니다. 다시 시도해주세요."
      );
      setGameState("gameover");
    }
    setLoading(false);
  };

  const handleGameOverSubmit = () => {
    finishGame(true);
  };

  if (gameState === "result" && result) {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-purple-50 to-purple-100 p-4">
        <div className="bg-white rounded-lg shadow-lg p-8 max-w-sm w-full text-center">
          <h2 className="text-2xl font-bold mb-4 text-gray-800">게임 완료!</h2>

          <div className="mb-6">
            <div className="text-5xl font-bold text-purple-600 mb-2">{result.score}</div>
            <div className="text-sm text-gray-500">이번 점수</div>
          </div>

          <div className="mb-6 p-4 bg-gray-50 rounded">
            <div className="text-sm text-gray-600 mb-1">최고 점수</div>
            <div className="text-3xl font-bold text-gray-800">{result.best}</div>
          </div>

          <button
            onClick={onClose}
            className="w-full bg-purple-600 hover:bg-purple-700 text-white font-bold py-3 rounded-lg transition"
          >
            허브로 돌아가기
          </button>
        </div>
      </div>
    );
  }

  if (gameState === "gameover") {
    return (
      <div className="flex flex-col items-center justify-center min-h-screen bg-gradient-to-b from-red-50 to-red-100 p-4">
        <div className="bg-white rounded-lg shadow-lg p-8 max-w-sm w-full text-center">
          <h2 className="text-2xl font-bold mb-4 text-red-600">게임 오버!</h2>
          <div className="mb-6">
            <div className="text-4xl font-bold text-gray-800 mb-2">{currentLevel}단계</div>
            <div className="text-sm text-gray-500">달성한 단계</div>
          </div>

          {error && (
            <div className="mb-4 p-3 bg-red-50 border border-red-300 text-red-700 text-sm rounded">
              {error}
            </div>
          )}

          <div className="flex gap-3">
            <button
              onClick={startGame}
              className="flex-1 bg-blue-600 hover:bg-blue-700 text-white font-bold py-2 rounded-lg transition"
            >
              다시 시도
            </button>
            <button
              onClick={handleGameOverSubmit}
              disabled={loading}
              className="flex-1 bg-purple-600 hover:bg-purple-700 disabled:bg-gray-400 text-white font-bold py-2 rounded-lg transition"
            >
              {loading ? "제출 중..." : "제출"}
            </button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-gradient-to-b from-indigo-50 to-indigo-100 p-4 flex flex-col items-center justify-center">
      <div className="max-w-sm w-full">
        {/* 소개 및 준비 화면 */}
        {gameState === "ready" && (
          <div className="bg-white rounded-lg shadow-lg p-8 text-center">
            <h1 className="text-2xl font-bold mb-4 text-gray-800">시간의 열쇠</h1>
            <p className="text-gray-600 mb-6">색깔 버튼의 순서를 기억하고 따라하세요!</p>
            <div className="mb-6 p-4 bg-indigo-50 rounded text-sm text-gray-700">
              <div className="mb-2">시작하면:</div>
              <ul className="text-left space-y-1 ml-2">
                <li>• 버튼 순서가 점점 길어집니다</li>
                <li>• 반짝이는 버튼의 순서를 따라하세요</li>
                <li>• 틀리면 게임 오버</li>
              </ul>
            </div>
            <button
              onClick={startGame}
              className="w-full bg-indigo-600 hover:bg-indigo-700 text-white font-bold py-3 rounded-lg transition"
            >
              게임 시작
            </button>
          </div>
        )}

        {/* 게임 중 */}
        {(gameState === "showing" || gameState === "playing") && (
          <div className="bg-white rounded-lg shadow-lg p-8">
            <div className="text-center mb-6">
              <div className="text-3xl font-bold text-indigo-600">{currentLevel}</div>
              <div className="text-sm text-gray-500">단계</div>
            </div>

            {/* 4개 버튼 그리드 */}
            <div className="grid grid-cols-2 gap-4 mb-6">
              {Array.from({ length: numButtons }).map((_, idx) => (
                <button
                  key={idx}
                  onClick={() => handleButtonClick(idx)}
                  disabled={gameState !== "playing"}
                  className={`aspect-square rounded-lg font-bold text-white text-lg transition transform ${
                    activButton === idx ? "scale-110 brightness-150" : "brightness-100"
                  } ${BUTTON_COLORS[idx]} hover:brightness-110 disabled:opacity-50`}
                >
                  {BUTTON_LABELS[idx]}
                </button>
              ))}
            </div>

            {gameState === "showing" && (
              <div className="text-center text-sm text-gray-500">
                순서를 보여주는 중...
              </div>
            )}
            {gameState === "playing" && (
              <div className="text-center text-sm text-green-600 font-semibold">
                따라하세요!
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
