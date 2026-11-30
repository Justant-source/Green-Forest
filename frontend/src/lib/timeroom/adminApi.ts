import { BASE_URL, authHeaders } from "@/lib/events/api";

export interface TimeRoomAwardPreview {
  userId: number;
  userNickname: string;
  userName: string;
  tierLabel: string;
  questKey: string | null;
}

export interface TimeRoomResultsResponse {
  data: {
    preview: TimeRoomAwardPreview[];
  };
}

export interface FinalizeAwardsResponse {
  totalAwards: number;
  firstPlaceCount: number;
  secondPlaceCount: number;
  participantCount: number;
}

/** 수령 관리 항목. tier: FIRST(1등 숙박권) | SECOND(2등 텀블러) | PARTICIPANT(3등 트리) */
export interface AwardChecklistDto {
  id: number;
  userId: number;
  userNickname: string;
  userName: string;
  tier: "FIRST" | "SECOND" | "PARTICIPANT";
  tierLabel: string;
  prizeName: string;
  questKey: string | null;
  delivered: boolean;
  deliveredAt: string | null;
  deliveryMemo: string | null;
}

export interface EntryDto {
  id: number;
  userId: number;
  userNickname: string;
  userName: string;
  enteredAt: string;
}

export interface UserDto {
  id: number;
  nickname: string;
  name: string;
}

export interface EntryAddResponse {
  isDuplicate: boolean;
  message: string;
}

export type AttemptFlag = "NOT_BEGUN" | "CLIENT_GAP>1.5s" | "NO_AUDIT";

export interface AttemptAuditRow {
  attemptId: number;
  userId: number;
  nickname: string;
  attemptNo: number;
  score: number | null;
  startedAt: string | null;
  submittedAt: string | null;
  serverElapsedMs: number | null;
  clientElapsedMs: number | null;
  begun: boolean | null;
  issuedToSubmitMs: number | null;
  flags: string[];
}

export interface AttemptAuditDetail {
  attemptId: number;
  userId: number;
  nickname: string;
  questKey: string;
  attemptNo: number;
  score: number | null;
  startedAt: string | null;
  submittedAt: string | null;
  /** _audit 원본 (submission 포함). 구버전 시도는 null */
  audit: Record<string, unknown> | null;
  flags: string[];
}

/** 서버가 내려준 message(ResponseStatusException reason)를 우선 사용 */
async function errorMessage(response: Response, fallback: string): Promise<string> {
  try {
    const body = await response.json();
    if (body && typeof body.message === "string" && body.message) return body.message;
  } catch {
    /* ignore */
  }
  return fallback;
}

/**
 * 시간의 방 관리자 API 클라이언트
 */
export const timeRoomAdminApi = {
  /**
   * 종합·퀘스트별 순위 및 시상 미리보기 조회
   */
  async getResults(eventId: number): Promise<TimeRoomResultsResponse> {
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/results`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("결과를 불러올 수 없습니다.");
    return response.json();
  },

  /**
   * 시상 확정 (비관적 락으로 직렬화, 멱등)
   */
  async finalizeAwards(
    eventId: number,
    force = false
  ): Promise<FinalizeAwardsResponse> {
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/awards/finalize${force ? "?force=true" : ""}`,
      {
        method: "POST",
        headers: authHeaders(),
      }
    );
    if (!response.ok) {
      throw new Error(
        await errorMessage(response, "시상 확정에 실패했습니다.")
      );
    }
    return response.json();
  },

  /**
   * 퀘스트별 제출 시도 감사 목록 (점수 desc)
   */
  async getAttempts(
    eventId: number,
    questKey: string,
    limit = 50
  ): Promise<AttemptAuditRow[]> {
    const params = new URLSearchParams({ questKey, limit: String(limit) });
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/attempts?${params.toString()}`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) {
      throw new Error(
        await errorMessage(response, "시도 목록을 불러올 수 없습니다.")
      );
    }
    return response.json();
  },

  /**
   * 단일 시도 감사 상세 (submission 포함)
   */
  async getAttemptDetail(
    eventId: number,
    attemptId: number
  ): Promise<AttemptAuditDetail> {
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/attempts/${attemptId}`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) {
      throw new Error(
        await errorMessage(response, "시도 상세를 불러올 수 없습니다.")
      );
    }
    return response.json();
  },

  /**
   * 수령 관리 목록. 3등은 참여자 자동 등록, 1·2등은 시상 확정 후에만 포함.
   */
  async getAwards(eventId: number, status?: "PENDING" | "DELIVERED"): Promise<AwardChecklistDto[]> {
    const q = status ? `?status=${status}` : "";
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/awards${q}`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("수령 목록을 불러올 수 없습니다.");
    return response.json();
  },

  /**
   * 수령 완료 처리 (메모 선택, 되돌리기 없음)
   */
  async markDelivered(
    eventId: number,
    awardId: number,
    memo?: string
  ): Promise<AwardChecklistDto> {
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/awards/${awardId}/deliver`,
      {
        method: "PATCH",
        headers: { ...authHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify({ memo: memo ?? "" }),
      }
    );
    if (!response.ok) throw new Error("수령 처리에 실패했습니다.");
    return response.json();
  },

  /**
   * 참가자 목록 조회
   */
  async getEntries(eventId: number): Promise<EntryDto[]> {
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/entries`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("참가자 목록을 불러올 수 없습니다.");
    return response.json();
  },

  /**
   * 수동 참가자 추가 (멱등)
   */
  async addEntry(eventId: number, userId: number): Promise<EntryAddResponse> {
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/entries`,
      {
        method: "POST",
        headers: authHeaders(),
        body: JSON.stringify({ userId }),
      }
    );
    if (!response.ok) throw new Error("참가자 추가에 실패했습니다.");
    return response.json();
  },

  /**
   * 미입장자 목록 조회
   */
  async getNonEntrants(eventId: number): Promise<UserDto[]> {
    const response = await fetch(
      `${BASE_URL}/admin/time-room/${eventId}/non-entrants`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("미입장자 목록을 불러올 수 없습니다.");
    return response.json();
  },
};
