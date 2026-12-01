"use client";

import { useCallback, useEffect, useState } from "react";
import { nickWithName } from "@/lib/displayName";
import { formatKstDateTime } from "@/lib/datetime";
import { BASE_URL, authHeaders } from "@/lib/events/api";

/* ───────── 타입 (백엔드 계약: /admin/time-room/{eventId}/wishes/...) ───────── */

type AiStatus = "PENDING" | "GRADING" | "DONE" | "FAILED";

interface Criterion {
  /** 단계 0~3 (prompt v2). v1 판정은 level 없이 pass 만 있다. */
  level?: number;
  pass?: boolean;
  evidence: string;
}

const LEVEL_LABELS = ["없음", "약함", "분명", "생생"];

function criterionLevel(c?: Criterion): number {
  if (!c) return 0;
  if (typeof c.level === "number") return Math.max(0, Math.min(3, c.level));
  return c.pass ? 3 : 0;
}

interface Verdict {
  gate?: { violation?: boolean; reason?: string };
  duplicate?: { isDuplicate?: boolean; reason?: string };
  episode?: Criterion;
  specific?: Criterion;
  impact?: Criterion;
  tailoredWish?: Criterion;
  comment?: string;
  model?: string;
  promptVersion?: string;
}

interface GradeItem {
  wishId: number;
  fromUserId: number;
  fromName: string;
  fromNickname: string;
  toUserId: number;
  toName: string;
  toNickname: string;
  message: string;
  createdAt: string | null;
  aiStatus: AiStatus | null; // null = 레거시/미채점 (PENDING 취급)
  aiAttempts: number | null;
  aiBonus: number | null;
  overrideBonus: number | null;
  effectiveBonus: number;
  points: number | null;
  gradedAt: string | null;
  detail: Verdict | null;
}

interface GradesResponse {
  enabled: boolean;
  summary: { pending: number; grading: number; done: number; failed: number; total: number };
  items: GradeItem[];
}

/* ───────── 상수 · 헬퍼 ───────── */

const BASE_POINTS = 150;
const MAX_BONUS = 50;
const POLL_MS = 10000;

const STATUS_LABEL: Record<AiStatus, string> = {
  PENDING: "대기",
  GRADING: "채점 중",
  DONE: "완료",
  FAILED: "실패",
};

const STATUS_CLASS: Record<AiStatus, string> = {
  PENDING: "bg-gray-200 text-gray-700",
  GRADING: "bg-blue-100 text-blue-800",
  DONE: "bg-green-100 text-green-800",
  FAILED: "bg-red-600 text-white",
};

const CRITERIA: { key: "episode" | "specific" | "impact" | "tailoredWish"; label: string; weight: number }[] = [
  { key: "episode", label: "구체적 일화", weight: 20 },
  { key: "specific", label: "이 사람에게만 해당 (이름 바꾸기 테스트)", weight: 15 },
  { key: "impact", label: "나에게 준 영향", weight: 10 },
  { key: "tailoredWish", label: "그 사람 상황에 맞춘 바람", weight: 5 },
];

function fmtDate(iso: string | null | undefined): string {
  if (!iso) return "-";
  return formatKstDateTime(iso) || iso;
}

/** 비-2xx 응답의 message를 우선 사용. 본문이 없거나 파싱 실패 시 fallback. */
async function call<T>(url: string, init: RequestInit, fallback: string): Promise<T> {
  let res: Response;
  try {
    res = await fetch(url, { ...init, headers: { ...authHeaders(init.body != null), ...(init.headers ?? {}) } });
  } catch {
    throw new Error("서버에 연결할 수 없습니다.");
  }
  if (!res.ok) {
    let message = "";
    try {
      const body = await res.json();
      if (body && typeof body.message === "string") message = body.message;
    } catch {
      /* 본문 없음 */
    }
    throw new Error(message || `${fallback} (HTTP ${res.status})`);
  }
  const text = await res.text();
  return (text ? JSON.parse(text) : null) as T;
}

/* ───────── 메인 ───────── */

