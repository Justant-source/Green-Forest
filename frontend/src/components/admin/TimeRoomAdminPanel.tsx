"use client";

import { useCallback, useEffect, useState } from "react";
import { nickWithName } from "@/lib/displayName";
import {
  timeRoomAdminApi,
  TimeRoomAwardPreview,
  FinalizeAwardsResponse,
  AwardChecklistDto,
  UserDto,
} from "@/lib/timeroom/adminApi";
import { BASE_URL, authHeaders } from "@/lib/events/api";

type TabView = "results" | "checklist" | "entries" | "nonentrants";

interface EventInfo {
  id: number;
  title: string;
  type: string;
}

export default function TimeRoomAdminPanel() {
  const [events, setEvents] = useState<EventInfo[]>([]);
  const [eventId, setEventId] = useState<number | null>(null);
  const [tab, setTab] = useState<TabView>("results");
  const [results, setResults] = useState<TimeRoomAwardPreview[]>([]);
  const [awards, setAwards] = useState<AwardChecklistDto[]>([]);
  const [nonEntrants, setNonEntrants] = useState<UserDto[]>([]);
  const [finalizeResponse, setFinalizeResponse] = useState<FinalizeAwardsResponse | null>(null);
  const [addingUserId, setAddingUserId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [eventsLoading, setEventsLoading] = useState(false);

  const loadTimeRoomEvents = useCallback(async () => {
    setEventsLoading(true);
    try {
      const response = await fetch(`${BASE_URL}/api/admin/events`, {
        method: "GET",
        headers: authHeaders(),
      });
      if (!response.ok) throw new Error("이벤트 로드 실패");
      const allEvents = await response.json();
      // TIME_ROOM 타입 이벤트만 필터링
      const timeRoomEvents = allEvents.filter((e: EventInfo) => e.type === "TIME_ROOM");
      setEvents(timeRoomEvents);
      if (timeRoomEvents.length > 0) {
        setEventId(timeRoomEvents[0].id);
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

  useEffect(() => {
    if (!eventId) return;
    if (tab === "results") loadResults();
    else if (tab === "checklist") loadAwards();
    else if (tab === "nonentrants") loadNonEntrants();
  }, [tab, eventId, loadResults, loadAwards, loadNonEntrants]);

  const handleFinalize = async () => {
    if (!eventId) return;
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

  const handleToggleDelivered = async (awardId: number) => {
    if (!eventId) return;
    setBusy(true);
    setError(null);
    try {
      await timeRoomAdminApi.toggleDelivered(eventId, awardId);
      await loadAwards();
    } catch (e) {
      setError(e instanceof Error ? e.message : "배송 상태 업데이트 실패");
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
      <div className="flex gap-2 mb-4 border-b">
        {(["results", "checklist", "entries", "nonentrants"] as const).map((t) => (
          <button
            key={t}
            onClick={() => setTab(t)}
            className={`px-4 py-2 font-medium ${
              tab === t
                ? "text-green-600 border-b-2 border-green-600"
                : "text-gray-600 hover:text-gray-900"
            }`}
            disabled={busy}
          >
            {t === "results" && "결과/미리보기"}
            {t === "checklist" && "지급 체크"}
            {t === "entries" && "참가자"}
            {t === "nonentrants" && "미입장자"}
          </button>
        ))}
      </div>

      {/* 결과/미리보기 탭 */}
      {tab === "results" && (
        <div>
          <div className="mb-4 flex gap-2">
            <button
              onClick={handleFinalize}
              disabled={busy}
              className="px-4 py-2 bg-green-600 text-white rounded hover:bg-green-700 disabled:bg-gray-400"
            >
              {busy ? "처리 중..." : "시상 확정"}
            </button>
            <button
              onClick={loadResults}
              disabled={busy}
              className="px-4 py-2 bg-gray-200 text-gray-800 rounded hover:bg-gray-300 disabled:bg-gray-400"
            >
              새로고침
            </button>
          </div>

          {finalizeResponse && (
            <div className="p-3 mb-4 bg-blue-100 border border-blue-400 text-blue-700 rounded">
              확정 완료: 총 {finalizeResponse.totalAwards}건 (1등: {finalizeResponse.firstPlaceCount},
              2등: {finalizeResponse.secondPlaceCount}, 참가상: {finalizeResponse.participantCount})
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

      {/* 지급 체크 탭 */}
      {tab === "checklist" && (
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

          <div className="overflow-x-auto">
            <table className="w-full text-sm border-collapse border border-gray-300">
              <thead className="bg-gray-100">
                <tr>
                  <th className="border border-gray-300 px-2 py-1">사용자</th>
                  <th className="border border-gray-300 px-2 py-1">등급</th>
                  <th className="border border-gray-300 px-2 py-1">퀘스트</th>
                  <th className="border border-gray-300 px-2 py-1">지급</th>
                </tr>
              </thead>
              <tbody>
                {awards.map((a, idx) => (
                  <tr key={a.id} className={idx % 2 === 0 ? "bg-white" : "bg-gray-50"}>
                    <td className="border border-gray-300 px-2 py-1">
                      {nickWithName(a.userNickname, a.userName)}
                    </td>
                    <td className="border border-gray-300 px-2 py-1">{a.tierLabel}</td>
                    <td className="border border-gray-300 px-2 py-1">{a.questKey || "-"}</td>
                    <td className="border border-gray-300 px-2 py-1 text-center">
                      <input
                        type="checkbox"
                        checked={a.delivered}
                        onChange={() => handleToggleDelivered(a.id)}
                        disabled={busy}
                        className="cursor-pointer"
                      />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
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
            총 {awards.filter((a) => a.tierLabel === "참가상").length}명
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
                  .filter((a) => a.tierLabel === "참가상")
                  .map((a, idx) => (
                    <tr key={a.id} className={idx % 2 === 0 ? "bg-white" : "bg-gray-50"}>
                      <td className="border border-gray-300 px-2 py-1">
                        {nickWithName(a.userNickname, a.userName)}
                      </td>
                      <td className="border border-gray-300 px-2 py-1 text-xs text-gray-600">
                        {a.deliveredAt ? new Date(a.deliveredAt).toLocaleString("ko-KR") : "-"}
                      </td>
                    </tr>
                  ))}
              </tbody>
            </table>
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
        </>
      )}
    </div>
  );
}
