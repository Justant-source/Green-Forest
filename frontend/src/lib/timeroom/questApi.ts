import { BASE_URL, authHeaders } from "@/lib/events/api";
import { TimeRoomError } from "@/lib/timeroom/api";

/** 기억의 조각 카드 뒤집기 응답. matched 는 짝의 두 번째 카드일 때만 true/false, 첫 번째 카드면 null. */
export interface FlipResponse {
  index: number;
  symbol: number;
  /** 이 뒤집기의 순번(0부터). 다음 요청의 seq 는 seq + 1. */
  seq: number;
  matched: boolean | null;
}

/**
 * 카드 1장 뒤집기(서버가 심볼을 알려 주고 뒤집은 순서를 기록한다).
 * seq 는 지금까지 서버에 기록된 뒤집기 수. 응답을 못 받았을 때 같은 index/seq 로 다시 보내도 중복 기록되지 않는다.
 * 자동 재시도는 하지 않는다: 실패하면 TimeRoomError 를 던지고 사용자가 카드를 다시 누른다.
 */
export async function timeRoomFlip(
  eventId: number,
  questKey: string,
  attemptId: number,
  index: number,
  seq: number
): Promise<FlipResponse> {
  let res: Response;
  try {
    res = await fetch(`${BASE_URL}/time-room/${eventId}/quests/${questKey}/attempts/${attemptId}/flip`, {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ index, seq }),
    });
  } catch {
    throw new TimeRoomError("네트워크 오류로 카드를 뒤집지 못했어요. 다시 눌러 주세요.", true);
  }
  if (!res.ok) {
    let msg = "카드를 뒤집지 못했어요. 다시 눌러 주세요.";
    try {
      const body = await res.json();
      if (body?.message) msg = body.message;
    } catch {
      /* ignore */
    }
    throw new TimeRoomError(msg, res.status >= 500 || res.status === 429, res.status);
  }
  return (await res.json()) as FlipResponse;
}
