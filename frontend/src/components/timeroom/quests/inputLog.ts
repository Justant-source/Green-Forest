import type { SyntheticEvent } from "react";

/** [tMs, xPct, yPct, trusted] — tMs: 게임 시작 기준 ms, x/y: 0~100 정수(-1 = 포인터 아님), trusted: 1 | 0 */
export type InputEntry = [number, number, number, number];

export const INPUT_LOG_CAP = 200;

const toPct = (v: number, size: number, origin: number) =>
  size > 0 ? Math.min(100, Math.max(0, Math.round(((v - origin) / size) * 100))) : -1;

/**
 * 사용자 입력을 기록한다 (패시브 로깅, 게임 동작에 영향 없음).
 * 어떤 예외도 밖으로 던지지 않는다.
 */
export function pushInput(log: InputEntry[], startMs: number, event: SyntheticEvent | null | undefined): void {
  try {
    if (log.length >= INPUT_LOG_CAP) return;
    const tMs = Math.round(performance.now() - startMs);
    const native = event?.nativeEvent as (Event & Partial<MouseEvent & TouchEvent>) | undefined;
    const trusted = native?.isTrusted ? 1 : 0;

    let xPct = -1;
    let yPct = -1;
    // 키보드로 발생한 click 은 detail 0 이고 좌표가 없으므로 -1 로 둔다
    const isKeyboard = native?.type === "click" && native.detail === 0;
    const target = event?.currentTarget as Element | null | undefined;
    if (native && !isKeyboard && target && typeof target.getBoundingClientRect === "function") {
      const rect = target.getBoundingClientRect();
      let cx: number | undefined;
      let cy: number | undefined;
      if (typeof native.clientX === "number" && typeof native.clientY === "number") {
        cx = native.clientX;
        cy = native.clientY;
      } else if (native.changedTouches && native.changedTouches.length > 0) {
        cx = native.changedTouches[0].clientX;
        cy = native.changedTouches[0].clientY;
      }
      if (cx !== undefined && cy !== undefined) {
        xPct = toPct(cx, rect.width, rect.left);
        yPct = toPct(cy, rect.height, rect.top);
      }
    }

    log.push([tMs, xPct, yPct, trusted]);
  } catch {
    /* 로깅 실패는 게임에 영향을 주지 않는다 */
  }
}

/** 제출용: 신뢰되지 않은(프로그램 생성) 입력 수 */
export function countUntrusted(log: InputEntry[]): number {
  try {
    return log.reduce((n, e) => n + (e[3] === 0 ? 1 : 0), 0);
  } catch {
    return 0;
  }
}
