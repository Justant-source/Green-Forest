import { getToken, logout } from "@/lib/auth";
import { BASE_URL, authHeaders } from "@/lib/events/api";

export interface TimeRoomPolicy {
  retryCost: number;
  topViewCost: number;
}

export interface TimeRoomQuest {
  key: string;
  title: string;
  description: string;
  type: "MINIGAME" | "ACTIVITY";
  retryable: boolean;
  myBest: number | null;
  attempts: number;
  nextAttemptCost: number;
  locked?: boolean;
  openAtMs?: number;
}

export interface TimeRoomState {
  eventId: number;
  status: "ACTIVE" | "ENDED" | "SCORED";
  startAt: string;
  endAt: string;
  serverNow: string;
  myDrops: number;
  policy: TimeRoomPolicy;
  myTotal: number;
  entered: boolean;
  quests: TimeRoomQuest[];
}

export interface QuestAttempt {
  attemptId: number;
  questKey: string;
  attemptNo: number;
  cost: number;
  myDrops: number;
  startedAt: string;
  payload: Record<string, unknown>;
}

export interface QuestSubmitResponse {
  score: number;
  best: number;
  improved: boolean;
}

export interface TimeRoomRankingEntry {
  rank: number;
  userId: number;
  nickname: string;
  score: number | null;
  me: boolean;
  /** 덕담(GOOD_WORDS) 탭만: 덕담을 보낸 상대 수 */
  sentCount?: number | null;
  /** 덕담(GOOD_WORDS) 탭만: 덕담을 보내 준 사람 수 */
  receivedCount?: number | null;
}

export interface TimeRoomRankingList {
  questKey: string;
  locked: boolean;
  participants: number;
  entries: TimeRoomRankingEntry[];
  serverNowMs?: number | null;
  /** 순위(1~3) → 잠금 해제 만료 epoch ms. 해제된 순위만 포함 */
  unlockedUntilMsByRank?: Record<string, number> | null;
}

export interface RankingTopResponse {
  questKey: string;
  top: { rank: number; nickname: string; score: number }[];
  cost: number;
  myDrops: number;
  viewedAt: string;
}

export interface TimeRoomEntryResponse {
  entered: boolean;
  enteredAt: string;
}

export class TimeRoomError extends Error {
  constructor(
    message: string,
    public readonly retryable: boolean,
    public readonly statusCode?: number
  ) {
    super(message);
    this.name = "TimeRoomError";
  }
}

/** 사용자 의도(유료 요청 한 건)당 하나씩 만드는 Idempotency-Key. 성공/확정 실패 후에만 갱신한다. */
export function newIdempotencyKey(): string {
  try {
    if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
      return crypto.randomUUID();
    }
  } catch {
    /* fall through */
  }
  return `k-${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}-${Math.random().toString(36).slice(2)}`;
}

let unauthorizedHandled = false;

function handleUnauthorized(): void {
  if (typeof window === "undefined" || unauthorizedHandled) return;
  // 토큰이 있었던 경우에만(만료/무효) 로그아웃 처리. src/lib/api.ts 의 handleUnauthorized 와 동일 흐름.
  if (!getToken()) return;
  unauthorizedHandled = true;
  logout();
  const here = window.location.pathname + window.location.search;
  window.location.href = `/login?redirect=${encodeURIComponent(here)}`;
}

async function handle<T>(res: Response): Promise<T> {
  if (res.status === 401) handleUnauthorized();
  if (!res.ok) {
    let msg = "요청에 실패했습니다.";
    try {
      const body = await res.json();
      if (body?.message) msg = body.message;
    } catch {
      /* ignore */
    }
    const retryable = res.status !== 401 && (res.status === 429 || res.status === 503);
    throw new TimeRoomError(msg, retryable, res.status);
  }
  if (res.status === 204) return undefined as unknown as T;
  return res.json() as Promise<T>;
}

interface FetchWithRetryOptions {
  maxRetries?: number;
  backoffMs?: number;
  idempotencyKey?: string;
  /** 서버가 본질적으로 멱등인 POST(enter/begin 등). 키 없이도 재시도 허용. */
  idempotent?: boolean;
}

