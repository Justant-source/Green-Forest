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

export interface AwardChecklistDto {
  id: number;
  userNickname: string;
  userName: string;
  tierLabel: string;
  questKey: string | null;
  delivered: boolean;
  deliveredAt: string | null;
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

/**
 * 시간의 방 관리자 API 클라이언트
 */
export const timeRoomAdminApi = {
  /**
   * 종합·퀘스트별 순위 및 시상 미리보기 조회
   */
  async getResults(eventId: number): Promise<TimeRoomResultsResponse> {
    const response = await fetch(
      `${BASE_URL}/api/admin/time-room/${eventId}/results`,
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
  async finalizeAwards(eventId: number): Promise<FinalizeAwardsResponse> {
    const response = await fetch(
      `${BASE_URL}/api/admin/time-room/${eventId}/awards/finalize`,
      {
        method: "POST",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("시상 확정에 실패했습니다.");
    return response.json();
  },

  /**
   * 현재 확정된 시상 목록 (지급 체크 명단)
   */
  async getAwards(eventId: number): Promise<AwardChecklistDto[]> {
    const response = await fetch(
      `${BASE_URL}/api/admin/time-room/${eventId}/awards`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("시상 목록을 불러올 수 없습니다.");
    return response.json();
  },

  /**
   * 배송 상태 토글
   */
  async toggleDelivered(
    eventId: number,
    awardId: number
  ): Promise<AwardChecklistDto> {
    const response = await fetch(
      `${BASE_URL}/api/admin/time-room/${eventId}/awards/${awardId}/delivered`,
      {
        method: "PATCH",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("배송 상태 업데이트에 실패했습니다.");
    return response.json();
  },

  /**
   * 참가자 목록 조회
   */
  async getEntries(eventId: number): Promise<EntryDto[]> {
    const response = await fetch(
      `${BASE_URL}/api/admin/time-room/${eventId}/entries`,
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
      `${BASE_URL}/api/admin/time-room/${eventId}/entries`,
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
      `${BASE_URL}/api/admin/time-room/${eventId}/non-entrants`,
      {
        method: "GET",
        headers: authHeaders(),
      }
    );
    if (!response.ok) throw new Error("미입장자 목록을 불러올 수 없습니다.");
    return response.json();
  },
};
