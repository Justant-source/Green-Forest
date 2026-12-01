/**
 * 시간 규칙: DB/API 는 UTC instant(끝에 Z), 화면은 항상 KST(Asia/Seoul).
 * 브라우저 로컬 타임존에 의존하지 않는다. 서버 타임스탬프는 parseServerInstant 로만 파싱한다.
 */

export const KST_TZ = "Asia/Seoul";

function hasOffset(s: string): boolean {
  return /Z$|[+-]\d{2}:?\d{2}$/.test(s);
}

/** 서버 ISO 문자열 → Date. offset 없는 naive 문자열은 전환 기간 동안 UTC 로 본다. */
export function parseServerInstant(value: string | Date | null | undefined): Date | null {
  if (value == null || value === "") return null;
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value;
  const s = value.trim();
  if (!s) return null;
  const iso = s.includes("T") ? s : s.replace(" ", "T");
  const d = new Date(hasOffset(iso) ? iso : `${iso}Z`);
  return Number.isNaN(d.getTime()) ? null : d;
}

const KST_DT: Intl.DateTimeFormatOptions = {
  timeZone: KST_TZ,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
};

export function formatKstDateTime(value: string | Date | null | undefined): string {
  const d = parseServerInstant(value);
  if (!d) return "";
  return new Intl.DateTimeFormat("sv-SE", KST_DT).format(d).replace("T", " ");
}

export function formatKstDate(value: string | Date | null | undefined): string {
  const d = parseServerInstant(value);
  if (!d) return "";
  return d.toLocaleDateString("ko-KR", { timeZone: KST_TZ });
}

/** 요청자 상태 배지용. 예: 9/8 */
export function formatKstMonthDay(value: string | Date | null | undefined): string {
  const d = parseServerInstant(value);
  if (!d) return "";
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: KST_TZ,
    month: "numeric",
    day: "numeric",
  }).formatToParts(d);
  const month = parts.find((p) => p.type === "month")?.value;
  const day = parts.find((p) => p.type === "day")?.value;
  if (!month || !day) return "";
  return `${month}/${day}`;
}

export function formatKstTime(value: string | Date | null | undefined): string {
  const d = parseServerInstant(value);
  if (!d) return "";
  return d.toLocaleTimeString("ko-KR", {
    timeZone: KST_TZ,
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  });
}

export function formatKstRelative(value: string | Date | null | undefined): string {
  const d = parseServerInstant(value);
  if (!d) return "";
  const diffMs = Date.now() - d.getTime();
  const diffMin = Math.floor(diffMs / 60000);
  const diffHour = Math.floor(diffMin / 60);
  const diffDay = Math.floor(diffHour / 24);
  if (diffMin < 1) return "방금 전";
  if (diffMin < 60) return `${diffMin}분 전`;
  if (diffHour < 24) return `${diffHour}시간 전`;
  if (diffDay < 30) return `${diffDay}일 전`;
  return formatKstDate(d);
}

export function todayKstDateString(): string {
  return new Date().toLocaleDateString("en-CA", { timeZone: KST_TZ });
}

export function currentKstYearMonth(): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: KST_TZ,
    year: "numeric",
    month: "2-digit",
  }).formatToParts(new Date());
  const y = parts.find((p) => p.type === "year")?.value;
  const m = parts.find((p) => p.type === "month")?.value;
  return `${y}-${m}`;
}

const KST_PARTS: Intl.DateTimeFormatOptions = {
  timeZone: KST_TZ,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
  hourCycle: "h23",
};

/** 월/일 시:분 (KST). 예: 12/01 14:30 */
export function formatKstMonthDayTime(value: string | Date | null | undefined): string {
  const d = parseServerInstant(value);
  if (!d) return "";
  const p = new Intl.DateTimeFormat("en-US", { ...KST_DT, year: undefined }).formatToParts(d);
  const g = (t: string) => p.find((x) => x.type === t)?.value ?? "";
  return `${g("month")}/${g("day")} ${g("hour")}:${g("minute")}`;
}

/** 서버 instant → datetime-local 값 `YYYY-MM-DDTHH:mm` (KST 벽시계). */
export function isoToKstLocalInput(value: string | Date | null | undefined): string {
  const d = parseServerInstant(value);
  if (!d) return "";
  const p = new Intl.DateTimeFormat("en-US", KST_PARTS).formatToParts(d);
  const g = (t: string) => p.find((x) => x.type === t)?.value ?? "";
  return `${g("year")}-${g("month")}-${g("day")}T${g("hour")}:${g("minute")}`;
}

/**
 * datetime-local 값(KST 벽시계 `YYYY-MM-DDTHH:mm[:ss]`) → `YYYY-MM-DDTHH:mm:ss+09:00`.
 * 서버로 보내는 모든 일시는 offset 을 가져야 한다(naive 전송 금지). 빈 값은 그대로 반환한다.
 */
export function kstLocalInputToIso(value: string): string {
  const s = value.trim();
  if (!s) return s;
  const withT = s.includes("T") ? s : s.replace(" ", "T");
  const [date, time = "00:00"] = withT.split("T");
  const [hh = "00", mm = "00", ss = "00"] = time.split(":");
  return `${date}T${hh.padStart(2, "0")}:${mm.padStart(2, "0")}:${ss.slice(0, 2).padStart(2, "0")}+09:00`;
}

/** epoch ms → KST 시(0~23). 기기 시간대와 무관. */
export function kstHourOfEpoch(ms: number): number {
  const h = new Intl.DateTimeFormat("en-US", { timeZone: KST_TZ, hour: "2-digit", hourCycle: "h23" })
    .formatToParts(new Date(ms))
    .find((x) => x.type === "hour")?.value;
  return Number(h ?? 0);
}