/**
 * 중복 클릭 방지 및 지수 백오프 재시도를 포함한 fetch 래퍼.
 * 429/503/네트워크 오류 시 최대 maxRetries번 재시도.
 */
async function fetchWithRetry<T>(
  url: string,
  init: RequestInit,
  options: FetchWithRetryOptions = {}
): Promise<T> {
  const { maxRetries: requestedRetries = 2, backoffMs = 500, idempotencyKey, idempotent = false } = options;

  // 멱등 키 없는 비멱등 POST/PUT/PATCH/DELETE 는 자동 재시도하지 않는다(응답 유실 시 이중 처리 방지).
  const method = (init.method || "GET").toUpperCase();
  const safeToRetry = method === "GET" || method === "HEAD" || idempotent || !!idempotencyKey;
  const maxRetries = safeToRetry ? requestedRetries : 0;

  const headers = new Headers(init.headers);
  if (idempotencyKey) {
    headers.set("Idempotency-Key", idempotencyKey);
  }

  let lastError: Error | TimeRoomError | undefined;

  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    try {
      const res = await fetch(url, { ...init, headers });
      return await handle<T>(res);
    } catch (err) {
      lastError = err instanceof Error ? err : new Error(String(err));

      // 재시도 불가능한 오류는 즉시 throw
      if (err instanceof TimeRoomError && !err.retryable) {
        throw err;
      }

      // 마지막 시도가 아니면 지수 백오프 대기
      if (attempt < maxRetries) {
        const delayMs = backoffMs * Math.pow(2, attempt);
        await new Promise((resolve) => setTimeout(resolve, delayMs));
      }
    }
  }

  // 모든 재시도 실패: TimeRoomError로 throw하되 retryable=true (수동 재시도 가능)
  if (lastError instanceof TimeRoomError) {
    throw new TimeRoomError(lastError.message, true, lastError.statusCode);
  }
  throw new TimeRoomError(lastError?.message ?? "네트워크 오류", true);
}

/** enter는 멱등 (최초 진입 시 called, 실패 시 다음 진입에 재시도). */
export async function timeRoomEnter(eventId: number): Promise<TimeRoomEntryResponse> {
  return fetchWithRetry<TimeRoomEntryResponse>(
    `${BASE_URL}/time-room/${eventId}/enter`,
    {
      method: "POST",
      headers: authHeaders(),
    },
    { maxRetries: 2, idempotent: true }
  );
}

export async function timeRoomState(eventId: number): Promise<TimeRoomState> {
  return fetchWithRetry<TimeRoomState>(
    `${BASE_URL}/time-room/${eventId}/state`,
    {
      headers: authHeaders(),
    },
    { maxRetries: 1 }
  );
}

/**
 * startAttempt는 Idempotency-Key 필수 (같은 key 재사용 가능).
 * 호출부는 사용자 의도 한 건당 키를 하나 만들어 자동/수동 재시도에 같은 값을 넘기고, 성공/확정 실패 후에만 갱신한다.
 */
export async function timeRoomStartAttempt(
  eventId: number,
  questKey: string,
  idempotencyKey?: string
): Promise<QuestAttempt> {
  const key = idempotencyKey || newIdempotencyKey();
  return fetchWithRetry<QuestAttempt>(
    `${BASE_URL}/time-room/${eventId}/quests/${questKey}/attempts`,
    {
      method: "POST",
      headers: authHeaders(),
    },
    { maxRetries: 2, idempotencyKey: key }
  );
}

/** 게임 시작 시점 기록(멱등). 이후 서버는 이 시각부터 경과시간을 잰다. 준비 화면 대기 시간은 제외된다. */
export async function timeRoomBeginAttempt(eventId: number, questKey: string, attemptId: number): Promise<{ begunAtMs: number }> {
  return fetchWithRetry<{ begunAtMs: number }>(
    `${BASE_URL}/time-room/${eventId}/quests/${questKey}/attempts/${attemptId}/begin`,
    {
      method: "POST",
      headers: authHeaders(),
    },
    { maxRetries: 2, idempotent: true }
  );
}

