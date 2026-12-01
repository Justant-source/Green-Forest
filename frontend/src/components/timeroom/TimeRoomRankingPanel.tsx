"use client";

import { useState, useRef, useEffect } from "react";
import { IconLock } from "./christmas/XmasIcons";
import { XmasLoading } from "./christmas/ChristmasDecor";
import { xmasBtn, xmasModal, xmasNotice, xmasNoticeOnDark } from "./christmas/theme";
import {
  timeRoomRanking,
  timeRoomRankingTop,
  newIdempotencyKey,
  TimeRoomError,
  type TimeRoomState,
  type TimeRoomRankingList,
} from "@/lib/timeroom/api";

interface ConfirmationState {
  type: "first" | null;
  questKey: string;
  cost: number;
  rank: number;
}

interface TimeRoomRankingPanelProps {
  eventId: number;
  state: TimeRoomState;
  onStateChange: (state: TimeRoomState) => void;
  /** 이벤트 종료 후: 점수가 항상 공개되므로 잠금/물방울 UI와 자동 새로고침을 끈다 */
  ended?: boolean;
  /** 처음 열 탭 (퀘스트 결과 화면에서 "랭킹 보기"로 들어온 경우 그 퀘스트 탭) */
  initialTab?: string | null;
}

export default function TimeRoomRankingPanel({
  eventId,
  state,
  onStateChange,
  ended = false,
  initialTab = null,
}: TimeRoomRankingPanelProps) {
  // 해당 퀘스트 탭이 있으면 그 탭으로 시작하고, 아니면 종합 탭
  const [activeTab, setActiveTab] = useState<"OVERALL" | string>(() =>
    initialTab && state.quests.some((q) => q.key === initialTab)
      ? initialTab
      : "OVERALL",
  );
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [rankingList, setRankingList] = useState<TimeRoomRankingList | null>(null);
  const [recvAt, setRecvAt] = useState(0);
  const [, setTick] = useState(0);
  const [confirmation, setConfirmation] = useState<ConfirmationState>({ type: null, questKey: "", cost: 0, rank: 1 });
  const inFlightRef = useRef(false);
  const refreshIntervalRef = useRef<ReturnType<typeof setInterval> | null>(null);

  // 선택된 탭이 가로 스크롤 밖에 있으면 보이도록 옮긴다 (퀘스트 결과에서 뒤쪽 탭으로 들어온 경우)
  const tabBarRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const bar = tabBarRef.current;
    const el = bar?.querySelector<HTMLElement>(`[data-tab="${activeTab}"]`);
    if (!bar || !el) return;
    const left = el.offsetLeft - bar.offsetLeft;
    if (left < bar.scrollLeft || left + el.offsetWidth > bar.scrollLeft + bar.clientWidth) {
      bar.scrollTo({ left: left - (bar.clientWidth - el.offsetWidth) / 2, behavior: "smooth" });
    }
  }, [activeTab]);

  // Fetch ranking list for current tab
  const fetchSeqRef = useRef(0);
  const fetchRankingList = async (questKey: string) => {
    const seq = ++fetchSeqRef.current;
    try {
      const data = await timeRoomRanking(eventId, questKey);
      // 탭을 바꾼 뒤 늦게 도착한 이전 탭 응답은 무시 (느린 네트워크에서 목록이 뒤섞이는 문제 방지)
      if (seq !== fetchSeqRef.current) return;
      setRankingList(data);
      setRecvAt(Date.now());
      setError(null);
    } catch (err) {
      if (seq !== fetchSeqRef.current) return;
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
    }
  };

  // Load ranking list on tab change (이전 탭 목록은 즉시 비우고 로딩 표시)
  useEffect(() => {
    setRankingList(null);
    fetchRankingList(activeTab);
  }, [activeTab, eventId]);

  // Set up 10s refresh interval (종료 후에는 결과가 확정되어 자동 새로고침하지 않는다)
  useEffect(() => {
    if (ended) return undefined;
    if (refreshIntervalRef.current) clearInterval(refreshIntervalRef.current);
    refreshIntervalRef.current = setInterval(() => {
      fetchRankingList(activeTab);
    }, 10000);

    return () => {
      if (refreshIntervalRef.current) clearInterval(refreshIntervalRef.current);
    };
  }, [activeTab, eventId, ended]);

  // 잠금 해제 남은 시간(초) 표시용 1초 틱, 만료 시 목록 재조회
  useEffect(() => {
    const id = setInterval(() => {
      setTick((t) => t + 1);
    }, 1000);
    return () => clearInterval(id);
  }, []);
  // 순위별 잠금 해제 남은 시간(ms). 해제되지 않은 순위는 0
  const remainMsOf = (rank: number) => {
    const until = rankingList?.unlockedUntilMsByRank?.[String(rank)];
    return until && rankingList?.serverNowMs ? until - rankingList.serverNowMs - (Date.now() - recvAt) : 0;
  };
  const remains = [1, 2, 3].map(remainMsOf);
  const unlockedKey = remains.map((r) => (r > 0 ? 1 : 0)).join("");
  const wasUnlockedKeyRef = useRef("000");
  // 사용자 의도(탭+순위)당 하나의 Idempotency-Key. 성공/확정 실패 후에만 갱신
  const topKeyRef = useRef<{ sig: string; key: string } | null>(null);
  useEffect(() => {
    // 해제 중이던 순위가 만료되면 목록을 다시 불러와 점수를 다시 가린다
    const prev = wasUnlockedKeyRef.current;
    if ([0, 1, 2].some((i) => prev[i] === "1" && unlockedKey[i] === "0")) fetchRankingList(activeTab);
    wasUnlockedKeyRef.current = unlockedKey;
  }, [unlockedKey]);
  const anyUnlockedRemainMs = Math.max(0, ...remains);

  const handleConfirmViewFirst = async () => {
    if (inFlightRef.current || state.myDrops < state.policy.topViewCost)
      return;
    inFlightRef.current = true;

    try {
      setLoading(true);
      setError(null);

      const sig = `${eventId}:${activeTab}:${confirmation.rank}`;
      if (!topKeyRef.current || topKeyRef.current.sig !== sig) {
        topKeyRef.current = { sig, key: newIdempotencyKey() };
      }
      const result = await timeRoomRankingTop(eventId, activeTab, confirmation.rank, topKeyRef.current.key);
      topKeyRef.current = null;

      // state 갱신
      onStateChange({
        ...state,
        myDrops: result.myDrops,
      });

      await fetchRankingList(activeTab);
      setConfirmation({ type: null, questKey: "", cost: 0, rank: 1 });
    } catch (err) {
      // 확정 실패(재시도 불가)면 키를 버리고, 네트워크/일시 오류면 같은 키로 다시 시도하게 둔다
      if (err instanceof TimeRoomError && !err.retryable) topKeyRef.current = null;
      const msg =
        err instanceof TimeRoomError
          ? err.message
          : err instanceof Error
            ? err.message
            : "조회 실패";
      setError(msg);
      setConfirmation({ type: null, questKey: "", cost: 0, rank: 1 });
    } finally {
      setLoading(false);
      inFlightRef.current = false;
    }
  };

  const handleViewRank = (rank: number) => {
    if (ended) return;
    setConfirmation({
      type: "first",
      questKey: activeTab,
      cost: state.policy.topViewCost,
      rank,
    });
  };

  const insufficientFirst = state.myDrops < state.policy.topViewCost;

  const tabs = [
    { id: "OVERALL", label: "종합" },
    ...state.quests.map((q) => ({ id: q.key, label: q.title })),
  ];

  const getTabDisplayLabel = (tabId: string) => {
    const tab = tabs.find((t) => t.id === tabId);
    if (!tab) return "";
    const quest = state.quests.find((q) => q.key === tabId);
    const isLocked = quest?.locked ?? false;
    return isLocked ? "?" : tab.label;
  };

  // 1~3위 메달 색 (금·은·동)
  const MEDAL_CLASS: Record<number, string> = {
    1: "bg-gradient-to-b from-yellow-300 to-amber-500 text-amber-950 ring-amber-200",
    2: "bg-gradient-to-b from-slate-200 to-slate-400 text-slate-800 ring-slate-100",
    3: "bg-gradient-to-b from-orange-300 to-orange-600 text-orange-950 ring-orange-200",
  };

  const isActiveQuestLocked = activeTab !== "OVERALL" && (state.quests.find((q) => q.key === activeTab)?.locked ?? false);

  return (
    <>
      {error && (
        <div className={`${xmasNoticeOnDark} mb-4`}>
          {error}
          <button
            onClick={() => setError(null)}
            className="ml-2 underline hover:no-underline"
          >
            닫기
          </button>
        </div>
      )}

      {/* 탭: 가로 스크롤 영역은 세로도 잘리므로, 선택 탭의 테두리(ring)가 보이도록 위아래 여백을 둔다 */}
      <div ref={tabBarRef} className="scrollbar-hide -mx-1 flex items-center gap-2 overflow-x-auto px-1 pt-1.5 pb-3 mb-2">
        {tabs.map((tab) => {
          const quest = state.quests.find((q) => q.key === tab.id);
          const isLocked = quest?.locked ?? false;

          return (
            <button
              key={tab.id}
              data-tab={tab.id}
              onClick={() => setActiveTab(tab.id)}
              aria-label={isLocked ? "잠긴 퀘스트" : undefined}
              className={`h-9 shrink-0 rounded-full text-sm font-bold whitespace-nowrap transition ${isLocked ? "w-11" : "px-4"} ${
                activeTab === tab.id
                  ? "bg-red-600 text-white shadow-lg ring-2 ring-yellow-300"
                  : "bg-white/15 text-white ring-1 ring-white/30 hover:bg-white/25"
              }`}
            >
              {/* 아직 열리지 않은 퀘스트는 이름 대신 큰 물음표 하나 */}
              {isLocked ? <span className="text-lg font-black leading-none">?</span> : tab.label}
            </button>
          );
        })}
      </div>

      {!rankingList && !error && (
        <XmasLoading dark />
      )}
      {!rankingList && error && (
        <div className="text-center py-6">
          <button
            onClick={() => fetchRankingList(activeTab)}
            className={`px-5 py-2.5 text-sm ${xmasBtn.ghost}`}
          >
            다시 불러오기
          </button>
        </div>
      )}

      {/* 랭킹 리스트 */}
      {rankingList && (
        <div className="rounded-2xl bg-white p-4 space-y-4 shadow-2xl ring-2 ring-white/70">
          <div className="flex items-center justify-between text-sm font-bold text-green-800">
            <span>참여자 {rankingList.participants}명</span>
            {!ended && <span className="text-[11px] font-semibold text-gray-400">10초마다 갱신</span>}
          </div>

          {rankingList.entries.length === 0 ? (
            <div className={xmasNotice.empty}>아직 참여자가 없어요. 첫 번째 주인공이 되어 보세요!</div>
          ) : (
            <div className="space-y-2 overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-xs text-red-700 border-b-2 border-red-100">
                    <th className="text-left py-2 px-2 font-semibold w-12">순위</th>
                    <th className="text-left py-2 px-2 font-semibold flex-1">닉네임</th>
                    <th className="text-right py-2 px-2 font-semibold w-20">점수</th>
                  </tr>
                </thead>
                <tbody>
                  {rankingList.entries.map((entry) => (
                    <tr
                      key={entry.userId}
                      className={`border-b border-gray-100 ${
                        entry.me
                          ? "bg-yellow-50 ring-2 ring-inset ring-yellow-300"
                          : entry.rank <= 3
                            ? "bg-red-50/60"
                            : ""
                      }`}
                    >
                      <td className="py-3 px-2 text-center font-semibold">
                        {entry.rank <= 3 ? (
                          <span
                            className={`inline-flex h-7 w-7 items-center justify-center rounded-full text-sm font-black shadow ring-2 ${MEDAL_CLASS[entry.rank]}`}
                            aria-label={`${entry.rank}등`}
                          >
                            {entry.rank}
                          </span>
                        ) : (
                          entry.rank
                        )}
                      </td>
                      <td className="py-3 px-2 text-gray-900">
                        <span className={entry.rank <= 3 ? "font-bold" : undefined}>{entry.nickname}</span>
                        {entry.me && (
                          <span className="ml-1.5 rounded-full bg-red-600 px-1.5 py-0.5 text-[10px] font-bold text-white">나</span>
                        )}
                        {/* 덕담 탭: 보낸 상대 수 · 보내 준 사람 수 */}
                        {entry.sentCount != null && (
                          <div className="mt-0.5 text-[11px] font-semibold text-green-700">
                            보냄 {entry.sentCount}명 · 받음 {entry.receivedCount ?? 0}명
                          </div>
                        )}
                      </td>
                      <td className="py-3 px-2 text-right font-black tabular-nums text-red-700">
                        {entry.score !== null ? (
                          entry.score
                        ) : ended ? (
                          <span className="text-gray-400">—</span>
                        ) : (
                          <button
                            type="button"
                            onClick={() => handleViewRank(entry.rank)}
                            disabled={loading || isActiveQuestLocked}
                            aria-label={`${entry.rank}위 점수 잠금 해제`}
                            className="inline-flex h-8 w-8 items-center justify-center rounded-full bg-red-600 text-white shadow transition active:scale-95 disabled:bg-gray-300"
                          >
                            <IconLock className="h-4 w-4" />
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {!ended && (
          <div className="pt-2 space-y-1">
            {anyUnlockedRemainMs > 0 ? (
              <p className="rounded-full bg-green-50 py-1.5 text-xs text-green-700 text-center font-bold">
                공개 중 ·{" "}
                {remains
                  .map((r, i) => (r > 0 ? `${i + 1}위 ${Math.ceil(r / 1000)}초` : null))
                  .filter(Boolean)
                  .join(" · ")}{" "}
                남음
              </p>
            ) : (
              <p className="text-xs leading-relaxed text-gray-600 text-center">
                순위의 자물쇠를 누르면 💧{state.policy.topViewCost}로 그 순위의 점수를 1분간 볼 수 있어요. 랭킹은 실시간으로 변해요.
              </p>
            )}
          </div>
          )}
        </div>
      )}

      {/* 확인 모달 (종료 후에는 잠금 해제 자체가 없음) */}
      {!ended && confirmation.type && (
        <div className={xmasModal.overlay}>
          <div className={`${xmasModal.panel} xmas-pop`}>
            <h2 className={xmasModal.title}>
              {confirmation.rank}위 점수 잠금 해제
            </h2>

            <div className={xmasModal.body}>
              <p>
                물방울 <span className="font-semibold">{confirmation.cost}개</span>가 차감돼요.
              </p>
              <p className="text-gray-600">
                {confirmation.rank}위 점수를 1분 동안 볼 수 있어요. 해제할까요?
              </p>
            </div>

            <div className={xmasModal.actions}>
              <button
                onClick={() => setConfirmation({ type: null, questKey: "", cost: 0, rank: 1 })}
                disabled={loading}
                className={`flex-1 py-2.5 text-sm ${xmasBtn.ghost}`}
              >
                취소
              </button>
              <button
                onClick={handleConfirmViewFirst}
                disabled={loading || state.myDrops < confirmation.cost}
                className={`flex-1 py-2.5 text-sm ${xmasBtn.primary}`}
              >
                {state.myDrops < confirmation.cost ? "물방울 부족" : loading ? "진행 중..." : "확인"}
              </button>
            </div>
          </div>
        </div>
      )}

    </>
  );
}
