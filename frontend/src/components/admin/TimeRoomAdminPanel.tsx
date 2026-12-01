"use client";

import { useCallback, useEffect, useState } from "react";
import { nickWithName } from "@/lib/displayName";
import { formatKstDateTime, parseServerInstant } from "@/lib/datetime";
import {
  timeRoomAdminApi,
  TimeRoomAwardPreview,
  FinalizeAwardsResponse,
  AwardChecklistDto,
  UserDto,
  AttemptAuditRow,
  AttemptAuditDetail,
} from "@/lib/timeroom/adminApi";
import { BASE_URL, authHeaders } from "@/lib/events/api";
import TimeRoomReviewPanel from "@/components/admin/TimeRoomReviewPanel";

type TabView = "results" | "checklist" | "entries" | "nonentrants" | "attempts" | "review";

const AUDIT_QUEST_KEYS = ["MEMORY_CARDS", "STOP_WATCH", "NUMBER_GRID"] as const;

const QUEST_TITLE: Record<string, string> = {
  MEMORY_CARDS: "기억의 조각",
  STOP_WATCH: "초침 멈추기",
  NUMBER_GRID: "시간의 숫자판",
  GOOD_WORDS: "시간 속 감사",
  TERRITORY: "시간 조각 점령전",
};

/** "1등 호텔 숙박권", "2등 텀블러 (기억의 조각)", "3등 트리" */
function prizeText(a: AwardChecklistDto): string {
  const quest = a.questKey ? ` (${QUEST_TITLE[a.questKey] ?? a.questKey})` : "";
  return `${a.tierLabel} ${a.prizeName}${quest}`;
}

const DELIVERY_REFRESH_MS = 10_000;

const TIER_BADGE: Record<AwardChecklistDto["tier"], string> = {
  FIRST: "bg-amber-100 text-amber-800",
  SECOND: "bg-sky-100 text-sky-800",
  PARTICIPANT: "bg-emerald-100 text-emerald-800",
};

interface EventInfo {
  id: number;
  title: string;
  type: string;
  startAt?: string | null;
  endAt?: string | null;
}

/** 이벤트 종료 여부 (instant 비교). endAt 없으면 null(판단 불가 → 서버 판단에 맡김). */
function isEventEnded(endAt: string | null | undefined): boolean | null {
  if (!endAt) return null;
  const end = parseServerInstant(endAt);
  if (!end) return null;
  return Date.now() >= end.getTime();
}

function formatMs(ms: number | null): string {
  return ms == null ? "-" : `${(ms / 1000).toFixed(2)}s`;
}

