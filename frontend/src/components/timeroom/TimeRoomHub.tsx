"use client";

import { useState, useEffect, useRef } from "react";
import { IconClock, IconTrophy } from "./christmas/XmasIcons";
import { useRouter } from "next/navigation";
import TimeRoomQuestCards from "./TimeRoomQuestCards";
import TimeRoomQuestRunner from "./TimeRoomQuestRunner";
import TimeRoomRankingPanel from "./TimeRoomRankingPanel";
import TimeRoomReceivedWishes from "./TimeRoomReceivedWishes";
import {
  ChristmasTree,
  Rudolph,
  Santa,
  SnowCard,
  RibbonTitle,
  StringLights,
  XmasBackButton,
} from "./christmas/ChristmasDecor";
import { parseServerInstant } from "@/lib/datetime";
import type { TimeRoomState, QuestAttempt } from "@/lib/timeroom/api";

interface TimeRoomHubProps {
  eventId: number;
  initialState: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
  view?: "ranking" | null;
  questKey?: string | null;
  /** 랭킹 화면에서 처음 열 탭 (퀘스트 key) */
  rankingTab?: string | null;
}

/** 이벤트 종료까지 남은 시간 (서버 시각 기준 오프셋 보정) */
function useEndCountdown(state: TimeRoomState): string | null {
  const [text, setText] = useState<string | null>(null);
  useEffect(() => {
    const end = parseServerInstant(state.endAt)?.getTime();
    const server = parseServerInstant(state.serverNow)?.getTime();
    if (!end || !server) return undefined;
    const offset = server - Date.now();
    const update = () => {
      const ms = end - (Date.now() + offset);
      if (ms <= 0) {
        setText(null);
        return;
      }
      const h = Math.floor(ms / 3600000);
      const m = Math.floor((ms % 3600000) / 60000);
      const s = Math.floor((ms % 60000) / 1000);
      setText(`${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`);
    };
    update();
    const id = setInterval(update, 1000);
    return () => clearInterval(id);
  }, [state.endAt, state.serverNow]);
  return text;
}

