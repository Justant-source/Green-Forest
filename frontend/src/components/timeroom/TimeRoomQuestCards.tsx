"use client";

import { kstHourOfEpoch, parseServerInstant } from "@/lib/datetime";
import { IconCards, IconStopwatch, IconGrid, IconFlag, IconLetter, IconLock } from "./christmas/XmasIcons";
import { xmasBtn, xmasBtnSize, xmasNoticeOnDark } from "./christmas/theme";
import { useState, useRef, useEffect } from "react";
import TimeRoomRetryModal from "./TimeRoomRetryModal";
import { GiftBox } from "./christmas/ChristmasDecor";

/** 퀘스트별 선물 상자 색·아이콘 (키가 없으면 순서대로 순환) */
const GIFT_THEMES = [
  { box: "#dc2626", ribbon: "#facc15", from: "from-red-600", to: "to-rose-700" },
  { box: "#16a34a", ribbon: "#fde047", from: "from-green-600", to: "to-emerald-700" },
  { box: "#2563eb", ribbon: "#f8fafc", from: "from-blue-600", to: "to-indigo-700" },
  { box: "#9333ea", ribbon: "#facc15", from: "from-purple-600", to: "to-fuchsia-700" },
  { box: "#ea580c", ribbon: "#f8fafc", from: "from-orange-500", to: "to-red-600" },
];
const QUEST_THEME_INDEX: Record<string, number> = Object.fromEntries(QUEST_KEYS.map((k, i) => [k, i]));
const QUEST_ICONS = [IconCards, IconStopwatch, IconGrid, IconFlag, IconLetter];
function giftTheme(key: string, i: number) {
  const idx = (QUEST_THEME_INDEX[key] ?? i) % GIFT_THEMES.length;
  return { ...GIFT_THEMES[idx], Icon: QUEST_ICONS[idx] };
}
import { timeRoomStartAttempt, timeRoomState, TimeRoomError, newIdempotencyKey } from "@/lib/timeroom/api";
import { QUEST_KEYS } from "@/lib/timeroom/questTypes";
import type { TimeRoomState, TimeRoomQuest, TimeRoomPolicy, QuestAttempt } from "@/lib/timeroom/api";

interface TimeRoomQuestCardsProps {
  eventId: number;
  quests: TimeRoomQuest[];
  policy: TimeRoomPolicy;
  myDrops: number;
  state: TimeRoomState;
  onQuestSelect: (quest: TimeRoomQuest, attempt: QuestAttempt) => void;
  onStateChange: (state: TimeRoomState) => void;
}

function LockedQuestCard({ quest, state, onOpen, index }: { quest: TimeRoomQuest; state: TimeRoomState; onOpen: () => void; index: number }) {
  const [countdown, setCountdown] = useState<string>("");
  const [opened, setOpened] = useState(false);
  const countdownIntervalRef = useRef<NodeJS.Timeout | null>(null);

  useEffect(() => {
    // serverNow는 KST 벽시계 문자열 → 실제 epoch로 변환해 기기 시계와의 오프셋을 한 번 계산
    const serverBase = parseServerInstant(state.serverNow)?.getTime() ?? Date.now();
    const offset = serverBase - Date.now();
    const updateCountdown = () => {
      if (!quest.openAtMs) return;

      const serverNow = Date.now() + offset;
      const msUntilOpen = quest.openAtMs - serverNow;

      if (msUntilOpen <= 0) {
        setOpened(true);
        // Could trigger refresh here
        return;
      }

      const hours = Math.floor(msUntilOpen / (1000 * 60 * 60));
      const minutes = Math.floor((msUntilOpen % (1000 * 60 * 60)) / (1000 * 60));
      const seconds = Math.floor((msUntilOpen % (1000 * 60)) / 1000);

      setOpened(false);
      setCountdown(`${hours}시간 ${String(minutes).padStart(2, '0')}분 ${String(seconds).padStart(2, '0')}초 후 오픈`);
    };

    updateCountdown();
    countdownIntervalRef.current = setInterval(updateCountdown, 1000);

    return () => {
      if (countdownIntervalRef.current) {
        clearInterval(countdownIntervalRef.current);
      }
    };
  }, [quest.openAtMs, state]);

  // 오픈 시각은 항상 KST(UTC+9)로 표시 (기기 시간대 무관)
  const openHour = quest.openAtMs ? kstHourOfEpoch(quest.openAtMs) : 0;

  const theme = giftTheme(quest.key, index);

  return (
    <div className={`relative overflow-hidden rounded-2xl bg-gradient-to-br ${theme.from} ${theme.to} p-4 shadow-xl ring-2 ring-white/70`}>
      {/* 포장 리본 (세로·가로) */}
      <div aria-hidden className="absolute inset-y-0 left-1/2 w-5 -translate-x-1/2" style={{ backgroundColor: theme.ribbon, opacity: 0.9 }} />
      <div aria-hidden className="absolute inset-x-0 top-1/2 h-5 -translate-y-1/2" style={{ backgroundColor: theme.ribbon, opacity: 0.9 }} />
      <div aria-hidden className="xmas-wrap absolute inset-0" />
      <div aria-hidden className="xmas-shine absolute inset-0 opacity-40" />

      <div className="absolute right-3 top-3 z-10 inline-flex items-center gap-1 rounded-full bg-black/45 px-2.5 py-1 text-xs font-bold text-white">
        <IconLock className="h-3 w-3" />
        {String(openHour).padStart(2, "0")}:00 오픈
      </div>

      <div className="relative z-10 flex items-center justify-center py-3">
        <div className="relative">
          <GiftBox className="xmas-bob h-20 w-20 drop-shadow-xl" color={theme.box} ribbon={theme.ribbon} />
          <span className="absolute inset-0 flex items-center justify-center pt-5 text-3xl font-black text-white drop-shadow-[0_2px_4px_rgba(0,0,0,0.6)]">?</span>
        </div>
      </div>

      <div className="relative z-10">
        <button
          type="button"
          disabled={!opened}
          onClick={onOpen}
          className={`w-full rounded-xl py-2.5 text-sm font-bold tabular-nums transition ${
            opened
              ? "bg-gradient-to-r from-yellow-300 to-amber-400 text-red-900 shadow-lg active:scale-[0.98]"
              : "bg-black/45 text-white cursor-not-allowed"
          }`}
        >
          {opened ? "선물 상자 열기" : countdown || "…"}
        </button>
      </div>
    </div>
  );
}

