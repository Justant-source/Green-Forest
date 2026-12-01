"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { nickWithName } from "@/lib/displayName";
import { formatKstDateTime } from "@/lib/datetime";
import { BASE_URL, authHeaders } from "@/lib/events/api";
import { timeRoomAdminApi, AttemptAuditDetail } from "@/lib/timeroom/adminApi";
import { PLAYABLE_QUEST_KEYS } from "@/lib/timeroom/questTypes";
import TimeRoomWishGradesPanel from "@/components/admin/TimeRoomWishGradesPanel";
import TimeRoomBestWishesPanel from "@/components/admin/TimeRoomBestWishesPanel";

/* ───────── 타입 (백엔드 계약: /review, /suspicion, /exclusions, /quests/{q}/confirm) ───────── */

type ExclusionMode = "ATTEMPT" | "USER";
type SuspicionLevel = "HIGH" | "MEDIUM" | "NONE";

interface ConfirmedWinner {
  firstUserId: number;
  firstNickname: string;
  firstName: string;
  firstScore: number | null;
  confirmedAt: string | null;
  confirmedBy: number | null; // 확정 관리자 userId
  stale: boolean;
}

interface RankingRow {
  rank: number | null; // null = 조정 후 순위 이탈
  userId: number;
  nickname: string;
  name: string;
  originalScore: number | null;
  adjustedScore: number | null;
  userExcluded: boolean;
  excludedAttempts: number;
}

interface ReviewQuest {
  questKey: string;
  title: string;
  exclusionMode: ExclusionMode;
  confirmed: ConfirmedWinner | null;
  ranking: RankingRow[];
}

interface OverallRow {
  rank: number | null;
  userId: number;
  nickname: string;
  name: string;
  originalTotal: number;
  adjustedTotal: number | null; // null = 조정 후 종합 순위 이탈
}

interface ExclusionRow {
  id: number;
  questKey: string;
  userId: number;
  nickname: string;
  name: string;
  attemptId: number | null;
  attemptScore: number | null;
  reason: string;
  createdAt: string | null;
}

interface ReviewResponse {
  eventEnded: boolean;
  allConfirmed: boolean;
  awardsFinalized: boolean;
  quests: ReviewQuest[];
  overall: OverallRow[];
  exclusions: ExclusionRow[];
}

interface FlaggedAttempt {
  attemptId: number;
  score: number | null;
  submittedAt: string | null;
  flags: string[];
  evidence: Record<string, unknown>;
}

interface SuspicionRow {
  userId: number;
  nickname: string;
  name: string;
  attemptCount: number;
  bestScore: number | null;
  level: SuspicionLevel;
  reasons: string[];
  flaggedAttempts: FlaggedAttempt[];
  metrics: Record<string, unknown>;
}

interface SuspicionResponse {
  questKey: string;
  generatedAt: string | null;
  rows: SuspicionRow[];
}

/* ───────── 상수 · 헬퍼 ───────── */

const QUEST_KEYS = PLAYABLE_QUEST_KEYS;
const FALLBACK_TITLE: Record<string, string> = {
  MEMORY_CARDS: "기억의 조각",
  STOP_WATCH: "초침 멈추기",
  NUMBER_GRID: "시간의 숫자판",
  TERRITORY: "시간 조각 점령전",
};
const REASON_MIN = 1;
const REASON_MAX = 300;

function fmtDate(iso: string | null | undefined): string {
  if (!iso) return "-";
  return formatKstDateTime(iso) || iso;
}

function fmtScore(v: number | null | undefined): string {
  return v == null ? "-" : String(v);
}

/** 비-2xx 응답의 message를 우선 사용. 본문이 없거나 파싱 실패 시 fallback. */
async function errorMessage(res: Response, fallback: string): Promise<string> {
  try {
    const body = await res.json();
    if (body && typeof body.message === "string" && body.message) return body.message;
  } catch {
    /* 본문 없음 */
  }
  return `${fallback} (HTTP ${res.status})`;
}