const KO_COUNT = ["", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열"];

/** 산타·루돌프·트리가 있는 상단 히어로 */
function XmasHero({ state, ended }: { state: TimeRoomState; ended: boolean }) {
  const countdown = useEndCountdown(state);
  return (
    <div className="relative overflow-hidden rounded-3xl bg-gradient-to-br from-red-700 via-red-600 to-rose-700 px-4 pb-4 pt-3 text-white shadow-2xl ring-4 ring-white/80">
      <StringLights className="-mx-2 mb-1" />
      <div className="relative flex items-end justify-between gap-2">
        <Santa className="xmas-sway h-20 w-16 shrink-0 drop-shadow-lg" />
        <div className="min-w-0 flex-1 pb-2 text-center">
          <p className="text-[11px] font-bold uppercase tracking-[0.25em] text-yellow-200">Merry Christmas</p>
          <h1 className="mt-0.5 whitespace-nowrap text-xl font-black leading-tight drop-shadow">2026 시간의 방</h1>
          <p className="mt-1 text-xs text-red-100">
            {ended
              ? "올해의 선물 상자가 모두 열렸어요"
              : `${KO_COUNT[state.quests.length] ? KO_COUNT[state.quests.length] + " " : state.quests.length}개의 선물 상자에 도전하세요`}
          </p>
        </div>
        <Rudolph className="xmas-bob h-20 w-16 shrink-0 drop-shadow-lg" />
      </div>

      <div className="mt-3 grid grid-cols-2 gap-2">
        <div className="rounded-2xl bg-white/15 px-3 py-2 ring-1 ring-white/30 backdrop-blur">
          <p className="text-[11px] font-semibold text-red-100">{ended ? "최종 종합 점수" : "종합 점수"}</p>
          <p className="text-2xl font-black tabular-nums">{state.myTotal}</p>
        </div>
        <div className="rounded-2xl bg-white/15 px-3 py-2 text-right ring-1 ring-white/30 backdrop-blur">
          <p className="text-[11px] font-semibold text-red-100">내 물방울</p>
          <p className="text-2xl font-black tabular-nums">
            {state.myDrops}
            <span className="ml-0.5 text-lg">💧</span>
          </p>
        </div>
      </div>

      {!ended && countdown && (
        <div className="mt-2 flex items-center justify-center gap-1.5 rounded-full bg-black/20 py-1.5 text-xs font-semibold text-yellow-100">
          <IconClock className="h-3.5 w-3.5" />
          이벤트 종료까지 <span className="font-black tabular-nums">{countdown}</span>
        </div>
      )}
    </div>
  );
}

export default function TimeRoomHub({
  eventId,
  initialState,
  onStateChange,
  view: initialView,
  questKey: initialQuestKey,
  rankingTab,
}: TimeRoomHubProps) {
  const router = useRouter();
  const [state, setState] = useState<TimeRoomState>(initialState);
  const [activeQuestKey, setActiveQuestKey] = useState<string | null>(initialQuestKey ?? null);
  const [attempt, setAttempt] = useState<QuestAttempt | null>(null);
  const [showRanking, setShowRanking] = useState(initialView === "ranking");
  // 앱 안에서 push 로 들어온 적이 있을 때만 router.back() 을 쓴다(직접 링크 방문자가 사이트를 벗어나지 않게)
  const navigatedInAppRef = useRef(false);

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
    navigatedInAppRef.current = true;
    router.push(`/time-room/${eventId}?view=ranking`);
  };

  // 랭킹에서 시간의 방으로: 히스토리를 한 칸 되돌린 뒤 허브 주소로 교체한다.
  // (직접 링크로 랭킹에 들어온 경우에도 사이트를 벗어나지 않고 허브가 보이게)
  const handleCloseRanking = () => {
    if (navigatedInAppRef.current) router.back();
    router.replace(`/time-room/${eventId}`);
  };

  const handleQuestSelect = (quest: TimeRoomState["quests"][0], att: QuestAttempt) => {
    navigatedInAppRef.current = true;
    router.push(`/time-room/${eventId}?quest=${quest.key}`);
    setActiveQuestKey(quest.key);
    setAttempt(att);
  };

  // 시간의 방(허브)으로 돌아간다. 히스토리를 뒤로 가지 않고 허브 주소로 교체해 항상 허브가 보이게 한다.
  const handleCloseQuest = () => {
    setAttempt(null);
    setActiveQuestKey(null);
    router.replace(`/time-room/${eventId}`);
  };

  // 퀘스트 화면에서 랭킹으로: 퀘스트 주소를 랭킹 주소로 교체해 랭킹에서 뒤로가기하면 허브로 돌아온다.
  // 방금 플레이한 퀘스트의 탭이 열리도록 tab 파라미터를 붙인다.
  const handleQuestRanking = () => {
    const tab = activeQuestKey ? `&tab=${encodeURIComponent(activeQuestKey)}` : "";
    setAttempt(null);
    setActiveQuestKey(null);
    router.replace(`/time-room/${eventId}?view=ranking${tab}`);
  };

  const isEnded = state.status === "ENDED" || state.status === "SCORED";

  if (isEnded) {
    return (
      <div className="space-y-6">
        <XmasBackButton onClick={() => router.back()} />

        <XmasHero state={state} ended />

        {/* 종료 안내 */}
        <SnowCard className="text-center">
          <p className="text-sm font-bold text-green-800">
            {state.status === "SCORED"
              ? "이벤트가 종료되고 결과가 확정되었어요."
              : "이벤트가 종료되었습니다."}
          </p>
          <p className="mt-1 text-xs text-gray-600">아래에서 최종 랭킹과 받은 감사를 확인할 수 있어요.</p>
        </SnowCard>

        {/* 최종 랭킹 */}
        <section className="space-y-3">
          <RibbonTitle>최종 랭킹</RibbonTitle>
          <TimeRoomRankingPanel
            eventId={eventId}
            state={state}
            onStateChange={handleStateChange}
            ended
          />
        </section>

        {/* 받은 덕담 */}
        <section className="space-y-3">
          <RibbonTitle>받은 감사</RibbonTitle>
          <SnowCard>
            <TimeRoomReceivedWishes eventId={eventId} />
          </SnowCard>
        </section>
      </div>
    );
  }

  if (showRanking) {
    return (
      <div className="space-y-5">
        <div className="flex items-center justify-between">
          <XmasBackButton onClick={handleCloseRanking} label="시간의 방" />
          <span className="rounded-full bg-red-600 px-3 py-1 text-xs font-bold text-white shadow-lg ring-2 ring-white/70">
            {state.myDrops}💧
          </span>
        </div>
        <div className="flex items-end justify-center gap-2">
          <ChristmasTree className="h-16 w-12" />
          <h1 className="pb-1 text-2xl font-black text-white drop-shadow">시간의 방 랭킹</h1>
          <ChristmasTree className="h-16 w-12" />
        </div>
        <TimeRoomRankingPanel
          key={rankingTab ?? "OVERALL"}
          eventId={eventId}
          state={state}
          onStateChange={handleStateChange}
          initialTab={rankingTab}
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
          onRanking={handleQuestRanking}
        />
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <XmasBackButton onClick={() => router.back()} />

      <XmasHero state={state} ended={false} />

      <RibbonTitle>오늘의 선물 상자</RibbonTitle>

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
        className="relative w-full overflow-hidden rounded-2xl bg-gradient-to-r from-green-700 via-emerald-600 to-green-700 px-4 py-3.5 text-base font-black text-white shadow-xl ring-2 ring-yellow-300/80 transition active:scale-[0.98]"
      >
        <span aria-hidden className="xmas-shine absolute inset-0" />
        <span className="relative inline-flex items-center justify-center gap-2">
          <IconTrophy className="h-6 w-6" />
          랭킹 보기
        </span>
      </button>
    </div>
  );
}