export default function TimeRoomQuestCards({
  eventId,
  quests,
  myDrops,
  state,
  onQuestSelect,
  onStateChange,
}: TimeRoomQuestCardsProps) {
  const [selectedQuest, setSelectedQuest] = useState<TimeRoomQuest | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [state_, setState_] = useState<TimeRoomState>(state);
  const inFlightRef = useRef(false);
  // 사용자 의도(퀘스트+시도 횟수)당 하나의 Idempotency-Key. 자동 재시도·수동 재탭에 같은 값을 쓰고, 성공/확정 실패 후에만 갱신
  const startKeyRef = useRef<{ sig: string; key: string } | null>(null);
  const countdownCheckIntervalRef = useRef<NodeJS.Timeout | null>(null);

  // Monitor for quest unlock: when a countdown reaches zero, refetch state
  const stateRecvAtRef = useRef<number>(Date.now());
  useEffect(() => {
    stateRecvAtRef.current = Date.now();
    setState_(state);
  }, [state]);

  useEffect(() => {
    const checkForUnlock = async () => {
      const lockedQuests = state_.quests.filter((q) => q.locked && q.openAtMs);
      if (lockedQuests.length === 0) return;

      const serverNow =
        Date.now() + ((parseServerInstant(state_.serverNow)?.getTime() ?? Date.now()) - stateRecvAtRef.current);
      const shouldRefresh = lockedQuests.some((q) => q.openAtMs && q.openAtMs <= serverNow);

      if (shouldRefresh) {
        try {
          const updatedState = await timeRoomState(eventId);
          setState_(updatedState);
          onStateChange(updatedState);
        } catch {
          // Ignore refresh errors
        }
      }
    };

    // Check every second
    countdownCheckIntervalRef.current = setInterval(checkForUnlock, 1000);

    return () => {
      if (countdownCheckIntervalRef.current) {
        clearInterval(countdownCheckIntervalRef.current);
      }
    };
  }, [eventId, state_, onStateChange]);

  // Handle visibility change to refetch state
  useEffect(() => {
    const handleVisibilityChange = async () => {
      if (document.hidden) return;

      try {
        const updatedState = await timeRoomState(eventId);
        setState_(updatedState);
        onStateChange(updatedState);
      } catch {
        // Ignore refresh errors
      }
    };

    document.addEventListener("visibilitychange", handleVisibilityChange);
    return () => {
      document.removeEventListener("visibilitychange", handleVisibilityChange);
    };
  }, [eventId, onStateChange]);

  const handleQuestStart = async (quest: TimeRoomQuest) => {
    if (loading) return;

    // 재도전 비용이 실제로 발생하는 경우에만 비용 확인 모달 표시 (직전 시도가 시작되지 않았으면 nextAttemptCost = 0)
    if (quest.attempts > 0 && quest.retryable && quest.nextAttemptCost > 0) {
      setSelectedQuest(quest);
      return;
    }

    // 비용 확인이 필요 없는 경우 즉시 시작
    await startAttempt(quest);
  };

  const startAttempt = async (quest: TimeRoomQuest) => {
    if (inFlightRef.current) return;
    inFlightRef.current = true;

    try {
      setLoading(true);
      setError(null);

      // ACTIVITY(재도전 없음) 퀘스트는 시도 시작 없이 컴포넌트가 자체 API로 진행한다.
      if (!quest.retryable) {
        onQuestSelect(quest, {
          attemptId: 0,
          questKey: quest.key,
          attemptNo: 0,
          payload: {},
          startedAt: "",
          cost: 0,
          myDrops: state.myDrops,
        });
        return;
      }

      const sig = `${eventId}:${quest.key}:${quest.attempts}`;
      if (!startKeyRef.current || startKeyRef.current.sig !== sig) {
        startKeyRef.current = { sig, key: newIdempotencyKey() };
      }
      const attempt = await timeRoomStartAttempt(eventId, quest.key, startKeyRef.current.key);
      startKeyRef.current = null;

      // state 갱신 (drop은 응답에서 반영)
      const updatedState: TimeRoomState = {
        ...state,
        myDrops: attempt.myDrops,
      };
      onStateChange(updatedState);

      onQuestSelect(quest, attempt);
      setSelectedQuest(null);
    } catch (err) {
      // 확정 실패(재시도 불가)면 키를 버리고, 네트워크/일시 오류면 같은 키로 다시 시도하게 둔다
      if (err instanceof TimeRoomError && !err.retryable) startKeyRef.current = null;
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "시도 시작 실패";
      setError(msg);
    } finally {
      setLoading(false);
      inFlightRef.current = false;
    }
  };

  return (
    <>
      {error && (
        <div className={`mb-3 ${xmasNoticeOnDark}`}>
          {error}
          <button
            onClick={() => setError(null)}
            className="ml-2 underline hover:no-underline"
          >
            닫기
          </button>
        </div>
      )}

      <div className="grid grid-cols-1 gap-4">
        {state_.quests.map((quest, index) => {
          const theme = giftTheme(quest.key, index);
          if (quest.locked) {
            return <LockedQuestCard
                key={quest.key}
                index={index}
                quest={quest}
                state={state_}
                onOpen={() => {
                  timeRoomState(eventId)
                    .then((st) => {
                      setState_(st);
                      onStateChange(st);
                    })
                    .catch(() => {});
                }}
              />;
          }

          // 서버는 미참여 퀘스트도 myBest 0 을 줄 수 있으므로 시도 횟수로 참여 여부를 판단한다.
          // 단, 감사(GOOD_WORDS)는 시도 기록 없이 점수만 쌓이므로(보낸 감사·받은 감사 가산) 점수가 있으면 참여로 본다.
          const played = quest.attempts > 0 || (quest.myBest ?? 0) > 0;
          return (
            <div
              key={quest.key}
              role="button"
              tabIndex={0}
              className="relative cursor-pointer overflow-hidden rounded-2xl bg-white shadow-xl ring-2 ring-white/70 transition active:scale-[0.99]"
              onClick={() => handleQuestStart(quest)}
              onKeyDown={(e) => {
                if (e.target !== e.currentTarget) return;
                if (e.key === "Enter" || e.key === " ") {
                  e.preventDefault();
                  handleQuestStart(quest);
                }
              }}
            >
              {/* 상자 뚜껑 띠 */}
              <div className={`relative flex items-center gap-3 bg-gradient-to-r ${theme.from} ${theme.to} px-4 py-3 text-white`}>
                <div aria-hidden className="xmas-wrap absolute inset-0" />
                <div className="relative flex h-12 w-12 shrink-0 items-center justify-center rounded-xl bg-white/20 ring-1 ring-white/40">
                  <theme.Icon className="h-8 w-8" />
                </div>
                <div className="relative min-w-0 flex-1">
                  <h3 className="truncate text-base font-black">{quest.title}</h3>
                  <p className="text-[11px] font-semibold text-white/80">
                    {quest.retryable ? `도전 ${quest.attempts}회` : played ? "참여 완료" : "자유 참여"}
                  </p>
                </div>
                <div className="relative shrink-0 rounded-xl bg-white/95 px-2.5 py-1 text-right shadow">
                  <p className="text-[10px] font-bold text-gray-500">최고점</p>
                  <p className={`text-lg font-black leading-tight tabular-nums ${played ? "text-red-600" : "text-gray-300"}`}>
                    {played ? quest.myBest ?? 0 : "—"}
                  </p>
                </div>
              </div>

              <div className="px-4 pb-4 pt-3">
                <p className="line-clamp-2 text-xs leading-relaxed text-gray-600">{quest.description}</p>

                <button
                  disabled={loading}
                  className={`mt-3 ${xmasBtn.primary} ${xmasBtnSize.md}`}
                >
                  {loading ? (
                    "진행 중..."
                  ) : quest.attempts > 0 && quest.retryable && quest.nextAttemptCost > 0 ? (
                    <>
                      재도전 <span className="rounded-full bg-white/25 px-1.5 py-0.5 text-xs">💧{quest.nextAttemptCost}</span>
                    </>
                  ) : played ? (
                    "다시 입장하기"
                  ) : (
                    "입장하기"
                  )}
                </button>
              </div>
            </div>
          );
        })}
      </div>

      {/* 재도전 비용 확인 모달 */}
      {selectedQuest && selectedQuest.attempts > 0 && selectedQuest.retryable && selectedQuest.nextAttemptCost > 0 && (
        <TimeRoomRetryModal
          quest={selectedQuest}
          cost={selectedQuest.nextAttemptCost}
          myDrops={myDrops}
          onConfirm={async () => {
            await startAttempt(selectedQuest);
          }}
          errorMessage={error}
          onCancel={() => {
            setSelectedQuest(null);
            setError(null);
          }}
        />
      )}
    </>
  );
}
