"use client";

import { useEffect, useState, useRef, useCallback } from "react";
import { IconLock } from "../christmas/XmasIcons";
import { XmasLoading } from "../christmas/ChristmasDecor";
import { xmasNotice } from "../christmas/theme";
import { useParams } from "next/navigation";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { useAuth } from "@/context/AuthContext";
import { StompClient } from "@/lib/websocket";
import { getToken } from "@/lib/auth";
import type { TerritoryState, TerritoryRankingEntry } from "@/lib/timeroom/api";
import { QuestHeader, QuestStatBar, QuestGuide, QuestResultCard, QuestActions } from "./common";

interface TerritoryCell {
  idx: number;
  ownerId: number | null;
  ownerNickname: string | null;
  lockedUntilMs: number | null;
}

const BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080/api";

function authHeaders(): HeadersInit {
  const token = getToken();
  const h: Record<string, string> = {
    "Content-Type": "application/json",
  };
  if (token) h["Authorization"] = `Bearer ${token}`;
  return h;
}

class HttpError extends Error {
  constructor(message: string, public readonly status: number) {
    super(message);
    this.name = "HttpError";
  }
}

const FETCH_TIMEOUT_MS = 8000;

async function handle<T>(res: Response): Promise<T> {
  if (!res.ok) {
    let msg = "요청에 실패했습니다.";
    try {
      const body = await res.json();
      if (body?.message) msg = body.message;
    } catch {
      /* ignore */
    }
    throw new HttpError(msg, res.status);
  }
  if (res.status === 204) return undefined as unknown as T;
  return res.json() as Promise<T>;
}

function getStableColor(ownerId: number | null): string {
  if (ownerId === null) return "#f8fafc"; // 빈 칸: 눈 색
  // 황금각(137.5°)으로 연속된 id 도 색이 확실히 갈라지게 한다. 흰 글씨가 읽히도록 명도 42%
  const hue = Math.round((ownerId * 137.508) % 360);
  const sat = 58 + (ownerId % 3) * 8;
  return `hsl(${hue}, ${sat}%, 42%)`;
}

function formatMs(ms: number): string {
  const totalSeconds = Math.floor(ms / 1000);
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  const tenths = Math.floor((ms % 1000) / 100);
  if (minutes > 0) {
    return `${minutes}:${String(seconds).padStart(2, "0")}.${tenths}`;
  }
  return `${seconds}.${tenths}초`;
}

