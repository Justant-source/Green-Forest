"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { BASE_URL, authHeaders } from "@/lib/events/api";

/*
 * 베스트 덕담 순위 (관리자 전용, 행사장에서 공개 낭독용).
 * 데이터: GET /admin/time-room/{eventId}/wishes/grades (실명 포함). 새 API 없음.
 * 순위: 점수(150 + 유효 가산) 내림차순 → 기준 단계 합 내림차순 → 먼저 보낸 순. 같은 점수는 같은 순위.
 * 제외: 채점 전(대기·채점 중·실패이면서 수동 가산 없음), 게이트 위반, 중복.
 */

interface Criterion {
  level?: number;
  pass?: boolean;
}

interface Verdict {
  gate?: { violation?: boolean };
  duplicate?: { isDuplicate?: boolean };
  episode?: Criterion;
  specific?: Criterion;
  impact?: Criterion;
  tailoredWish?: Criterion;
}

interface GradeItem {
  wishId: number;
  fromName: string | null;
  fromNickname: string;
  toName: string | null;
  toNickname: string;
  message: string;
  createdAt: string | null;
  aiStatus: string | null;
  overrideBonus: number | null;
  points: number | null;
  detail: Verdict | null;
}

interface RankedWish extends GradeItem {
  rank: number;
  score: number;
}

const BASE_POINTS = 150;
const TOP_OPTIONS = [5, 10, 20, 0] as const; // 0 = 전체

function levelOf(c?: Criterion): number {
  if (!c) return 0;
  if (typeof c.level === "number") return Math.max(0, Math.min(3, c.level));
  return c.pass ? 3 : 0;
}

function levelSum(d: Verdict | null): number {
  if (!d) return 0;
  return levelOf(d.episode) + levelOf(d.specific) + levelOf(d.impact) + levelOf(d.tailoredWish);
}

function displayName(name: string | null, nickname: string): string {
  return name && name.trim() ? name.trim() : nickname;
}

/** "김가람 님이 → 이나래 님에게" */
function header(w: GradeItem): string {
  return `${displayName(w.fromName, w.fromNickname)} 님이 → ${displayName(w.toName, w.toNickname)} 님에게`;
}

function rankWishes(items: GradeItem[]): RankedWish[] {
  const eligible = items.filter((w) => {
    const graded = w.aiStatus === "DONE" || w.overrideBonus != null;
    if (!graded) return false;
    if (w.overrideBonus == null && (w.detail?.gate?.violation || w.detail?.duplicate?.isDuplicate)) return false;
    return true;
  });
  const sorted = eligible
    .map((w) => ({ w, score: w.points ?? BASE_POINTS, lv: levelSum(w.detail) }))
    .sort(
      (a, b) =>
        b.score - a.score ||
        b.lv - a.lv ||
        (a.w.createdAt ?? "").localeCompare(b.w.createdAt ?? "") ||
        a.w.wishId - b.w.wishId,
    );
  const out: RankedWish[] = [];
  sorted.forEach((x, i) => {
    const rank = i > 0 && sorted[i - 1].score === x.score ? out[i - 1].rank : i + 1;
    out.push({ ...x.w, rank, score: x.score });
  });
  return out;
}

export default function TimeRoomBestWishesPanel({ eventId }: { eventId: number }) {
  const [items, setItems] = useState<GradeItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [top, setTop] = useState<number>(10);
  const [bigText, setBigText] = useState(false);
  const [copied, setCopied] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await fetch(`${BASE_URL}/admin/time-room/${eventId}/wishes/grades`, {
        cache: "no-store",
        headers: authHeaders(false),
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const body = await res.json();
      setItems(Array.isArray(body?.items) ? body.items : []);
    } catch (e) {
      setError(`베스트 감사를 불러오지 못했습니다. (${e instanceof Error ? e.message : "오류"})`);
    } finally {
      setLoading(false);
    }
  }, [eventId]);

  useEffect(() => {
    load();
  }, [load]);

  const ranked = useMemo(() => rankWishes(items), [items]);
  const shown = top === 0 ? ranked : ranked.slice(0, top);

  const shareText = useMemo(
    () =>
      shown
        .map((w) => `${w.rank}위 (${w.score}점) ${header(w)}\n"${w.message}"`)
        .join("\n\n"),
    [shown],
  );

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(shareText);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      setError("복사에 실패했습니다. 아래 글을 직접 선택해 복사해 주세요.");
    }
  };

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-base font-bold">베스트 감사 (공개 낭독용)</h3>
        <div className="flex flex-wrap items-center gap-2 text-sm">
          <select
            className="border rounded px-2 py-1"
            value={top}
            onChange={(e) => setTop(Number(e.target.value))}
            aria-label="표시 개수"
          >
            {TOP_OPTIONS.map((n) => (
              <option key={n} value={n}>
                {n === 0 ? "전체" : `상위 ${n}개`}
              </option>
            ))}
          </select>
          <button className="border rounded px-2 py-1" onClick={() => setBigText((v) => !v)}>
            {bigText ? "기본 글씨" : "큰 글씨"}
          </button>
          <button className="border rounded px-2 py-1" onClick={load} disabled={loading}>
            {loading ? "불러오는 중..." : "새로고침"}
          </button>
          <button
            className="rounded px-2 py-1 bg-green-700 text-white disabled:opacity-50"
            onClick={copy}
            disabled={shown.length === 0}
          >
            {copied ? "복사됨" : "전체 복사"}
          </button>
        </div>
      </div>

      <p className="text-xs text-gray-500">
        실명이 그대로 나옵니다. 순위: 점수 → 기준 단계 합 → 먼저 보낸 순. 채점 전·게이트 위반·중복 감사는 빠집니다. 채점
        완료 {ranked.length}개.
      </p>

      {error && <div className="text-sm text-red-700">{error}</div>}

      {shown.length === 0 && !loading ? (
        <div className="text-sm text-gray-500">채점이 끝난 감사가 아직 없습니다.</div>
      ) : (
        <ol className="space-y-3">
          {shown.map((w) => (
            <li key={w.wishId} className="p-4 rounded-xl bg-green-50 ring-1 ring-green-200">
              <div className={`flex items-baseline justify-between gap-2 ${bigText ? "text-2xl" : "text-sm"}`}>
                <span className="font-bold text-green-900">
                  <span className="text-red-600 mr-2">{w.rank}위</span>
                  {header(w)}
                </span>
                <span className="font-extrabold text-green-700 whitespace-nowrap">{w.score}점</span>
              </div>
              <p
                className={`mt-2 whitespace-pre-wrap break-words text-gray-800 ${
                  bigText ? "text-3xl leading-relaxed" : "text-base"
                }`}
              >
                {w.message}
              </p>
            </li>
          ))}
        </ol>
      )}
    </div>
  );
}