export default function TimeRoomAdminPanel() {
  const [events, setEvents] = useState<EventInfo[]>([]);
  const [eventId, setEventId] = useState<number | null>(null);
  const [tab, setTab] = useState<TabView>("results");
  const [results, setResults] = useState<TimeRoomAwardPreview[]>([]);
  const [awards, setAwards] = useState<AwardChecklistDto[]>([]);
  const [deliveryTab, setDeliveryTab] = useState<"PENDING" | "DELIVERED">("PENDING");
  const [deliveries, setDeliveries] = useState<AwardChecklistDto[]>([]);
  const [deliveryMemo, setDeliveryMemo] = useState<Record<number, string>>({});
  const [nonEntrants, setNonEntrants] = useState<UserDto[]>([]);
  const [finalizeResponse, setFinalizeResponse] = useState<FinalizeAwardsResponse | null>(null);
  const [addingUserId, setAddingUserId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [eventsLoading, setEventsLoading] = useState(false);
  const [auditQuest, setAuditQuest] = useState<string>(AUDIT_QUEST_KEYS[0]);
  const [attempts, setAttempts] = useState<AttemptAuditRow[]>([]);
  const [expandedAttemptId, setExpandedAttemptId] = useState<number | null>(null);
  const [attemptDetail, setAttemptDetail] = useState<AttemptAuditDetail | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);

  const loadTimeRoomEvents = useCallback(async () => {
    setEventsLoading(true);
    try {
      // BASE_URL 은 이미 /api 로 끝난다. 관리자용 이벤트 목록 GET 은 없으므로 공개 목록(예정·진행·종료·채점)을 쓴다.
      const response = await fetch(`${BASE_URL}/events`, {
        method: "GET",
        headers: authHeaders(),
      });
      if (!response.ok) throw new Error("이벤트 로드 실패");
      const allEvents = await response.json();
      // TIME_ROOM 타입 이벤트만 필터링
      const timeRoomEvents = allEvents.filter((e: EventInfo) => e.type === "TIME_ROOM");
      setEvents(timeRoomEvents);
      if (timeRoomEvents.length > 0) {
        // 가장 최근(시작일 기준) 이벤트를 기본 선택. 시작일이 같거나 없으면 id 큰 쪽
        const latest = [...timeRoomEvents].sort((a: EventInfo, b: EventInfo) => {
          const sa = a.startAt ?? "";
          const sb = b.startAt ?? "";
          if (sa !== sb) return sa < sb ? 1 : -1;
          return b.id - a.id;
        })[0];
        setEventId(latest.id);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "이벤트 로드 실패");
    } finally {
      setEventsLoading(false);
    }
  }, []);

  useEffect(() => {
    loadTimeRoomEvents();
  }, [loadTimeRoomEvents]);

  const loadResults = useCallback(async () => {
    if (!eventId) return;
    try {
      const data = await timeRoomAdminApi.getResults(eventId);
      setResults(data.data.preview);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "결과 로드 실패");
    }
  }, [eventId]);

  const loadAwards = useCallback(async () => {
    if (!eventId) return;
    try {
      const data = await timeRoomAdminApi.getAwards(eventId);
      setAwards(data);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "시상 로드 실패");
    }
  }, [eventId]);

  const loadDeliveries = useCallback(async (status: "PENDING" | "DELIVERED") => {
    if (!eventId) return;
    try {
      setDeliveries(await timeRoomAdminApi.getAwards(eventId, status));
      setError(null);
    } catch (e) {
      // 일시적 폴링 오류로 목록을 비우지 않는다(이전 목록 유지 + 오류 표시)
      setError(e instanceof Error ? e.message : "수령 목록 로드 실패");
    }
  }, [eventId]);

  const loadNonEntrants = useCallback(async () => {
    if (!eventId) return;
    try {
      const data = await timeRoomAdminApi.getNonEntrants(eventId);
      setNonEntrants(data);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "미입장자 로드 실패");
    }
  }, [eventId]);

  const loadAttempts = useCallback(async () => {
    if (!eventId) return;
    try {
      const data = await timeRoomAdminApi.getAttempts(eventId, auditQuest, 50);
      setAttempts(data);
      setExpandedAttemptId(null);
      setAttemptDetail(null);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "시도 로드 실패");
    }
  }, [eventId, auditQuest]);

  useEffect(() => {
    if (!eventId) return;
    if (tab === "results") loadResults();
    else if (tab === "checklist") loadDeliveries(deliveryTab);
    else if (tab === "entries") loadAwards();
    else if (tab === "nonentrants") loadNonEntrants();
    else if (tab === "attempts") loadAttempts();
  }, [tab, eventId, deliveryTab, loadResults, loadAwards, loadDeliveries, loadNonEntrants, loadAttempts]);

  // 상품 수령 탭이 열려 있는 동안 10초마다 다시 불러온다(새 참여자 3등 자동 등록 반영). 브라우저 탭이 가려지면 쉰다.
  useEffect(() => {
    if (!eventId || tab !== "checklist") return;
    const id = window.setInterval(() => {
      if (document.visibilityState === "visible") loadDeliveries(deliveryTab);
    }, DELIVERY_REFRESH_MS);
    return () => window.clearInterval(id);
  }, [tab, eventId, deliveryTab, loadDeliveries]);

  const selectedEvent = events.find((e) => e.id === eventId);
  const endedState = isEventEnded(selectedEvent?.endAt);
  const finalizeBlocked = endedState === false;
  const endLabel = selectedEvent?.endAt
    ? formatKstDateTime(selectedEvent.endAt)
    : null;

  const handleFinalize = async () => {
    if (!eventId) return;
    const ok = window.confirm(
      `"${selectedEvent?.title ?? `이벤트 #${eventId}`}" 시상을 확정합니다.\n\n현재 점수 기준으로 1·2·3등 시상이 생성되며, 이후 변경하려면 재계산(force)이 필요합니다. 계속하시겠습니까?`
    );
    if (!ok) return;
    setBusy(true);
    setError(null);
    try {
      const resp = await timeRoomAdminApi.finalizeAwards(eventId);
      setFinalizeResponse(resp);
      await loadResults();
      await loadAwards();
    } catch (e) {
      setError(e instanceof Error ? e.message : "시상 확정 실패");
    } finally {
      setBusy(false);
    }
  };

  const handleForceFinalize = async () => {
    if (!eventId) return;
    const ok = window.confirm(
      "재계산(force)을 실행하면 기존 1등·2등 시상을 삭제하고 현재 점수 기준으로 다시 계산합니다. 3등(트리) 수령 기록은 유지됩니다.\n\n" +
        "1·2등 중 수령 완료된 상이 하나라도 있으면 서버가 거부하여 아무것도 삭제되지 않습니다.\n\n계속하시겠습니까?"
    );
    if (!ok) return;
    setBusy(true);
    setError(null);
    try {
      const resp = await timeRoomAdminApi.finalizeAwards(eventId, true);
      setFinalizeResponse(resp);
      await loadResults();
      await loadAwards();
    } catch (e) {
      setError(e instanceof Error ? e.message : "재계산 실패");
    } finally {
      setBusy(false);
    }
  };

  const handleToggleAttempt = async (attemptId: number) => {
    if (!eventId) return;
    if (expandedAttemptId === attemptId) {
      setExpandedAttemptId(null);
      setAttemptDetail(null);
      return;
    }
    setExpandedAttemptId(attemptId);
    setAttemptDetail(null);
    setDetailLoading(true);
    try {
      const detail = await timeRoomAdminApi.getAttemptDetail(eventId, attemptId);
      setAttemptDetail(detail);
    } catch (e) {
      setError(e instanceof Error ? e.message : "시도 상세 로드 실패");
      setExpandedAttemptId(null);
    } finally {
      setDetailLoading(false);
    }
  };

  const handleMarkDelivered = async (a: AwardChecklistDto) => {
    if (!eventId) return;
    if (!window.confirm(`${nickWithName(a.userNickname, a.userName)} → ${prizeText(a)}\n수령 완료로 처리할까요? (되돌릴 수 없어요)`)) return;
    setBusy(true);
    setError(null);
    try {
      await timeRoomAdminApi.markDelivered(eventId, a.id, deliveryMemo[a.id]);
      await loadDeliveries(deliveryTab);
    } catch (e) {
      setError(e instanceof Error ? e.message : "수령 처리 실패");
    } finally {
      setBusy(false);
    }
  };

  const handleAddEntry = async (userId: number) => {
    if (!eventId) return;
    setAddingUserId(userId);
    setBusy(true);
    setError(null);
    try {
      await timeRoomAdminApi.addEntry(eventId, userId);
      await loadNonEntrants();
    } catch (e) {
      setError(e instanceof Error ? e.message : "참가자 추가 실패");
    } finally {
      setBusy(false);
      setAddingUserId(null);
    }
  };

  return (
    <div className="p-4 bg-white rounded-lg border border-gray-200">
      <h2 className="text-lg font-bold mb-4">시간의 방 관리</h2>

      {/* 이벤트 선택 */}
      <div className="mb-4">
        <label className="block text-sm font-medium mb-2">이벤트 선택</label>
        <select
          value={eventId ?? ""}
          onChange={(e) => setEventId(Number(e.target.value))}
          disabled={eventsLoading}
          className="w-full px-3 py-2 border border-gray-300 rounded bg-white text-sm"
        >
          <option value="">이벤트를 선택하세요</option>
          {events.map((e) => (
            <option key={e.id} value={e.id}>
              {e.title}
            </option>
          ))}
        </select>
        {events.length === 0 && !eventsLoading && (
          <p className="text-sm text-gray-500 mt-2">사용 가능한 TIME_ROOM 이벤트가 없습니다.</p>
        )}
      </div>

      {!eventId && (
        <div className="p-4 bg-yellow-50 border border-yellow-200 text-yellow-700 rounded text-sm">
          이벤트를 선택해주세요.
        </div>
      )}

      {error && (
        <div className="p-3 mb-4 bg-red-100 border border-red-400 text-red-700 rounded">
          {error}
        </div>
      )}

      {!eventId ? null : (
        <>
      {/* 탭 */}
      <div className="flex gap-2 mb-4 border-b overflow-x-auto">
        {(["results", "checklist", "entries", "nonentrants", "attempts", "review"] as const).map((t) => (
          <button
            key={t}
            onClick={() => setTab(t)}
            className={`px-4 py-2 font-medium whitespace-nowrap ${
              tab === t
                ? "text-green-600 border-b-2 border-green-600"
                : "text-gray-600 hover:text-gray-900"
            }`}
            disabled={busy}
          >
            {t === "results" && "결과/미리보기"}
            {t === "checklist" && "상품 수령"}
            {t === "entries" && "참가자"}
            {t === "nonentrants" && "미입장자"}
            {t === "attempts" && "시도 감사"}
            {t === "review" && "봇 검토 · 1위 확정"}
          </button>
        ))}
      </div>

      {/* 결과/미리보기 탭 */}
      {tab === "results" && (
        <div>
          <div className="mb-2 flex flex-wrap gap-2">
            <button
              onClick={handleFinalize}
              disabled={busy || finalizeBlocked}
              className="px-4 py-2 bg-green-600 text-white rounded hover:bg-green-700 disabled:bg-gray-400"
            >
              {busy ? "처리 중..." : "시상 확정"}
            </button>
            <button
              onClick={handleForceFinalize}
              disabled={busy || finalizeBlocked}
              title="기존 시상을 삭제하고 다시 계산합니다 (지급 완료 건이 있으면 거부)"
              className="px-4 py-2 bg-orange-600 text-white rounded hover:bg-orange-700 disabled:bg-gray-400"
            >
              재계산(force)
            </button>
            <button
              onClick={loadResults}
              disabled={busy}
              className="px-4 py-2 bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
            >
              새로고침
            </button>
          </div>
          {finalizeBlocked ? (
            <p className="text-xs text-orange-700 mb-4">
              이벤트 종료({endLabel}) 후에 확정할 수 있어요. 미리보기는 언제든 볼 수 있어요.
            </p>
          ) : (
            <p className="text-xs text-gray-500 mb-4">
              재계산(force)은 기존 시상을 삭제하고 다시 계산합니다. 지급 완료 건이 있으면 서버가 거부합니다.
            </p>
          )}

          {finalizeResponse && (
            <div className="p-3 mb-4 bg-blue-100 border border-blue-400 text-blue-700 rounded">
              확정 완료: 총 {finalizeResponse.totalAwards}건 (1등: {finalizeResponse.firstPlaceCount},
              2등: {finalizeResponse.secondPlaceCount}, 3등: {finalizeResponse.participantCount})
            </div>
          )}

          <div className="overflow-x-auto">
            <table className="w-full text-sm border-collapse border border-gray-300">
              <thead className="bg-gray-100">
                <tr>
                  <th className="border border-gray-300 px-2 py-1">사용자</th>
                  <th className="border border-gray-300 px-2 py-1">등급</th>
                  <th className="border border-gray-300 px-2 py-1">퀘스트</th>
                </tr>
              </thead>
              <tbody>
                {results.map((r, idx) => (
                  <tr key={idx} className={idx % 2 === 0 ? "bg-white" : "bg-gray-50"}>
                    <td className="border border-gray-300 px-2 py-1">
                      {nickWithName(r.userNickname, r.userName)}
                    </td>
                    <td className="border border-gray-300 px-2 py-1">{r.tierLabel}</td>
                    <td className="border border-gray-300 px-2 py-1">{r.questKey || "-"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* 상품 수령 탭 (뽑기 당첨 수령 관리와 동일) */}
      {tab === "checklist" && (
        <div>
          <p className="text-xs text-gray-500 mb-3">
            3등(트리)은 한 번이라도 참여한 사람이 자동으로 수령 대상이 됩니다. 1·2등은 &lsquo;결과/미리보기&rsquo;에서 시상 확정을 해야 대상이 됩니다.
          </p>
          <div className="flex gap-2 mb-3">
            {(["PENDING", "DELIVERED"] as const).map((t) => (
              <button
                key={t}
                onClick={() => setDeliveryTab(t)}
                className={`px-3 py-1.5 rounded-full text-xs font-medium transition-colors ${
                  deliveryTab === t ? "bg-forest-500 text-white" : "bg-white border border-gray-300 text-gray-600 hover:bg-gray-50"
                }`}
              >
                {t === "PENDING" ? "미수령" : "수령완료"}
              </button>
            ))}
            <span className="ml-auto self-center text-xs text-gray-500">{deliveries.length}건 · 10초마다 자동 갱신</span>
            <button
              onClick={() => loadDeliveries(deliveryTab)}
              disabled={busy}
              className="px-3 py-1.5 rounded-full text-xs font-medium bg-white border border-gray-300 text-gray-600 hover:bg-gray-50 disabled:opacity-50"
            >
              새로고침
            </button>
          </div>
          {deliveries.length === 0 ? (
            <div className="text-center text-gray-400 text-sm py-6 bg-white rounded-xl border">
              {deliveryTab === "PENDING" ? "미수령 대상자가 없습니다" : "수령 완료 내역이 없습니다"}
            </div>
          ) : (
            <div className="space-y-2 max-w-2xl">
              {deliveries.map((d) => (
                <div key={d.id} className={`bg-white rounded-xl border border-gray-200 border-l-4 p-4 ${d.delivered ? "border-l-green-400" : "border-l-orange-400"}`}>
                  <div className="flex items-start justify-between gap-3 flex-wrap">
                    <div className="flex-1 min-w-0">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span className="font-semibold text-sm text-gray-800">{nickWithName(d.userNickname, d.userName)}</span>
                        <span className="text-gray-400 text-xs">→</span>
                        <span className={`text-xs px-2 py-0.5 rounded-full font-medium ${TIER_BADGE[d.tier]}`}>{prizeText(d)}</span>
                        <span className={`text-xs px-2 py-0.5 rounded-full font-medium ${d.delivered ? "bg-green-100 text-green-700" : "bg-orange-100 text-orange-700"}`}>
                          {d.delivered ? "수령완료" : "미수령"}
                        </span>
                      </div>
                      {(d.deliveredAt || d.deliveryMemo) && (
                        <div className="text-xs text-gray-400 mt-0.5">
                          {d.deliveredAt && <>전달완료 {formatKstDateTime(d.deliveredAt)}</>}
                          {d.deliveryMemo && <span className="ml-2 text-gray-500">메모: {d.deliveryMemo}</span>}
                        </div>
                      )}
                    </div>
                    {!d.delivered && (
                      <div className="flex items-center gap-2 shrink-0">
                        <input
                          type="text"
                          placeholder="메모 (선택)"
                          maxLength={255}
                          value={deliveryMemo[d.id] ?? ""}
                          onChange={(e) => setDeliveryMemo((prev) => ({ ...prev, [d.id]: e.target.value }))}
                          className="px-2 py-1 border border-gray-300 rounded-lg text-xs w-28 focus:outline-none focus:ring-1 focus:ring-forest-500"
                        />
                        <button
                          onClick={() => handleMarkDelivered(d)}
                          disabled={busy}
                          className="px-3 py-1.5 bg-green-500 text-white rounded-lg text-xs font-medium hover:bg-green-600 whitespace-nowrap disabled:bg-gray-400"
                        >
                          수령 완료
                        </button>
                      </div>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {/* 참가자 탭 */}
      {tab === "entries" && (
        <div>
          <div className="mb-4">
            <button
              onClick={loadAwards}
              disabled={busy}
              className="px-4 py-2 bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
            >
              새로고침
            </button>
          </div>

          <div className="text-xs text-gray-600 mb-4">
            총 {awards.filter((a) => a.tier === "PARTICIPANT").length}명
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-sm border-collapse border border-gray-300">
              <thead className="bg-gray-100">
                <tr>
                  <th className="border border-gray-300 px-2 py-1">사용자</th>
                  <th className="border border-gray-300 px-2 py-1">입장</th>
                </tr>
              </thead>
              <tbody>
                {awards
                  .filter((a) => a.tier === "PARTICIPANT")
                  .map((a, idx) => (
                    <tr key={a.id} className={idx % 2 === 0 ? "bg-white" : "bg-gray-50"}>
                      <td className="border border-gray-300 px-2 py-1">
                        {nickWithName(a.userNickname, a.userName)}
                      </td>
                      <td className="border border-gray-300 px-2 py-1 text-xs text-gray-600">
                        {a.deliveredAt ? formatKstDateTime(a.deliveredAt) : "-"}
                      </td>
                    </tr>
                  ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* 시도 감사 탭 */}
      {tab === "attempts" && (
        <div>
          <div className="mb-3 flex flex-wrap gap-2">
            {AUDIT_QUEST_KEYS.map((k) => (
              <button
                key={k}
                onClick={() => setAuditQuest(k)}
                disabled={busy}
                className={`px-3 py-1.5 text-sm rounded border ${
                  auditQuest === k
                    ? "bg-green-600 text-white border-green-600"
                    : "bg-white text-gray-700 border-gray-300 hover:bg-gray-50"
                }`}
              >
                {k}
              </button>
            ))}
            <button
              onClick={loadAttempts}
              disabled={busy}
              className="px-3 py-1.5 text-sm bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
            >
              새로고침
            </button>
          </div>

          <p className="text-xs text-gray-500 mb-3">
            점수 높은 순 상위 50건 (제출 완료 기준). 플래그: NOT_BEGUN(시작 미확인), CLIENT_GAP&gt;1.5s(서버-클라이언트 경과시간 차 1.5초 초과), NO_AUDIT(감사 기록 없음, 구버전 시도).
          </p>

          {attempts.length === 0 && (
            <div className="text-sm text-gray-500 p-3 border border-dashed border-gray-300 rounded">
              제출된 시도가 없습니다.
            </div>
          )}

          <div className="space-y-2">
            {attempts.map((a, idx) => {
              const flagged = a.flags.some((f) => f !== "NO_AUDIT");
              const expanded = expandedAttemptId === a.attemptId;
              return (
                <div
                  key={a.attemptId}
                  className={`p-3 rounded border ${
                    flagged ? "bg-red-50 border-red-300" : "bg-gray-50 border-gray-200"
                  }`}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="text-sm">
                      <span className="font-semibold">#{idx + 1}</span>{" "}
                      <span>{nickWithName(a.nickname, "")}</span>{" "}
                      <span className="text-xs text-gray-500">
                        시도 {a.attemptNo} · 점수 {a.score ?? "-"}
                      </span>
                    </div>
                    <button
                      onClick={() => handleToggleAttempt(a.attemptId)}
                      className="px-2 py-1 text-xs bg-blue-600 text-white rounded hover:bg-blue-700"
                    >
                      {expanded ? "원본 닫기" : "원본 보기"}
                    </button>
                  </div>

                  <div className="mt-2 flex flex-wrap gap-1">
                    {a.flags.length === 0 && (
                      <span className="text-xs px-2 py-0.5 rounded bg-green-100 text-green-700">정상</span>
                    )}
                    {a.flags.map((f) => (
                      <span
                        key={f}
                        className={`text-xs px-2 py-0.5 rounded font-medium ${
                          f === "NO_AUDIT"
                            ? "bg-gray-200 text-gray-700"
                            : "bg-red-600 text-white"
                        }`}
                      >
                        {f}
                      </span>
                    ))}
                  </div>

                  <div className="mt-2 grid grid-cols-2 sm:grid-cols-4 gap-x-3 gap-y-1 text-xs text-gray-600">
                    <div>서버 경과: {formatMs(a.serverElapsedMs)}</div>
                    <div>클라 경과: {formatMs(a.clientElapsedMs)}</div>
                    <div>발급→제출: {formatMs(a.issuedToSubmitMs)}</div>
                    <div>시작 확인: {a.begun == null ? "-" : a.begun ? "예" : "아니오"}</div>
                  </div>

                  {expanded && (
                    <div className="mt-2">
                      {detailLoading || !attemptDetail || attemptDetail.attemptId !== a.attemptId ? (
                        <p className="text-xs text-gray-500">불러오는 중...</p>
                      ) : attemptDetail.audit == null ? (
                        <p className="text-xs text-gray-500">감사 데이터가 없습니다 (구버전 시도).</p>
                      ) : (
                        <pre className="text-xs bg-gray-900 text-gray-100 p-2 rounded overflow-x-auto max-h-96">
                          {JSON.stringify(attemptDetail.audit, null, 2)}
                        </pre>
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* 미입장자 탭 */}
      {tab === "nonentrants" && (
        <div>
          <div className="mb-4">
            <button
              onClick={loadNonEntrants}
              disabled={busy}
              className="px-4 py-2 bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
            >
              새로고침
            </button>
          </div>

          <div className="text-xs text-gray-600 mb-4">총 {nonEntrants.length}명</div>

          <div className="space-y-2">
            {nonEntrants.map((u) => (
              <div key={u.id} className="flex items-center justify-between p-2 bg-gray-50 border border-gray-200 rounded">
                <span className="text-sm">{nickWithName(u.nickname, u.name)}</span>
                <button
                  onClick={() => handleAddEntry(u.id)}
                  disabled={busy || addingUserId === u.id}
                  className="px-2 py-1 text-xs bg-blue-600 text-white rounded hover:bg-blue-700 disabled:bg-gray-400"
                >
                  {addingUserId === u.id && busy ? "추가 중..." : "추가"}
                </button>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* 봇 검토 · 1위 확정 탭 */}
      {tab === "review" && (
        <TimeRoomReviewPanel
          key={eventId}
          eventId={eventId}
          onGoResults={() => setTab("results")}
        />
      )}
        </>
      )}
    </div>
  );
}
