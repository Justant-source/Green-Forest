import { getToken } from "@/lib/auth";
import { BASE_URL, authHeaders } from "@/lib/events/api";

export interface TimeRoomPolicy {
  retryCost: number;
  secondViewCost: number;
  selfViewCost: number;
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

export interface RankingSecondResponse {
  questKey: string;
  score: number | null;
  cost: number;
  myDrops: number;
  viewedAt: string;
}

export interface RankingMeResponse {
  questKey: string;
  rank: number;
  total: number;
  score: number;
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

async function handle<T>(res: Response): Promise<T> {
  if (!res.ok) {
    let msg = "요청에 실패했습니다.";
    try {
      const body = await res.json();
      if (body?.message) msg = body.message;
    } catch {
      /* ignore */
    }
    const retryable = res.status === 429 || res.status === 503;
    throw new TimeRoomError(msg, retryable, res.status);
  }
  if (res.status === 204) return undefined as unknown as T;
  return res.json() as Promise<T>;
}

interface FetchWithRetryOptions {
  maxRetries?: number;
  backoffMs?: number;
  idempotencyKey?: string;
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
  const { maxRetries = 2, backoffMs = 500, idempotencyKey } = options;

  const headers = new Headers(init.headers);
  if (idempotencyKey) {
    headers.set("Idempotency-Key", idempotencyKey);
  }

  let lastError: Error | TimeRoomError | undefined;

  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    try {
      const res = await fetch(url, { ...init, headers });
      return handle<T>(res);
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
    { maxRetries: 2 }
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

/** startAttempt는 Idempotency-Key 필수 (같은 key 재사용 가능). */
export async function timeRoomStartAttempt(
  eventId: number,
  questKey: string,
  idempotencyKey?: string
): Promise<QuestAttempt> {
  const key = idempotencyKey || crypto.randomUUID?.() || Math.random().toString();
  return fetchWithRetry<QuestAttempt>(
    `${BASE_URL}/time-room/${eventId}/quests/${questKey}/attempts`,
    {
      method: "POST",
      headers: authHeaders(),
    },
    { maxRetries: 2, idempotencyKey: key }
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
    { maxRetries: 1 }
  );
}

/** rankingSecond는 비용이 차감될 수 있음 (차감 안 됨: 2등 없음). */
export async function timeRoomRankingSecond(
  eventId: number,
  questKey: string
): Promise<RankingSecondResponse> {
  return fetchWithRetry<RankingSecondResponse>(
    `${BASE_URL}/time-room/${eventId}/ranking/second`,
    {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ questKey }),
    },
    { maxRetries: 2 }
  );
}

/** rankingMe는 Idempotency-Key 필수 (차감은 response myDrops로만 갱신). */
export async function timeRoomRankingMe(
  eventId: number,
  questKey: string,
  idempotencyKey?: string
): Promise<RankingMeResponse> {
  const key = idempotencyKey || crypto.randomUUID?.() || Math.random().toString();
  return fetchWithRetry<RankingMeResponse>(
    `${BASE_URL}/time-room/${eventId}/ranking/me`,
    {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ questKey }),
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
    { maxRetries: 2 }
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
