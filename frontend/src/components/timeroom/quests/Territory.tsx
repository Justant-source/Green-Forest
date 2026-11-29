"use client";

import { useEffect, useState, useRef, useCallback } from "react";
import { useParams, useRouter } from "next/navigation";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { useAuth } from "@/context/AuthContext";
import { StompClient } from "@/lib/websocket";
import { getToken } from "@/lib/auth";
import type { TerritoryState, TerritoryRankingEntry } from "@/lib/timeroom/api";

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

async function handle<T>(res: Response): Promise<T> {
  if (!res.ok) {
    let msg = "요청에 실패했습니다.";
    try {
      const body = await res.json();
      if (body?.message) msg = body.message;
    } catch {
      /* ignore */
    }
    throw new Error(msg);
  }
  if (res.status === 204) return undefined as unknown as T;
  return res.json() as Promise<T>;
}

function getStableColor(ownerId: number | null): string {
  if (ownerId === null) return "#f3f4f6"; // gray-100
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

export default function Territory({ onClose }: QuestRunnerProps) {
  const params = useParams();
  const router = useRouter();
  const eventId = params.id as string;
  const { user } = useAuth();
  const userId = user?.id;
  const [state, setState] = useState<TerritoryState | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>("");
  const [claimingCell, setClaimingCell] = useState<number | null>(null);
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

  // Fetch territory state
  const fetchTerritory = useCallback(async () => {
    if (lastFetchInFlightRef.current) return; // Skip if previous fetch still in flight
    lastFetchInFlightRef.current = true;
    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/territory`, {
        cache: "no-store",
        headers: authHeaders(),
      });
      const data = await handle<TerritoryState>(res);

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
      setError(err instanceof Error ? err.message : "데이터를 불러올 수 없습니다.");
    } finally {
      lastFetchInFlightRef.current = false;
    }
  }, [eventId]);

  // Claim a cell
  const handleClaimCell = useCallback(
    async (cellIdx: number) => {
      if (!state || !userId) return;
      if (claimingCell !== null) return; // Prevent double submit

      const cell = state.cells[cellIdx];
      if (cell?.ownerId === userId) return; // Don't allow tapping own cell

      const now = Date.now() + clockOffset;
      if (state.myCooldownUntilMs !== null && state.myCooldownUntilMs > now) {
        return; // User is on cooldown
      }
      if (now >= state.endAtMs) return; // Event ended

      setClaimingCell(cellIdx);
      try {
        const res = await fetch(`${BASE_URL}/time-room/${eventId}/territory/claim`, {
          method: "POST",
          headers: authHeaders(),
          body: JSON.stringify({ cell: cellIdx }),
        });
        if (res.status === 403) {
          const body = await res.json().catch(() => ({}));
          const msg = body?.message || "15:00까지 점령이 불가능합니다.";
          setError(msg);
          return;
        }
        const data = await handle<TerritoryState>(res);
        setClockOffset(data.serverNowMs - Date.now());
        setState(data);
        setError("");
      } catch (err) {
        setError(err instanceof Error ? err.message : "칸 차지에 실패했습니다.");
      } finally {
        setClaimingCell(null);
      }
    },
    [state, userId, eventId, clockOffset]
  );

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
          if (prev && wsData.serverNowMs < prev.serverNowMs) return prev;
          // Merge with personal fields from last state
          const newState = {
            ...prev,
            ...wsData,
            myCellCount: prev?.myCellCount ?? 0,
            myHoldMs: prev?.myHoldMs ?? 0,
            myCooldownUntilMs: prev?.myCooldownUntilMs ?? null,
            myScore: prev?.myScore ?? null,
            scoreFinal: prev?.scoreFinal ?? false,
            lockSeconds: prev?.lockSeconds ?? 10,
            cooldownSeconds: prev?.cooldownSeconds ?? 3,
            maxCells: prev?.maxCells ?? 4,
          } as TerritoryState;
          // Derive myCellCount from cells
          newState.myCellCount = newState.cells.filter((c) => c.ownerId === userId).length;
          // 내 누적 시간 기준값은 직전 개인 응답의 값을 유지(푸시에는 개인 필드가 없음)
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

  if (loading || !state) {
    return (
      <div className="p-6 text-center">
        <div className="text-gray-500">로딩 중...</div>
      </div>
    );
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
    <div className="p-4 max-w-full mx-auto">
      {/* Header */}
      <div className="mb-4 flex items-center justify-between">
        <div className="flex-1">
          <h2 className="text-lg font-bold text-gray-900">시간 조각 점령전</h2>
          <div className="text-sm text-gray-600 mt-1">
            {!eventEnded ? (
              `남은 시간: ${timeLeftMinutes}:${String(timeLeftSeconds).padStart(2, "0")}`
            ) : (
              <span className="text-red-600 font-semibold">종료됨</span>
            )}
          </div>
        </div>
        <div className="flex items-center gap-2">
          <div
            className={`w-2 h-2 rounded-full ${live ? "bg-green-500" : "bg-orange-500"}`}
            title={live ? "실시간 갱신 중" : "연결 확인 중..."}
          />
          <span className="text-xs text-gray-500">{live ? "실시간" : "연결 확인 중"}</span>
        </div>
      </div>

      {/* Error message */}
      {error && (
        <div className="mb-4 p-3 bg-red-50 border border-red-200 text-red-600 text-sm rounded">
          {error}
        </div>
      )}

      {/* Stats */}
      <div className="mb-4 grid grid-cols-2 gap-3">
        <div className="bg-blue-50 border border-blue-200 rounded-lg p-3 text-center">
          <div className="text-xs text-gray-600">나의 칸</div>
          <div className="text-xl font-bold text-blue-600">
            {myCells}/{state.maxCells}
          </div>
        </div>
        <div className="bg-purple-50 border border-purple-200 rounded-lg p-3 text-center">
          <div className="text-xs text-gray-600">누적 시간</div>
          <div
            className="text-xl font-bold text-purple-600"
            style={{ fontVariantNumeric: "tabular-nums", minWidth: "5rem" }}
            data-testid="territory-my-hold"
          >
            {formatMs(myHoldNow)}
          </div>
        </div>
      </div>

      {/* 쿨다운 막대 */}
      <div className="mb-3 h-1.5 rounded bg-gray-200 overflow-hidden" aria-hidden>
        <div
          className="h-full bg-blue-500"
          style={{
            width:
              state.myCooldownUntilMs !== null && state.myCooldownUntilMs > now
                ? `${Math.min(100, ((state.myCooldownUntilMs - now) / (state.cooldownSeconds * 1000)) * 100)}%`
                : "0%",
          }}
        />
      </div>

      {/* Main content: Grid + Info Panel (responsive layout) */}
      <div className="mb-4 flex flex-col sm:flex-row gap-4">
        {/* 5x5 Grid */}
        <div className="flex-1 min-w-0 w-full sm:max-w-[520px]">
          <div
            className="w-full aspect-square bg-gray-100 rounded-lg p-2 gap-2 grid grid-cols-5 grid-rows-5"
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
                  onClick={() => handleClaimCell(cell.idx)}
                  disabled={
                    isClaimingThis ||
                    eventEnded ||
                    isLocked ||
                    userOnCooldown
                  }
                  data-testid={`territory-cell-${cell.idx}`}
                  className={`relative w-full h-full rounded-lg min-w-0 min-h-0 overflow-hidden ${
                    isMine ? "ring-[3px] ring-offset-1 ring-white outline outline-2 outline-blue-500" : ""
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
                    <span className="absolute top-0.5 right-0.5 text-[10px] leading-none pointer-events-none" title="잠금">
                      🔒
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

        {/* Info Panel (responsive) */}
        <div
          className="w-full sm:w-64 flex-shrink-0 max-h-96 sm:max-h-none overflow-y-auto"
        >
          <div className="bg-blue-50 border border-blue-200 rounded-lg p-4 space-y-3">
            <h3 className="text-sm font-semibold text-gray-800">📍 내 정보</h3>

            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <span className="text-xs text-gray-600">내 점령 칸 수</span>
                <span className="text-sm font-bold text-blue-600">{myCells}/{state.maxCells}</span>
              </div>
              <div className="flex items-center justify-between">
                <span className="text-xs text-gray-600">내 누적 시간</span>
                <span
                  className="text-sm font-bold text-blue-600"
                  style={{ fontVariantNumeric: "tabular-nums" }}
                  data-testid="territory-my-hold"
                >
                  {formatMs(myHoldNow)}
                </span>
              </div>
              <div className="flex items-center justify-between">
                <span className="text-xs text-gray-600">예상 점수</span>
                <span
                  className="text-lg font-extrabold text-indigo-600"
                  style={{ fontVariantNumeric: "tabular-nums" }}
                  data-testid="territory-my-score"
                >
                  {state.myScore ?? 0}
                </span>
              </div>
              <p className="text-[11px] text-gray-500 leading-snug">
                {state.scoreFinal
                  ? "순위가 확정됐어요."
                  : "실시간 점수예요. 현재 1위는 999점이고, 이벤트가 끝나 순위가 확정되면 1위가 1000점이 돼요."}
              </p>
            </div>

            <hr className="border-blue-200" />

            <div className="text-xs text-gray-700 leading-relaxed">
              <p className="font-semibold mb-2">⭐ 랭킹을 확인해보세요</p>
              <p className="text-gray-600 mb-3">
                종합 랭킹 화면에서 모든 순위를 볼 수 있고 1~3위 점수는 물방울로 확인할 수 있어요
              </p>
            </div>

            <button
              onClick={() => {
                router.push(`/time-room/${eventId}?view=ranking`);
              }}
              className="w-full bg-blue-500 hover:bg-blue-600 text-white text-sm font-semibold py-2 px-3 rounded-lg transition"
            >
              랭킹 보러 가기 →
            </button>
          </div>
        </div>
      </div>

      {/* Rules box */}
      <div className="mb-4 bg-gray-50 border border-gray-200 rounded-lg p-3 space-y-2">
        <div className="text-xs font-semibold text-gray-700">📋 규칙</div>
        <ul className="text-xs text-gray-600 space-y-1 list-disc list-inside">
          <li>칸을 차지하면 {state.lockSeconds}초간 잠금</li>
          <li>다음 칸까지 {state.cooldownSeconds}초 쿨다운</li>
          <li>최대 {state.maxCells}칸 차지 가능</li>
          <li>오래 차지할수록 점수가 올라가요</li>
        </ul>
      </div>

      {/* Info notice */}
      <div className="mb-4 p-3 bg-blue-50 border border-blue-200 rounded-lg">
        <p className="text-xs text-blue-700 leading-relaxed">
          칸을 오래 차지할수록 점수가 올라가요. 점수는 이벤트 종료 시각까지 누적되고, 순위는 실시간으로 변합니다.
        </p>
      </div>

      {/* Close button */}
      <button
        onClick={onClose}
        className={`w-full py-2 px-4 rounded-lg font-semibold transition ${
          eventEnded
            ? "bg-gray-500 hover:bg-gray-600 text-white"
            : "bg-gray-200 hover:bg-gray-300 text-gray-700"
        }`}
      >
        {eventEnded ? "나가기" : "허브로 돌아가기"}
      </button>
    </div>
  );
}