export default function Territory({ onClose, onRanking }: QuestRunnerProps) {
  const params = useParams();
  const eventId = params.id as string;
  const { user } = useAuth();
  const userId = user?.id;
  const [state, setState] = useState<TerritoryState | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>("");
  const [claimingCell, setClaimingCell] = useState<number | null>(null);
  const [notice, setNotice] = useState<string>(""); // 짧은 비차단 안내(자동으로 사라짐)
  const noticeTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const claimInFlightRef = useRef(false); // 클로저가 낡아도 중복 탭을 막는 진행 중 가드
  const fetchAbortRef = useRef<AbortController | null>(null);
  const mountedRef = useRef(true);
  const [wsConnected, setWsConnected] = useState(false);
  const lastOkRef = useRef<number>(0); // 마지막으로 서버 응답을 받은 시각(폴링/푸시/점령)
  const [clockOffset, setClockOffset] = useState(0); // server time - client time
  const [, setTick] = useState(0); // 250ms마다 다시 그려서 누적 시간/잠금 카운트다운을 부드럽게 갱신
  const stompClientRef = useRef<StompClient | null>(null);
  const pollIntervalRef = useRef<ReturnType<typeof setInterval> | null>(null);
  const visibilityHandlerRef = useRef<(() => void) | null>(null);
  const tickerRef = useRef<ReturnType<typeof setInterval> | null>(null);
  const shownMsRef = useRef<Map<number, { ms: number; at: number }>>(new Map()); // 사용자별 마지막 표시값(뒤로 튀지 않게)
  const lastFetchInFlightRef = useRef(false);

  const showNotice = useCallback((msg: string) => {
    setNotice(msg);
    if (noticeTimerRef.current) clearTimeout(noticeTimerRef.current);
    noticeTimerRef.current = setTimeout(() => setNotice(""), 3000);
  }, []);

  // Fetch territory state
  const fetchTerritory = useCallback(async () => {
    if (lastFetchInFlightRef.current) return; // Skip if previous fetch still in flight
    lastFetchInFlightRef.current = true;
    // 응답이 멎은 요청 하나가 폴링 전체를 막지 않도록 타임아웃을 둔다
    const controller = new AbortController();
    fetchAbortRef.current = controller;
    const timeoutId = setTimeout(() => controller.abort(), FETCH_TIMEOUT_MS);
    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/territory`, {
        cache: "no-store",
        headers: authHeaders(),
        signal: controller.signal,
      });
      const data = await handle<TerritoryState>(res);
      if (!mountedRef.current) return;

      // Update clock offset for countdown accuracy
      setClockOffset(data.serverNowMs - Date.now());

      setState((prev) => {
        // Ignore if older snapshot
        if (prev && data.serverNowMs < prev.serverNowMs) return prev;
        return data;
      });
      lastOkRef.current = Date.now();
      setError("");
    } catch (err) {
      if (!mountedRef.current) return;
      if (err instanceof DOMException && err.name === "AbortError") {
        setError("서버 응답이 늦어지고 있어요. 다시 시도 중이에요.");
      } else {
        setError(err instanceof Error ? err.message : "데이터를 불러올 수 없습니다.");
      }
    } finally {
      clearTimeout(timeoutId);
      if (fetchAbortRef.current === controller) fetchAbortRef.current = null;
      lastFetchInFlightRef.current = false;
    }
  }, [eventId]);

  // Claim a cell
  const handleClaimCell = useCallback(
    async (cellIdx: number, trusted: boolean) => {
      if (!state || !userId) return;
      if (claimInFlightRef.current) return; // Prevent double submit (ref: deps 에 안 넣어도 항상 최신)

      const cell = state.cells[cellIdx];
      if (cell?.ownerId === userId) return; // Don't allow tapping own cell

      const now = Date.now() + clockOffset;
      if (state.myCooldownUntilMs !== null && state.myCooldownUntilMs > now) {
        return; // User is on cooldown
      }
      if (now >= state.endAtMs) return; // Event ended

      claimInFlightRef.current = true;
      setClaimingCell(cellIdx);
      try {
        const res = await fetch(`${BASE_URL}/time-room/${eventId}/territory/claim`, {
          method: "POST",
          headers: authHeaders(),
          body: JSON.stringify({ cell: cellIdx, trusted }),
        });
        if (res.status === 403) {
          const body = await res.json().catch(() => ({}));
          const msg = body?.message || "지금은 점령할 수 없습니다.";
          setError(msg);
          return;
        }
        const data = await handle<TerritoryState>(res);
        setClockOffset(data.serverNowMs - Date.now());
        setState(data);
        setError("");
      } catch (err) {
        if (err instanceof HttpError && err.status === 409) {
          // 409 = 내 화면의 보드가 낡았다는 뜻. 최신 보드를 다시 받아온다.
          showNotice("다른 사람이 먼저 차지했어요. 판을 새로 불러왔어요.");
          fetchTerritory();
        } else {
          setError(err instanceof Error ? err.message : "칸 차지에 실패했습니다.");
          fetchTerritory();
        }
      } finally {
        claimInFlightRef.current = false;
        if (mountedRef.current) setClaimingCell(null);
      }
    },
    [state, userId, eventId, clockOffset, fetchTerritory, showNotice]
  );

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      if (noticeTimerRef.current) clearTimeout(noticeTimerRef.current);
      fetchAbortRef.current?.abort();
    };
  }, []);

  // Setup WebSocket
  useEffect(() => {
    const client = new StompClient();
    stompClientRef.current = client;
    client.connect();

    const destination = `/topic/time-room/${eventId}/territory`;
    client.subscribe(destination, (body) => {
      try {
        const wsData = JSON.parse(body) as {
          serverNowMs: number;
          endAtMs: number;
          cells: TerritoryCell[];
          rankingAsOfMs?: number;
          ranking?: TerritoryRankingEntry[];
        };
        setClockOffset(wsData.serverNowMs - Date.now());
        setWsConnected(true);
        setState((prev) => {
          // 푸시에는 개인 필드가 없으므로 첫 개인 응답(폴링) 전에는 반영하지 않는다
          if (!prev) return prev;
          if (wsData.serverNowMs < prev.serverNowMs) return prev;
          // 푸시가 실제로 싣는 필드(serverNowMs, endAtMs, cells)만 받는다. 나머지 개인 필드는 직전 값 유지.
          // 내 누적 시간 기준값(myHoldMs)은 기준 시각(serverNowMs)과 짝이므로, 시각을 옮길 때 같이 옮겨
          // 새 시각 + 옛 누적값 조합(화면이 튐)이 생기지 않게 한다.
          const prevMyCells = prev.cells.filter((c) => c.ownerId === userId).length;
          const prevAt = Math.min(prev.serverNowMs, prev.endAtMs);
          const newAt = Math.min(wsData.serverNowMs, prev.endAtMs);
          const advancedHoldMs = prev.myHoldMs + prevMyCells * Math.max(0, newAt - prevAt);
          const newState: TerritoryState = {
            ...prev,
            serverNowMs: wsData.serverNowMs,
            endAtMs: wsData.endAtMs,
            cells: wsData.cells,
            myHoldMs: advancedHoldMs,
            myCellCount: wsData.cells.filter((c) => c.ownerId === userId).length,
          };
          return newState;
        });
      } catch {
        /* ignore parse error */
      }
    });

    // Poll connection status every 2s
    const connectionCheckInterval = setInterval(() => {
      setWsConnected(client.isConnected());
    }, 2000);

    return () => {
      clearInterval(connectionCheckInterval);
      client.disconnect();
      stompClientRef.current = null;
    };
  }, [eventId, userId]);

  // 250ms ticker: 상태를 바꾸지 않고 다시 그리기만 한다(값은 렌더 시점에 계산)
  useEffect(() => {
    tickerRef.current = setInterval(() => setTick((t) => (t + 1) % 1_000_000), 250);
    return () => {
      if (tickerRef.current) clearInterval(tickerRef.current);
    };
  }, []);

  // Polling fallback + visibility handler
  useEffect(() => {
    const poll = async () => {
      await fetchTerritory();
    };

    // Initial fetch
    fetchTerritory().then(() => setLoading(false));

    // Poll every 2s (don't overlap fetches)
    pollIntervalRef.current = setInterval(poll, 2000);

    // On visibility change
    visibilityHandlerRef.current = () => {
      if (document.visibilityState === "visible") {
        poll();
      }
    };
    document.addEventListener("visibilitychange", visibilityHandlerRef.current);

    return () => {
      if (pollIntervalRef.current) clearInterval(pollIntervalRef.current);
      if (visibilityHandlerRef.current) {
        document.removeEventListener("visibilitychange", visibilityHandlerRef.current);
      }
    };
  }, [fetchTerritory]);

  if (!state) {
    // 첫 조회가 실패했으면 스피너 대신 오류와 다시 시도 버튼을 보여준다
    if (!loading && error) {
      return (
        <div className="flex flex-col items-center gap-3 py-8">
          <div className={`w-full max-w-sm ${xmasNotice.error}`}>{error}</div>
          <button
            type="button"
            onClick={() => {
              setLoading(true);
              setError("");
              fetchTerritory().finally(() => {
                if (mountedRef.current) setLoading(false);
              });
            }}
            className="rounded-xl bg-green-700 px-5 py-2.5 text-sm font-bold text-white active:scale-[0.98]"
          >
            다시 시도
          </button>
          <button type="button" onClick={onClose} className="text-sm text-gray-600 underline">
            돌아가기
          </button>
        </div>
      );
    }
    return <XmasLoading />;
  }

  const now = Date.now() + clockOffset;
  const timeLeft = Math.max(0, state.endAtMs - now);
  const timeLeftMinutes = Math.floor(timeLeft / 60000);
  const timeLeftSeconds = Math.floor((timeLeft % 60000) / 1000);
  const eventEnded = now >= state.endAtMs;
  const live = wsConnected || Date.now() - lastOkRef.current < 6000; // 폴링이 주 채널이라 최근 응답이 있으면 실시간으로 본다

  // 누적 시간 보간: 기준값(해당 시점의 누적 ms) + 보유 칸 수 × 경과 ms (이벤트 종료 시각에서 멈춤)
  const accrualNow = Math.min(now, state.endAtMs);
  const smooth = (uid: number, ms: number): number => {
    const prevShown = shownMsRef.current.get(uid);
    // 새 스냅샷 때문에 값이 살짝 뒤로 가면, 최대 1초 동안은 이전 표시값을 유지한다
    const shown = prevShown && ms < prevShown.ms && Date.now() - prevShown.at < 1000 ? prevShown.ms : ms;
    shownMsRef.current.set(uid, { ms: shown, at: shown === ms ? Date.now() : prevShown!.at });
    return shown;
  };
  const myCells = state.cells.filter((c) => c.ownerId === userId).length;
  const myHoldNow = userId
    ? smooth(userId, state.myHoldMs + myCells * Math.max(0, accrualNow - state.serverNowMs))
    : 0;

  return (
    <div className="flex flex-col items-center py-4">
      <QuestHeader title="시간 조각 점령전" goal="칸을 오래 차지할수록 점수가 올라가요" />

      <QuestStatBar
        items={[
          { label: eventEnded ? "상태" : "남은 시간", value: eventEnded
              ? "종료"
              : timeLeftMinutes >= 60
                ? `${Math.floor(timeLeftMinutes / 60)}:${String(timeLeftMinutes % 60).padStart(2, "0")}:${String(timeLeftSeconds).padStart(2, "0")}`
                : `${timeLeftMinutes}:${String(timeLeftSeconds).padStart(2, "0")}`, tone: eventEnded ? "warn" : "default" },
          { label: "예상 점수", value: state.myScore ?? 0, tone: "accent", testId: "territory-my-score" },
          { label: "나의 칸", value: `${myCells}/${state.maxCells}` },
          { label: "누적 시간", value: formatMs(myHoldNow), testId: "territory-my-hold" },
        ]}
      />

      <div className="w-full max-w-sm mb-2 flex items-center justify-end gap-2">
        <div className={`w-2 h-2 rounded-full ${live ? "bg-green-500" : "bg-orange-500"}`} title={live ? "실시간 갱신 중" : "연결 확인 중..."} />
        <span className="text-xs font-semibold text-gray-500">{live ? "실시간" : "연결 확인 중"}</span>
        {/* 지금 접속 중인 인원 (보드 폴링 2초마다 갱신) */}
        {state.onlineCount != null && (
          <span className="text-xs font-bold text-green-700 tabular-nums" data-testid="territory-online" title="지금 접속 중">
            {state.onlineCount}명
          </span>
        )}
      </div>

      {error && (
        <div className={`w-full max-w-sm mb-3 ${xmasNotice.error}`}>{error}</div>
      )}
      {notice && (
        <div className={`w-full max-w-sm mb-3 ${xmasNotice.success}`} role="status">{notice}</div>
      )}

      {/* 쿨다운 막대 */}
      <div className="w-full max-w-sm mb-3 h-2 rounded-full bg-red-100 overflow-hidden" aria-hidden>
        <div
          className="h-full rounded-full bg-red-500"
          style={{
            width:
              state.myCooldownUntilMs !== null && state.myCooldownUntilMs > now
                ? `${Math.min(100, ((state.myCooldownUntilMs - now) / (state.cooldownSeconds * 1000)) * 100)}%`
                : "0%",
          }}
        />
      </div>

      {/* 5x5 Grid */}
      <div className="w-full max-w-sm mb-5">
          <div
            className="w-full aspect-square bg-green-800 rounded-2xl p-2 gap-1.5 grid grid-cols-5 grid-rows-5 shadow-inner"
            style={{
              gridTemplateColumns: "repeat(5, minmax(0, 1fr))",
              gridTemplateRows: "repeat(5, minmax(0, 1fr))",
            }}
            data-testid="territory-grid"
          >
            {state.cells.map((cell) => {
              const isMine = cell.ownerId === userId;
              const isLocked = cell.lockedUntilMs !== null && cell.lockedUntilMs > now;
              const lockTimeLeft = isLocked ? Math.max(0, cell.lockedUntilMs! - now) : 0;
              const isClaimingThis = claimingCell === cell.idx;
              const userOnCooldown =
                state.myCooldownUntilMs !== null && state.myCooldownUntilMs > now;

              return (
                <button
                  key={cell.idx}
                  onClick={(e) => handleClaimCell(cell.idx, e.nativeEvent?.isTrusted === true)}
                  disabled={
                    isClaimingThis ||
                    eventEnded ||
                    isLocked ||
                    userOnCooldown
                  }
                  data-testid={`territory-cell-${cell.idx}`}
                  className={`relative w-full h-full rounded-lg min-w-0 min-h-0 overflow-hidden ${
                    isMine ? "ring-[3px] ring-offset-1 ring-white outline outline-2 outline-yellow-300" : ""
                  } ${isClaimingThis ? "opacity-50 cursor-wait" : ""} ${
                    eventEnded || isLocked || userOnCooldown
                      ? "cursor-not-allowed"
                      : "hover:brightness-110 active:brightness-95"
                  }`}
                  style={{
                    backgroundColor: getStableColor(cell.ownerId),
                    color: cell.ownerId ? "#ffffff" : "#6b7280",
                    touchAction: "manipulation",
                    userSelect: "none",
                  }}
                >
                  {/* 잠금 표시: 칸 크기에 영향이 없도록 전부 absolute */}
                  {isLocked && (
                    <span className="absolute top-0.5 right-0.5 pointer-events-none" title="잠금">
                      <IconLock className="h-2.5 w-2.5" />
                    </span>
                  )}
                  <div className="absolute inset-0 flex items-center justify-center px-0.5 pointer-events-none">
                    {cell.ownerNickname ? (
                      <span
                        className="block w-full text-center font-semibold truncate"
                        style={{ fontSize: "clamp(9px, 2.6vw, 13px)", lineHeight: 1.15 }}
                      >
                        {cell.ownerNickname}
                      </span>
                    ) : (
                      <span className="text-gray-300 text-xs">•</span>
                    )}
                  </div>
                  {isLocked && (
                    <span
                      className="absolute bottom-0.5 left-0 right-0 text-center text-[10px] leading-none opacity-90 pointer-events-none"
                      style={{ fontVariantNumeric: "tabular-nums" }}
                    >
                      {Math.ceil(lockTimeLeft / 1000)}초
                    </span>
                  )}
                </button>
              );
            })}
          </div>
      </div>

      {eventEnded && (
        <QuestResultCard
          score={state.myScore ?? 0}
          scoreLabel={state.scoreFinal ? "최종 점수" : "현재 점수"}
          detail={<>내 누적 시간 {formatMs(myHoldNow)} · 점령 {myCells}칸</>}
        />
      )}

      <QuestActions onClose={onClose} onRanking={onRanking} />

      <QuestGuide
        lines={[
          `칸을 차지하면 ${state.lockSeconds}초간 잠기고, 다음 칸까지 ${state.cooldownSeconds}초 쿨다운이 있어요.`,
          `최대 ${state.maxCells}칸까지 차지할 수 있어요.`,
          "오래 차지할수록 점수가 올라가요. 점수는 이벤트 종료 시각까지 누적되고 순위는 실시간으로 변해요.",
          state.scoreFinal
            ? "순위가 확정됐어요."
            : "예상 점수는 실시간이에요. 현재 1위는 999점이고, 이벤트가 끝나 순위가 확정되면 1위가 1000점이 돼요.",
          "종합 랭킹에서 모든 순위를 볼 수 있고, 1~3위 점수는 물방울로 확인할 수 있어요.",
        ]}
      />
    </div>
  );
}