async function call<T>(url: string, init: RequestInit, fallback: string): Promise<T> {
  let res: Response;
  try {
    res = await fetch(url, { ...init, headers: { ...authHeaders(init.body != null), ...(init.headers ?? {}) } });
  } catch {
    throw new Error("서버에 연결할 수 없습니다.");
  }
  if (!res.ok) throw new Error(await errorMessage(res, fallback));
  const text = await res.text();
  return (text ? JSON.parse(text) : null) as T;
}

const base = (eventId: number) => `${BASE_URL}/admin/time-room/${eventId}`;

const reviewApi = {
  getReview: (eventId: number) =>
    call<ReviewResponse>(`${base(eventId)}/review`, { method: "GET" }, "검토 데이터를 불러올 수 없습니다."),
  getSuspicion: (eventId: number, questKey: string) =>
    call<SuspicionResponse>(
      `${base(eventId)}/suspicion?questKey=${encodeURIComponent(questKey)}`,
      { method: "GET" },
      "의심 목록을 불러올 수 없습니다."
    ),
  createExclusion: (
    eventId: number,
    body: { questKey: string; userId: number; attemptId?: number; reason: string }
  ) =>
    call<unknown>(
      `${base(eventId)}/exclusions`,
      { method: "POST", body: JSON.stringify(body) },
      "제외 처리에 실패했습니다."
    ),
  deleteExclusion: (eventId: number, id: number) =>
    call<unknown>(`${base(eventId)}/exclusions/${id}`, { method: "DELETE" }, "제외 복구에 실패했습니다."),
  confirmQuest: (eventId: number, questKey: string) =>
    call<unknown>(
      `${base(eventId)}/quests/${questKey}/confirm`,
      { method: "POST" },
      "1위 확정에 실패했습니다."
    ),
  unconfirmQuest: (eventId: number, questKey: string) =>
    call<unknown>(
      `${base(eventId)}/quests/${questKey}/confirm`,
      { method: "DELETE" },
      "확정 취소에 실패했습니다."
    ),
};

function LevelBadge({ level }: { level: SuspicionLevel }) {
  const cls =
    level === "HIGH"
      ? "bg-red-600 text-white"
      : level === "MEDIUM"
      ? "bg-amber-500 text-white"
      : "bg-gray-200 text-gray-700";
  return <span className={`text-xs px-2 py-0.5 rounded font-semibold ${cls}`}>{level}</span>;
}

/* ───────── 메인 ───────── */