export async function timeRoomSubmit(
  eventId: number,
  questKey: string,
  attemptId: number,
  submission: Record<string, unknown>
): Promise<QuestSubmitResponse> {
  return fetchWithRetry<QuestSubmitResponse>(
    `${BASE_URL}/time-room/${eventId}/quests/${questKey}/attempts/${attemptId}/submit`,
    {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ submission }),
    },
    { maxRetries: 0 } // 서버가 Idempotency-Key 를 읽지 않음: 자동 재시도 금지(이중 제출 방지)
  );
}

export async function timeRoomRanking(
  eventId: number,
  questKey: string
): Promise<TimeRoomRankingList> {
  return fetchWithRetry<TimeRoomRankingList>(
    `${BASE_URL}/time-room/${eventId}/ranking?questKey=${questKey}`,
    {
      headers: authHeaders(),
    },
    { maxRetries: 1 }
  );
}

export async function timeRoomRankingTop(
  eventId: number,
  questKey: string,
  rank: number,
  idempotencyKey?: string
): Promise<RankingTopResponse> {
  const key = idempotencyKey || newIdempotencyKey();
  return fetchWithRetry<RankingTopResponse>(
    `${BASE_URL}/time-room/${eventId}/ranking/top`,
    {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ questKey, rank }),
    },
    { maxRetries: 2, idempotencyKey: key }
  );
}

export async function timeRoomWishTargets(eventId: number): Promise<Array<{ userId: number; nickname: string }>> {
  return fetchWithRetry<Array<{ userId: number; nickname: string }>>(
    `${BASE_URL}/time-room/${eventId}/wishes/targets`,
    {
      headers: authHeaders(),
    },
    { maxRetries: 1 }
  );
}

export async function timeRoomSubmitWish(
  eventId: number,
  toUserId: number,
  message: string
): Promise<void> {
  return fetchWithRetry<void>(
    `${BASE_URL}/time-room/${eventId}/wishes`,
    {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ toUserId, message }),
    },
    { maxRetries: 0 } // 서버가 Idempotency-Key 를 읽지 않음: 자동 재시도 금지
  );
}

export async function timeRoomMyWishes(eventId: number): Promise<Array<{ id: number; toUserNickname: string; message: string; createdAt: string }>> {
  return fetchWithRetry<Array<{ id: number; toUserNickname: string; message: string; createdAt: string }>>(
    `${BASE_URL}/time-room/${eventId}/wishes/mine`,
    {
      headers: authHeaders(),
    },
    { maxRetries: 1 }
  );
}

export interface TerritoryRankingEntry {
  rank: number;
  userId: number;
  nickname: string;
  holdMs: number;
  cells: number;
}

export interface TerritoryState {
  serverNowMs: number;
  endAtMs: number;
  lockSeconds: number;
  cooldownSeconds: number;
  maxCells: number;
  cells: Array<{
    idx: number;
    ownerId: number | null;
    ownerNickname: string | null;
    lockedUntilMs: number | null;
  }>;
  myCellCount: number;
  myHoldSeconds: number;
  myHoldMs: number;
  myCooldownUntilMs: number | null;
  /** 실시간 내 점수(점령 이력 없으면 null). 이벤트 종료 전 1위는 999, 종료 후 1000 */
  myScore?: number | null;
  scoreFinal?: boolean;
  /** 지금 점령전 화면을 보고 있는 사용자 수(최근 10초, 나 포함). 2초 폴링마다 갱신 */
  onlineCount?: number | null;
  rankingAsOfMs: number;
  ranking: TerritoryRankingEntry[];
}

export async function getTerritory(eventId: number): Promise<TerritoryState> {
  return fetchWithRetry<TerritoryState>(
    `${BASE_URL}/time-room/${eventId}/territory`,
    {
      headers: authHeaders(),
    },
    { maxRetries: 1 }
  );
}

export async function claimTerritory(eventId: number, cell: number): Promise<TerritoryState> {
  return fetchWithRetry<TerritoryState>(
    `${BASE_URL}/time-room/${eventId}/territory/claim`,
    {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ cell }),
    },
    { maxRetries: 0 } // No automatic retry for claim (retried claim could double-act)
  );
}