export default function TimeRoomWishGradesPanel({ eventId }: { eventId: number }) {
  const [data, setData] = useState<GradesResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [busyKey, setBusyKey] = useState<number | "all" | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [expanded, setExpanded] = useState<Set<number>>(() => new Set());
  // 수동 가산 입력값 (wishId → 입력 문자열). 없으면 서버 값 표시.
  const [overrideInput, setOverrideInput] = useState<Record<number, string>>({});

  const base = `${BASE_URL}/admin/time-room/${eventId}/wishes`;

  const load = useCallback(
    async (silent = false) => {
      if (!silent) setLoading(true);
      try {
        const r = await call<GradesResponse>(`${base}/grades`, { method: "GET" }, "감사 채점 현황을 불러올 수 없습니다.");
        setData(r);
      } catch (e) {
        setError(e instanceof Error ? e.message : "감사 채점 현황을 불러올 수 없습니다.");
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [base]
  );

  // 최초 로드 + 이벤트 변경 시
  useEffect(() => {
    load();
  }, [load]);

  // 채점 진행 중(PENDING/GRADING)이면 10초마다 갱신. 채점 비활성화 상태에서는 PENDING이 남으므로 폴링하지 않음.
  const inFlight = data ? data.summary.pending + data.summary.grading : 0;
  const shouldPoll = !!data?.enabled && inFlight > 0;
  useEffect(() => {
    if (!shouldPoll) return;
    const t = setInterval(() => {
      load(true);
    }, POLL_MS);
    return () => clearInterval(t);
  }, [shouldPoll, load]);

  const runAction = async (key: number | "all", fn: () => Promise<string | null>) => {
    setBusyKey(key);
    setError(null);
    setNotice(null);
    try {
      const msg = await fn();
      if (msg) setNotice(msg);
    } catch (e) {
      setError(e instanceof Error ? e.message : "요청에 실패했습니다.");
    } finally {
      setBusyKey(null);
    }
    await load(true);
  };

  const regradeOne = (item: GradeItem) =>
    runAction(item.wishId, async () => {
      await call<unknown>(`${base}/${item.wishId}/regrade`, { method: "POST" }, "재채점 요청에 실패했습니다.");
      return `감사 #${item.wishId} 재채점을 요청했습니다.`;
    });

  const regradeOutstanding = () => {
    const sm = data?.summary;
    const n = sm ? sm.pending + sm.grading + sm.failed : 0;
    if (
      !window.confirm(
        `미채점·실패 감사 ${n}건을 모두 재채점합니다. 건마다 LLM 호출 비용이 발생합니다.\n\n계속하시겠습니까?`
      )
    )
      return Promise.resolve();
    return runAction("all", async () => {
      const r = await call<{ queued: number }>(
        `${base}/regrade-outstanding`,
        { method: "POST" },
        "미채점 재채점 요청에 실패했습니다."
      );
      return `미채점 감사 ${r?.queued ?? 0}건을 재채점 큐에 넣었습니다.`;
    });
  };

  const saveOverride = (item: GradeItem) => {
    const raw = (overrideInput[item.wishId] ?? (item.overrideBonus == null ? "" : String(item.overrideBonus))).trim();
    const n = Number(raw);
    if (raw === "" || !Number.isInteger(n) || n < 0 || n > MAX_BONUS) {
      setError(`수동 가산은 0~${MAX_BONUS} 사이의 정수여야 합니다.`);
      return;
    }
    return putOverride(item, n);
  };

  const clearOverride = (item: GradeItem) => putOverride(item, null);

  const putOverride = (item: GradeItem, bonus: number | null) =>
    runAction(item.wishId, async () => {
      await call<unknown>(
        `${base}/${item.wishId}/override`,
        { method: "PUT", body: JSON.stringify({ bonus }) },
        "수동 가산 저장에 실패했습니다."
      );
      setOverrideInput((prev) => {
        const next = { ...prev };
        delete next[item.wishId];
        return next;
      });
      return bonus == null ? `감사 #${item.wishId} 수동 가산을 해제했습니다.` : `감사 #${item.wishId} 수동 가산을 ${bonus}점으로 저장했습니다.`;
    });

  const toggleExpanded = (id: number) => {
    setExpanded((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const disabled = busyKey !== null || loading;
  const summary = data?.summary;
  const unresolved = summary ? summary.pending + summary.grading + summary.failed : 0;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-base font-bold">감사 AI 채점</h3>
        <button
          onClick={() => load()}
          disabled={disabled}
          className="px-3 py-1 text-xs bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
        >
          새로고침
        </button>
      </div>

      {data && !data.enabled && (
        <p className="text-xs text-gray-700 bg-gray-100 border border-gray-300 rounded p-2">
          AI 채점 꺼짐: 모두 기본 {BASE_POINTS}점
        </p>
      )}

      {error && (
        <div role="alert" className="p-3 bg-red-100 border border-red-400 text-red-700 rounded text-sm break-words">
          {error}
          <button onClick={() => setError(null)} className="ml-2 underline text-xs">닫기</button>
        </div>
      )}
      {notice && (
        <div className="p-3 bg-blue-50 border border-blue-300 text-blue-800 rounded text-sm break-words">{notice}</div>
      )}
      {loading && <p className="text-sm text-gray-500">불러오는 중...</p>}

      {summary && (
        <div className="flex flex-wrap gap-2 text-xs">
          <span className="px-2 py-1 rounded bg-gray-200 text-gray-800">대기 {summary.pending}</span>
          <span className="px-2 py-1 rounded bg-blue-100 text-blue-800">채점 중 {summary.grading}</span>
          <span className="px-2 py-1 rounded bg-green-100 text-green-800">완료 {summary.done}</span>
          <span className="px-2 py-1 rounded bg-red-100 text-red-800">실패 {summary.failed}</span>
          <span className="px-2 py-1 rounded bg-white border border-gray-300 text-gray-800">전체 {summary.total}</span>
        </div>
      )}

      {unresolved > 0 && (
        <div className="p-3 rounded border border-orange-400 bg-orange-50 text-orange-800 text-sm space-y-2">
          <div>미채점 감사가 있어요. 확정 전에 재채점하세요.</div>
          <button
            onClick={regradeOutstanding}
            disabled={disabled}
            className="px-3 py-1.5 text-sm bg-orange-600 text-white rounded hover:bg-orange-700 disabled:bg-gray-400"
          >
            {busyKey === "all" ? "요청 중..." : "미채점 전체 재채점"}
          </button>
        </div>
      )}

      {data && data.items.length === 0 && (
        <div className="text-sm text-gray-500 p-3 border border-dashed border-gray-300 rounded">감사가 없습니다.</div>
      )}

      <div className="space-y-2">
        {data?.items.map((item) => {
          const status: AiStatus = item.aiStatus ?? "PENDING";
          const isOpen = expanded.has(item.wishId);
          const points = item.points ?? BASE_POINTS + item.effectiveBonus;
          const inputValue =
            overrideInput[item.wishId] ?? (item.overrideBonus == null ? "" : String(item.overrideBonus));
          const rowBusy = busyKey === item.wishId;
          const detail = item.detail;

          return (
            <div key={item.wishId} className="p-3 rounded border border-gray-200 bg-white space-y-2 min-w-0">
              <div className="text-sm font-semibold break-words">
                {nickWithName(item.fromNickname, item.fromName)}
                <span className="text-gray-500"> → </span>
                {nickWithName(item.toNickname, item.toName)}
              </div>
              <p className="text-sm text-gray-800 whitespace-pre-wrap break-words">{item.message}</p>

              <div className="flex flex-wrap items-center gap-1.5 text-xs">
                <span className={`px-2 py-0.5 rounded font-semibold ${STATUS_CLASS[status]}`}>{STATUS_LABEL[status]}</span>
                <span className="px-2 py-0.5 rounded bg-gray-100 text-gray-700">시도 {item.aiAttempts ?? 0}회</span>
                <span className="px-2 py-0.5 rounded bg-gray-100 text-gray-700">
                  {points}점 ({BASE_POINTS}+{item.effectiveBonus})
                </span>
                <span className="px-2 py-0.5 rounded bg-gray-100 text-gray-700">
                  AI 가산 {item.aiBonus ?? "-"}
                </span>
                <span className="px-2 py-0.5 rounded bg-gray-100 text-gray-700">
                  수동 {item.overrideBonus ?? "-"}
                </span>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <button
                  onClick={() => regradeOne(item)}
                  disabled={disabled}
                  className="px-2.5 py-1 text-xs bg-blue-600 text-white rounded hover:bg-blue-700 disabled:bg-gray-400"
                >
                  {rowBusy ? "요청 중..." : "재채점"}
                </button>
                <button
                  onClick={() => toggleExpanded(item.wishId)}
                  className="px-2.5 py-1 text-xs bg-gray-200 text-gray-800 rounded hover:bg-gray-300"
                >
                  {isOpen ? "상세 접기" : "상세"}
                </button>
              </div>

              <div className="flex flex-wrap items-center gap-2 text-xs">
                <span className="text-gray-600">수동 가산 (0~{MAX_BONUS})</span>
                <input
                  type="number"
                  inputMode="numeric"
                  min={0}
                  max={MAX_BONUS}
                  value={inputValue}
                  onChange={(e) => setOverrideInput((prev) => ({ ...prev, [item.wishId]: e.target.value }))}
                  disabled={disabled}
                  placeholder="가산 점수"
                  className="w-24 px-2 py-1 border border-gray-300 rounded text-sm disabled:bg-gray-100"
                />
                <button
                  onClick={() => saveOverride(item)}
                  disabled={disabled}
                  className="px-2.5 py-1 bg-green-600 text-white rounded hover:bg-green-700 disabled:bg-gray-400"
                >
                  저장
                </button>
                <button
                  onClick={() => clearOverride(item)}
                  disabled={disabled || item.overrideBonus == null}
                  className="px-2.5 py-1 bg-gray-600 text-white rounded hover:bg-gray-700 disabled:bg-gray-300"
                >
                  해제
                </button>
              </div>

              {isOpen && (
                <div className="mt-1 p-2 rounded bg-gray-50 border border-gray-200 text-xs space-y-2">
                  {!detail ? (
                    <p className="text-gray-500">채점 결과가 없습니다. (채점 전이거나 실패)</p>
                  ) : (
                    <>
                      <div className="space-y-0.5">
                        <div>
                          <span className="font-semibold">게이트:</span>{" "}
                          {detail.gate?.violation ? (
                            <span className="text-red-700">위반 · {detail.gate?.reason || "사유 없음"}</span>
                          ) : (
                            "정상"
                          )}
                        </div>
                        <div>
                          <span className="font-semibold">중복:</span>{" "}
                          {detail.duplicate?.isDuplicate ? (
                            <span className="text-red-700">중복 · {detail.duplicate?.reason || "사유 없음"}</span>
                          ) : (
                            "아님"
                          )}
                        </div>
                      </div>

                      <div className="space-y-1">
                        {CRITERIA.map((c) => {
                          const crit = detail[c.key];
                          const level = criterionLevel(crit);
                          return (
                            <div key={c.key} className="break-words">
                              <span className={`font-semibold ${level > 0 ? "text-green-700" : "text-gray-600"}`}>
                                [{level} {LEVEL_LABELS[level]}]
                              </span>{" "}
                              {c.label} (+{c.weight})
                              {crit?.evidence && <div className="text-gray-500 pl-4">근거: {crit.evidence}</div>}
                            </div>
                          );
                        })}
                      </div>

                      {detail.comment && (
                        <div className="break-words">
                          <span className="font-semibold">한 줄 평:</span> {detail.comment}
                        </div>
                      )}
                    </>
                  )}
                  <div className="text-gray-400">
                    채점 시각 {fmtDate(item.gradedAt)}
                    {detail?.model ? ` · ${detail.model}` : ""}
                    {detail?.promptVersion ? ` · prompt ${detail.promptVersion}` : ""}
                  </div>
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}