export default function TimeRoomReviewPanel({
  eventId,
  onGoResults,
}: {
  eventId: number;
  onGoResults?: () => void;
}) {
  const [review, setReview] = useState<ReviewResponse | null>(null);
  const [questKey, setQuestKey] = useState<string>(QUEST_KEYS[0]);
  const [suspicion, setSuspicion] = useState<SuspicionResponse | null>(null);
  const [expandedUser, setExpandedUser] = useState<number | null>(null);
  const [auditDetail, setAuditDetail] = useState<AttemptAuditDetail | null>(null);
  const [auditLoadingId, setAuditLoadingId] = useState<number | null>(null);
  const [manualAttemptId, setManualAttemptId] = useState("");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const suspicionSeq = useRef(0);

  const loadReview = useCallback(async () => {
    try {
      const data = await reviewApi.getReview(eventId);
      setReview(data);
      return data;
    } catch (e) {
      setError(e instanceof Error ? e.message : "검토 데이터를 불러올 수 없습니다.");
      return null;
    }
  }, [eventId]);

  const loadSuspicion = useCallback(
    async (key: string) => {
      const seq = ++suspicionSeq.current;
      try {
        const data = await reviewApi.getSuspicion(eventId, key);
        if (seq !== suspicionSeq.current) return; // 퀘스트를 그사이 바꿨으면 버림
        setSuspicion(data);
      } catch (e) {
        if (seq !== suspicionSeq.current) return;
        setSuspicion(null);
        setError(e instanceof Error ? e.message : "의심 목록을 불러올 수 없습니다.");
      }
    },
    [eventId]
  );

  // 최초 로드 + 이벤트 변경 시
  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    reviewApi
      .getReview(eventId)
      .then((r) => {
        if (!cancelled) setReview(r);
      })
      .catch((e) => {
        if (!cancelled) setError(e instanceof Error ? e.message : "검토 데이터를 불러올 수 없습니다.");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [eventId]);

  // 퀘스트 변경 시 의심 목록 로드
  useEffect(() => {
    setExpandedUser(null);
    setAuditDetail(null);
    loadSuspicion(questKey);
  }, [questKey, loadSuspicion]);

  // 뮤테이션 후 /review + 현재 /suspicion 재조회
  const refreshAll = async () => {
    await Promise.all([loadReview(), loadSuspicion(questKey)]);
  };

  const runMutation = async (fn: () => Promise<unknown>, successMsg: string) => {
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await fn();
      setNotice(successMsg);
      await refreshAll();
    } catch (e) {
      setError(e instanceof Error ? e.message : "요청에 실패했습니다.");
      // 실패해도 서버 상태는 바뀌었을 수 있으니 최신 상태 재조회
      await refreshAll();
    } finally {
      setBusy(false);
    }
  };

  /* 파생 값 */
  const quest: ReviewQuest | undefined = review?.quests.find((q) => q.questKey === questKey);
  const mode: ExclusionMode =
    quest?.exclusionMode ?? (questKey === "TERRITORY" ? "USER" : "ATTEMPT");
  const questTitle = quest?.title || FALLBACK_TITLE[questKey] || questKey;
  const awardsFinalized = review?.awardsFinalized ?? false;
  const confirmed = quest?.confirmed ?? null;
  // 제외 변경 잠금: 해당 퀘스트 1위 확정 or 시상 최종 확정
  const exclusionLocked = !!confirmed || awardsFinalized;
  const lockReason = awardsFinalized
    ? "시상이 최종 확정되어 제외 목록을 변경할 수 없습니다."
    : confirmed
    ? "이 퀘스트는 1위가 확정되어 제외 목록을 변경할 수 없습니다. 먼저 확정을 취소하세요."
    : null;

  const questExclusions = (review?.exclusions ?? []).filter((x) => x.questKey === questKey);
  const activeAttemptIds = new Set(
    questExclusions.filter((x) => x.attemptId != null).map((x) => x.attemptId as number)
  );
  const activeUserIds = new Set(
    questExclusions.filter((x) => x.attemptId == null).map((x) => x.userId)
  );

  // 조정 순위 1위: rank 1 우선, 없으면 보정 점수가 있는 첫 행
  const adjustedRanking = (quest?.ranking ?? []).filter((r) => r.adjustedScore != null);
  const currentTop =
    adjustedRanking.find((r) => r.rank === 1) ?? adjustedRanking[0] ?? null;

  const confirmedCount = review ? review.quests.filter((q) => q.confirmed != null).length : 0;

  /* 액션 */
  const askReason = (): string | null => {
    const input = window.prompt(
      `제외 사유를 입력하세요 (${REASON_MIN}~${REASON_MAX}자)`,
      ""
    );
    if (input == null) return null;
    const reason = input.trim();
    if (reason.length < REASON_MIN || reason.length > REASON_MAX) {
      setError(`사유는 ${REASON_MIN}~${REASON_MAX}자여야 합니다.`);
      return null;
    }
    return reason;
  };

  const excludeAttempt = async (row: SuspicionRow, attemptId: number) => {
    if (exclusionLocked) return;
    const reason = askReason();
    if (!reason) return;
    await runMutation(
      () =>
        reviewApi.createExclusion(eventId, {
          questKey,
          userId: row.userId,
          attemptId,
          reason,
        }),
      `시도 #${attemptId} 제외 완료`
    );
  };

  const excludeUser = async (row: SuspicionRow) => {
    if (exclusionLocked) return;
    const reason = askReason();
    if (!reason) return;
    if (
      !window.confirm(
        `${nickWithName(row.nickname, row.name)} 님을 ${questTitle}에서 제외합니다.\n\n사유: ${reason}\n\n이 사용자의 모든 시도가 순위에서 빠집니다. 계속하시겠습니까?`
      )
    )
      return;
    await runMutation(
      () => reviewApi.createExclusion(eventId, { questKey, userId: row.userId, reason }),
      `사용자 제외 완료`
    );
  };

  const manualExcludeAttempt = async () => {
    if (exclusionLocked) return;
    const id = Number(manualAttemptId.trim());
    if (!Number.isInteger(id) || id <= 0) {
      setError("시도 ID는 양의 정수여야 합니다.");
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    let detail: AttemptAuditDetail;
    try {
      detail = await timeRoomAdminApi.getAttemptDetail(eventId, id);
    } catch (e) {
      setBusy(false);
      setError(e instanceof Error ? e.message : "시도 조회 실패");
      return;
    }
    setBusy(false);
    if (detail.questKey !== questKey) {
      setError(`시도 #${id}은(는) ${detail.questKey} 퀘스트의 시도입니다. 선택한 퀘스트와 다릅니다.`);
      return;
    }
    const reason = askReason();
    if (!reason) return;
    await runMutation(
      () =>
        reviewApi.createExclusion(eventId, {
          questKey,
          userId: detail.userId,
          attemptId: id,
          reason,
        }),
      `시도 #${id} 제외 완료`
    );
    setManualAttemptId("");
  };

  const restoreExclusion = async (x: ExclusionRow) => {
    if (exclusionLocked) return;
    if (!window.confirm(`제외 #${x.id}를 복구하시겠습니까?`)) return;
    await runMutation(() => reviewApi.deleteExclusion(eventId, x.id), `제외 #${x.id} 복구 완료`);
  };

  const confirmTop = async () => {
    if (!currentTop) return;
    const msg =
      `${questTitle} 1위를 확정합니다.\n\n` +
      `${nickWithName(currentTop.nickname, currentTop.name)} · 보정 점수 ${fmtScore(currentTop.adjustedScore)}\n\n` +
      `확정 후 제외 목록 변경이 잠깁니다. 계속하시겠습니까?`;
    if (!window.confirm(msg)) return;
    await runMutation(() => reviewApi.confirmQuest(eventId, questKey), `${questTitle} 1위 확정 완료`);
  };

  const unconfirmTop = async () => {
    if (!window.confirm(`${questTitle} 1위 확정을 취소하시겠습니까?`)) return;
    await runMutation(() => reviewApi.unconfirmQuest(eventId, questKey), `${questTitle} 확정 취소 완료`);
  };

  const toggleRow = async (row: SuspicionRow) => {
    if (expandedUser === row.userId) {
      setExpandedUser(null);
      setAuditDetail(null);
      return;
    }
    setExpandedUser(row.userId);
    setAuditDetail(null);
  };

  const openAudit = async (attemptId: number) => {
    setAuditLoadingId(attemptId);
    setAuditDetail(null);
    try {
      const d = await timeRoomAdminApi.getAttemptDetail(eventId, attemptId);
      setAuditDetail(d);
    } catch (e) {
      setError(e instanceof Error ? e.message : "시도 감사 조회 실패");
    } finally {
      setAuditLoadingId(null);
    }
  };

  const disabled = busy || loading;

  return (
    <div className="space-y-6">
      {/* 상단 상태 */}
      {review && (
        <div className="flex flex-wrap gap-2 text-xs">
          <span className={`px-2 py-1 rounded ${review.eventEnded ? "bg-gray-100 text-gray-700" : "bg-yellow-100 text-yellow-800"}`}>
            {review.eventEnded ? "이벤트 종료" : "이벤트 진행 중 (1위 확정 불가)"}
          </span>
          <span className="px-2 py-1 rounded bg-green-100 text-green-800">확정 {confirmedCount}/4</span>
          {review.awardsFinalized && (
            <span className="px-2 py-1 rounded bg-blue-100 text-blue-800">시상 최종 확정됨 (변경 잠금)</span>
          )}
        </div>
      )}

      {error && (
        <div role="alert" className="p-3 bg-red-100 border border-red-400 text-red-700 rounded text-sm break-words">
          {error}
          <button onClick={() => setError(null)} className="ml-2 underline text-xs">닫기</button>
        </div>
      )}
      {notice && (
        <div className="p-3 bg-blue-50 border border-blue-300 text-blue-800 rounded text-sm">{notice}</div>
      )}
      {loading && <p className="text-sm text-gray-500">불러오는 중...</p>}

      {/* 1. 퀘스트 선택 */}
      <section>
        <h3 className="text-base font-bold mb-2">퀘스트 선택</h3>
        <div className="flex flex-wrap gap-2">
          {QUEST_KEYS.map((k) => {
            const q = review?.quests.find((x) => x.questKey === k);
            const isSel = questKey === k;
            return (
              <button
                key={k}
                onClick={() => setQuestKey(k)}
                disabled={busy}
                className={`px-3 py-1.5 text-sm rounded border ${
                  isSel
                    ? "bg-green-600 text-white border-green-600"
                    : "bg-white text-gray-700 border-gray-300 hover:bg-gray-50"
                }`}
              >
                {q?.title || FALLBACK_TITLE[k]}
                {q?.confirmed ? " ✓" : ""}
              </button>
            );
          })}
        </div>
        <p className="text-xs text-gray-500 mt-2">
          현재 퀘스트: {questTitle} · 제외 방식: {mode === "ATTEMPT" ? "시도 단위" : "사용자 단위"}
        </p>
      </section>

      {/* 2. 의심 목록 */}
      <section>
        <div className="flex items-center justify-between mb-2">
          <h3 className="text-base font-bold">의심 목록</h3>
          <button
            onClick={() => loadSuspicion(questKey)}
            disabled={disabled}
            className="px-3 py-1 text-xs bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
          >
            새로고침
          </button>
        </div>
        {suspicion && (
          <p className="text-xs text-gray-500 mb-2">생성 시각: {fmtDate(suspicion.generatedAt)}</p>
        )}
        {!suspicion ? (
          <div className="text-sm text-gray-500 p-3 border border-dashed border-gray-300 rounded">
            불러오는 중이거나 데이터가 없습니다.
          </div>
        ) : suspicion.rows.length === 0 ? (
          <div className="text-sm text-gray-500 p-3 border border-dashed border-gray-300 rounded">
            의심 대상이 없습니다.
          </div>
        ) : (
          <div className="space-y-2">
            {suspicion.rows.map((row) => {
              const expanded = expandedUser === row.userId;
              const userExcludedAlready = activeUserIds.has(row.userId);
              return (
                <div
                  key={row.userId}
                  className={`p-3 rounded border ${
                    row.level === "HIGH"
                      ? "bg-red-50 border-red-300"
                      : row.level === "MEDIUM"
                      ? "bg-amber-50 border-amber-300"
                      : "bg-gray-50 border-gray-200"
                  }`}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2 text-sm min-w-0">
                      <LevelBadge level={row.level} />
                      <span className="font-semibold break-all">{nickWithName(row.nickname, row.name)}</span>
                      <span className="text-xs text-gray-600">
                        최고 {fmtScore(row.bestScore)} · 시도 {row.attemptCount}회
                      </span>
                    </div>
                    <div className="flex gap-2">
                      {mode === "USER" && (
                        userExcludedAlready ? (
                          <span className="text-xs px-2 py-1 text-gray-500">사용자 제외됨</span>
                        ) : (
                          <button
                            onClick={() => excludeUser(row)}
                            disabled={disabled || exclusionLocked}
                            className="px-2 py-1 text-xs bg-red-600 text-white rounded hover:bg-red-700 disabled:bg-gray-400"
                          >
                            사용자 제외
                          </button>
                        )
                      )}
                      <button
                        onClick={() => toggleRow(row)}
                        className="px-2 py-1 text-xs bg-blue-600 text-white rounded hover:bg-blue-700"
                      >
                        {expanded ? "접기" : "상세"}
                      </button>
                    </div>
                  </div>

                  {row.reasons.length > 0 && (
                    <ul className="mt-2 list-disc pl-5 text-xs text-gray-700 space-y-0.5">
                      {row.reasons.map((r, i) => (
                        <li key={i} className="break-words">{r}</li>
                      ))}
                    </ul>
                  )}

                  {expanded && (
                    <div className="mt-3 space-y-2">
                      {row.flaggedAttempts.length === 0 && (
                        <p className="text-xs text-gray-500">플래그된 시도가 없습니다.</p>
                      )}
                      {row.flaggedAttempts.map((fa) => {
                        const attemptExcluded = activeAttemptIds.has(fa.attemptId);
                        return (
                          <div key={fa.attemptId} className="p-2 bg-white rounded border border-gray-200">
                            <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                              <span>
                                시도 #{fa.attemptId} · 점수 {fmtScore(fa.score)} · {fmtDate(fa.submittedAt)}
                              </span>
                              <div className="flex gap-2">
                                <button
                                  onClick={() => openAudit(fa.attemptId)}
                                  disabled={auditLoadingId === fa.attemptId}
                                  className="px-2 py-1 bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
                                >
                                  {auditLoadingId === fa.attemptId ? "불러오는 중..." : "전체 감사"}
                                </button>
                                {mode === "ATTEMPT" &&
                                  (attemptExcluded ? (
                                    <span className="px-2 py-1 text-gray-500">제외됨</span>
                                  ) : (
                                    <button
                                      onClick={() => excludeAttempt(row, fa.attemptId)}
                                      disabled={disabled || exclusionLocked}
                                      className="px-2 py-1 bg-red-600 text-white rounded hover:bg-red-700 disabled:bg-gray-400"
                                    >
                                      이 시도 제외
                                    </button>
                                  ))}
                              </div>
                            </div>
                            {fa.flags.length > 0 && (
                              <div className="mt-1 flex flex-wrap gap-1">
                                {fa.flags.map((f) => (
                                  <span key={f} className="text-xs px-2 py-0.5 rounded bg-red-600 text-white">
                                    {f}
                                  </span>
                                ))}
                              </div>
                            )}
                            {fa.evidence && Object.keys(fa.evidence).length > 0 && (
                              <pre className="mt-1 text-xs bg-gray-900 text-gray-100 p-2 rounded overflow-x-auto max-h-40">
                                {JSON.stringify(fa.evidence, null, 2)}
                              </pre>
                            )}
                            {auditDetail && auditDetail.attemptId === fa.attemptId && (
                              <pre className="mt-1 text-xs bg-gray-900 text-gray-100 p-2 rounded overflow-x-auto max-h-96">
                                {auditDetail.audit == null
                                  ? "감사 데이터가 없습니다 (구버전 시도)."
                                  : JSON.stringify(auditDetail.audit, null, 2)}
                              </pre>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </section>

      {/* 3. 제외 관리 */}
      <section>
        <h3 className="text-base font-bold mb-2">제외 관리 · {questTitle}</h3>
        {lockReason && (
          <p className="text-xs text-orange-700 bg-orange-50 border border-orange-200 rounded p-2 mb-2">
            {lockReason}
          </p>
        )}
        {mode === "ATTEMPT" && (
          <div className="flex flex-wrap items-center gap-2 mb-3">
            <input
              type="number"
              inputMode="numeric"
              min={1}
              value={manualAttemptId}
              onChange={(e) => setManualAttemptId(e.target.value)}
              placeholder="시도 ID 직접 입력"
              disabled={exclusionLocked || busy}
              className="w-40 px-3 py-1.5 border border-gray-300 rounded text-sm disabled:bg-gray-100"
            />
            <button
              onClick={manualExcludeAttempt}
              disabled={exclusionLocked || busy || manualAttemptId.trim() === ""}
              className="px-3 py-1.5 text-sm bg-red-600 text-white rounded hover:bg-red-700 disabled:bg-gray-400"
            >
              시도 제외
            </button>
          </div>
        )}
        {questExclusions.length === 0 ? (
          <div className="text-sm text-gray-500 p-3 border border-dashed border-gray-300 rounded">
            활성 제외가 없습니다.
          </div>
        ) : (
          <div className="space-y-2">
            {questExclusions.map((x) => (
              <div
                key={x.id}
                className="flex flex-wrap items-center justify-between gap-2 p-2 bg-gray-50 border border-gray-200 rounded text-xs"
              >
                <div className="min-w-0 break-words">
                  <span className="font-semibold">
                    {x.attemptId != null ? `시도 #${x.attemptId}` : "사용자 전체"}
                  </span>{" "}
                  · {nickWithName(x.nickname, x.name)}
                  {x.attemptScore != null && <> · 점수 {x.attemptScore}</>}
                  <div className="text-gray-600">사유: {x.reason}</div>
                  <div className="text-gray-400">{fmtDate(x.createdAt)}</div>
                </div>
                <button
                  onClick={() => restoreExclusion(x)}
                  disabled={exclusionLocked || busy}
                  className="px-2 py-1 bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-100 disabled:text-gray-400"
                >
                  복구
                </button>
              </div>
            ))}
          </div>
        )}
      </section>

      {/* 4. 보정 순위 + 1위 확정 */}
      <section>
        <h3 className="text-base font-bold mb-2">보정 순위 · {questTitle}</h3>

        <div className="p-3 mb-3 border rounded bg-white space-y-2">
          {confirmed ? (
            <>
              <div className="text-sm">
                <span className="font-semibold text-green-700">1위 확정됨</span>{" "}
                · {nickWithName(confirmed.firstNickname, confirmed.firstName)} · 점수{" "}
                {fmtScore(confirmed.firstScore)}
              </div>
              <div className="text-xs text-gray-600">
                확정 시각 {fmtDate(confirmed.confirmedAt)} · 확정자 {confirmed.confirmedBy != null ? `#${confirmed.confirmedBy}` : "-"}
              </div>
              {confirmed.stale && (
                <div className="text-xs p-2 rounded bg-amber-100 border border-amber-400 text-amber-800">
                  확정 이후 점수 또는 제외가 바뀌었습니다 (stale). 현재 보정 순위와 다를 수 있으니 확인 후 다시 확정하세요.
                </div>
              )}
              <button
                onClick={unconfirmTop}
                disabled={disabled || awardsFinalized}
                title={awardsFinalized ? "시상이 최종 확정되어 취소할 수 없습니다." : undefined}
                className="px-3 py-1.5 text-sm bg-gray-600 text-white rounded hover:bg-gray-700 disabled:bg-gray-400"
              >
                확정 취소
              </button>
              {awardsFinalized && (
                <p className="text-xs text-gray-500">시상 최종 확정 후에는 확정 취소가 불가합니다.</p>
              )}
            </>
          ) : (
            <>
              <div className="text-sm">
                현재 보정 1위:{" "}
                {currentTop ? (
                  <span className="font-semibold">
                    {nickWithName(currentTop.nickname, currentTop.name)} · 보정 점수{" "}
                    {fmtScore(currentTop.adjustedScore)}
                  </span>
                ) : (
                  <span className="text-gray-500">없음</span>
                )}
              </div>
              <button
                onClick={confirmTop}
                disabled={disabled || !currentTop || awardsFinalized}
                title={awardsFinalized ? "시상이 최종 확정되어 변경할 수 없습니다." : undefined}
                className="px-3 py-1.5 text-sm bg-green-600 text-white rounded hover:bg-green-700 disabled:bg-gray-400"
              >
                1위 확정
              </button>
              {!review?.eventEnded && (
                <p className="text-xs text-orange-700">이벤트 종료 전에는 서버가 확정을 거부합니다.</p>
              )}
            </>
          )}
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-sm border-collapse border border-gray-300">
            <thead className="bg-gray-100">
              <tr>
                <th className="border border-gray-300 px-2 py-1 text-left">순위</th>
                <th className="border border-gray-300 px-2 py-1 text-left">사용자</th>
                <th className="border border-gray-300 px-2 py-1 text-left">점수 (원래 → 보정)</th>
              </tr>
            </thead>
            <tbody>
              {(quest?.ranking ?? []).map((r, idx) => {
                const dropped = r.adjustedScore == null;
                return (
                  <tr key={r.userId} className={idx % 2 === 0 ? "bg-white" : "bg-gray-50"}>
                    <td className="border border-gray-300 px-2 py-1">{r.rank ?? "-"}</td>
                    <td className="border border-gray-300 px-2 py-1 break-all">
                      {nickWithName(r.nickname, r.name)}
                      {r.userExcluded && (
                        <span className="ml-1 text-[10px] px-1 py-0.5 rounded bg-red-600 text-white">사용자 제외</span>
                      )}
                      {r.excludedAttempts > 0 && (
                        <span className="ml-1 text-[10px] px-1 py-0.5 rounded bg-orange-500 text-white">
                          시도 {r.excludedAttempts}건 제외
                        </span>
                      )}
                    </td>
                    <td className="border border-gray-300 px-2 py-1 whitespace-nowrap">
                      {fmtScore(r.originalScore)} → {dropped ? <span className="text-gray-500">제외됨</span> : fmtScore(r.adjustedScore)}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
          {(quest?.ranking ?? []).length === 0 && (
            <div className="text-sm text-gray-500 p-3">순위 데이터가 없습니다.</div>
          )}
        </div>
      </section>

      {/* 5. 전체 보정 순위 + 시상 안내 */}
      <section>
        <h3 className="text-base font-bold mb-2">종합 보정 순위</h3>
        <div className="p-3 mb-3 bg-blue-50 border border-blue-200 rounded text-xs text-blue-900 space-y-1">
          <div>
            퀘스트 1위 확정 진행: <b>{confirmedCount}/4</b>
            {review?.allConfirmed ? " (모두 확정됨)" : ""}
          </div>
          <div>
            최종 시상 확정은 <b>결과/미리보기</b> 탭의 <b>시상 확정</b> 버튼에서 진행합니다. 4개 퀘스트가 모두 1위 확정된 뒤에만 가능합니다.
          </div>
          {onGoResults && (
            <button onClick={onGoResults} className="underline text-blue-800">
              결과/미리보기 탭으로 이동
            </button>
          )}
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm border-collapse border border-gray-300">
            <thead className="bg-gray-100">
              <tr>
                <th className="border border-gray-300 px-2 py-1 text-left">순위</th>
                <th className="border border-gray-300 px-2 py-1 text-left">사용자</th>
                <th className="border border-gray-300 px-2 py-1 text-left">합계 (원래 → 보정)</th>
              </tr>
            </thead>
            <tbody>
              {(review?.overall ?? []).map((r, idx) => (
                <tr key={r.userId} className={idx % 2 === 0 ? "bg-white" : "bg-gray-50"}>
                  <td className="border border-gray-300 px-2 py-1">{r.rank ?? "-"}</td>
                  <td className="border border-gray-300 px-2 py-1 break-all">{nickWithName(r.nickname, r.name)}</td>
                  <td className="border border-gray-300 px-2 py-1 whitespace-nowrap">
                    {fmtScore(r.originalTotal)} → {r.adjustedTotal == null ? <span className="text-gray-500">제외됨</span> : fmtScore(r.adjustedTotal)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {(review?.overall ?? []).length === 0 && (
            <div className="text-sm text-gray-500 p-3">종합 데이터가 없습니다.</div>
          )}
        </div>
      </section>

      {/* 6. 덕담 AI 채점 (헤더는 패널 내부) */}
      <section>
        <TimeRoomWishGradesPanel eventId={eventId} />
      </section>

      {/* 7. 베스트 덕담 순위 (실명, 공개 낭독용) */}
      <section>
        <TimeRoomBestWishesPanel eventId={eventId} />
      </section>
    </div>
  );
}
