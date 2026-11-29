"use client";

import { useState } from "react";
import TimeRoomQuestCards from "./TimeRoomQuestCards";
import TimeRoomQuestRunner from "./TimeRoomQuestRunner";
import TimeRoomRankingPanel from "./TimeRoomRankingPanel";
import type { TimeRoomState, QuestAttempt } from "@/lib/timeroom/api";

interface TimeRoomHubProps {
  eventId: number;
  initialState: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
}

export default function TimeRoomHub({
  eventId,
  initialState,
  onStateChange,
}: TimeRoomHubProps) {
  const [state, setState] = useState<TimeRoomState>(initialState);
  const [activeQuestKey, setActiveQuestKey] = useState<string | null>(null);
  const [attempt, setAttempt] = useState<QuestAttempt | null>(null);
  const [showRanking, setShowRanking] = useState(false);

  const handleStateChange = (newState: TimeRoomState) => {
    setState(newState);
    onStateChange(newState);
  };

  const isEnded = state.status === "ENDED" || state.status === "SCORED";

  if (isEnded) {
    return (
      <div className="bg-blue-50 border border-blue-200 rounded-lg p-6 text-center">
        <p className="text-sm text-blue-700">
          {state.status === "ENDED"
            ? "이벤트가 종료되었습니다."
            : "이벤트가 종료되고 점수 집계 중입니다."}
        </p>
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
          onClose={() => setShowRanking(false)}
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
          onClose={() => {
            setAttempt(null);
            setActiveQuestKey(null);
          }}
        />
      </div>
    );
  }

  return (
    <div className="space-y-6">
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
        onQuestSelect={(quest, att) => {
          setActiveQuestKey(quest.key);
          setAttempt(att);
        }}
        onStateChange={handleStateChange}
      />

      {/* 랭킹 보기 버튼 */}
      <button
        onClick={() => setShowRanking(true)}
        className="w-full py-3 px-4 bg-indigo-100 hover:bg-indigo-200 text-indigo-700 font-semibold rounded-lg transition"
      >
        📊 랭킹 보기
      </button>
    </div>
  );
}
