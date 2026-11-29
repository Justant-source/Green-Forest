"use client";

import { useState, useEffect } from "react";
import { useRouter } from "next/navigation";
import TimeRoomQuestCards from "./TimeRoomQuestCards";
import TimeRoomQuestRunner from "./TimeRoomQuestRunner";
import TimeRoomRankingPanel from "./TimeRoomRankingPanel";
import type { TimeRoomState, QuestAttempt } from "@/lib/timeroom/api";

interface TimeRoomHubProps {
  eventId: number;
  initialState: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
  view?: "ranking" | null;
  questKey?: string | null;
}

export default function TimeRoomHub({
  eventId,
  initialState,
  onStateChange,
  view: initialView,
  questKey: initialQuestKey,
}: TimeRoomHubProps) {
  const router = useRouter();
  const [state, setState] = useState<TimeRoomState>(initialState);
  const [activeQuestKey, setActiveQuestKey] = useState<string | null>(initialQuestKey ?? null);
  const [attempt, setAttempt] = useState<QuestAttempt | null>(null);
  const [showRanking, setShowRanking] = useState(initialView === "ranking");

  // Update showRanking and activeQuestKey when view or questKey changes
  useEffect(() => {
    if (initialView === "ranking") {
      setShowRanking(true);
      setActiveQuestKey(null);
    } else if (initialQuestKey) {
      setShowRanking(false);
      setActiveQuestKey(initialQuestKey);
    } else {
      setShowRanking(false);
      setActiveQuestKey(null);
    }
  }, [initialView, initialQuestKey]);

  const handleStateChange = (newState: TimeRoomState) => {
    setState(newState);
    onStateChange(newState);
  };

  const handleShowRanking = () => {
    router.push(`/time-room/${eventId}?view=ranking`);
  };

  const handleCloseRanking = () => {
    router.back();
  };

  const handleQuestSelect = (quest: TimeRoomState["quests"][0], att: QuestAttempt) => {
    router.push(`/time-room/${eventId}?quest=${quest.key}`);
    setActiveQuestKey(quest.key);
    setAttempt(att);
  };

  const handleCloseQuest = () => {
    router.back();
  };

  const isEnded = state.status === "ENDED" || state.status === "SCORED";

  if (isEnded) {
    return (
      <div className="space-y-4">
        <div className="flex items-center gap-2 text-sm">
          <button
            onClick={() => router.back()}
            className="text-gray-500 hover:text-gray-700"
          >
            ← 뒤로
          </button>
        </div>
        <div className="bg-blue-50 border border-blue-200 rounded-lg p-6 text-center">
          <p className="text-sm text-blue-700">
            {state.status === "ENDED"
              ? "이벤트가 종료되었습니다."
              : "이벤트가 종료되고 점수 집계 중입니다."}
          </p>
        </div>
      </div>
    );
  }

  if (showRanking) {
    return (
      <div className="space-y-5">
        <div className="text-xl font-bold text-gray-900">시간의 방 랭킹</div>
        <TimeRoomRankingPanel
          eventId={eventId}
          state={state}
          onStateChange={handleStateChange}
          onClose={handleCloseRanking}
        />
      </div>
    );
  }

  if (attempt && activeQuestKey) {
    return (
      <div className="space-y-5">
        <TimeRoomQuestRunner
          eventId={eventId}
          questKey={activeQuestKey}
          attempt={attempt}
          state={state}
          onStateChange={handleStateChange}
          onClose={handleCloseQuest}
        />
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-2 text-sm">
        <button
          onClick={() => router.back()}
          className="text-gray-500 hover:text-gray-700"
        >
          ← 뒤로
        </button>
      </div>

      {/* 헤더: 내 점수, 물방울 */}
      <div className="bg-gradient-to-r from-purple-500 to-indigo-600 rounded-2xl p-6 text-white">
        <div className="grid grid-cols-2 gap-4">
          <div>
            <p className="text-sm opacity-90">종합 점수</p>
            <p className="text-3xl font-bold">{state.myTotal}</p>
          </div>
          <div className="text-right">
            <p className="text-sm opacity-90">내 물방울</p>
            <p className="text-3xl font-bold">{state.myDrops}💧</p>
          </div>
        </div>
      </div>

      {/* 퀘스트 카드 목록 */}
      <TimeRoomQuestCards
        eventId={eventId}
        quests={state.quests}
        policy={state.policy}
        myDrops={state.myDrops}
        state={state}
        onQuestSelect={handleQuestSelect}
        onStateChange={handleStateChange}
      />

      {/* 랭킹 보기 버튼 */}
      <button
        onClick={handleShowRanking}
        className="w-full py-3 px-4 bg-indigo-100 hover:bg-indigo-200 text-indigo-700 font-semibold rounded-lg transition"
      >
        랭킹 보기
      </button>
    </div>
  );
}
