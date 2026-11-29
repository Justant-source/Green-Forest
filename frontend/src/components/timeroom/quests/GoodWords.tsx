"use client";

import { useEffect, useState, useRef } from "react";
import { useParams } from "next/navigation";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { getToken } from "@/lib/auth";
import { QuestHeader, QuestStatBar, QuestGuide, QuestActions } from "./common";

interface WishTarget {
  id: number;
  nickname: string;
  alreadySent: boolean;
}

interface WishResponse {
  id: number;
  fromUserId: number;
  fromUserNickname: string;
  toUserId: number;
  toUserNickname: string;
  message: string;
  createdAt: string;
  readAt: string | null;
}

interface UnreadCountResponse {
  count: number;
}

const BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080/api";

function authHeaders(json = true): HeadersInit {
  const token = getToken();
  const h: Record<string, string> = {};
  if (json) h["Content-Type"] = "application/json";
  if (token) h["Authorization"] = `Bearer ${token}`;
  return h;
}

async function handle<T>(res: Response): Promise<T> {
  if (!res.ok) {
    let msg = "요청에 실패했습니다.";
    try {
      const body = await res.json();
      if (body?.message) msg = body.message;
    } catch {
      /* ignore */
    }
    throw new Error(msg);
  }
  if (res.status === 204) return undefined as unknown as T;
  return res.json() as Promise<T>;
}

function countNonWhitespace(str: string): number {
  return str.replace(/\s/g, "").length;
}

export default function GoodWords({ attempt, onClose }: QuestRunnerProps) {
  const params = useParams();
  const eventId = params.id as string;

  // 공통 상태
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>("");
  const [activeTab, setActiveTab] = useState<"send" | "receive">("send");

  // 보내기 탭
  const [targets, setTargets] = useState<WishTarget[]>([]);
  const [sentWishes, setSentWishes] = useState<WishResponse[]>([]);
  const [selectedTargetId, setSelectedTargetId] = useState<number | null>(null);
  const [message, setMessage] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [sendSuccess, setSendSuccess] = useState(false);

  // 받기 탭
  const [receivedWishes, setReceivedWishes] = useState<WishResponse[]>([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [expandedWishId, setExpandedWishId] = useState<number | null>(null);
  const [markingRead, setMarkingRead] = useState(false);
  const refreshIntervalRef = useRef<ReturnType<typeof setInterval> | null>(null);

  const maxWishes = 5;
  const sentCount = sentWishes.length;
  const currentScore = Math.min(sentCount * 200, 1000);

  // 초기 데이터 로드
  useEffect(() => {
    const fetchInitialData = async () => {
      try {
        setLoading(true);
        setError("");

        const [targetsRes, sentRes, receivedRes, unreadRes] = await Promise.all([
          fetch(`${BASE_URL}/time-room/${eventId}/wishes/targets`, {
            cache: "no-store",
            headers: authHeaders(),
          }),
          fetch(`${BASE_URL}/time-room/${eventId}/wishes/mine`, {
            cache: "no-store",
            headers: authHeaders(),
          }),
          fetch(`${BASE_URL}/time-room/${eventId}/wishes/received`, {
            cache: "no-store",
            headers: authHeaders(),
          }),
          fetch(`${BASE_URL}/time-room/${eventId}/wishes/unread-count`, {
            cache: "no-store",
            headers: authHeaders(),
          }),
        ]);

        const targets = await handle<WishTarget[]>(targetsRes);
        const sent = await handle<WishResponse[]>(sentRes);
        const received = await handle<WishResponse[]>(receivedRes);
        const unread = await handle<UnreadCountResponse>(unreadRes);

        setTargets(targets);
        setSentWishes(sent);
        setReceivedWishes(received);
        setUnreadCount(unread.count);
        setLoading(false);
      } catch (err) {
        setError(err instanceof Error ? err.message : "데이터를 불러올 수 없습니다.");
        setLoading(false);
      }
    };

    fetchInitialData();
  }, [eventId]);

  // 받기 탭 진입/15초 주기 새로고침
  useEffect(() => {
    if (activeTab !== "receive") {
      if (refreshIntervalRef.current) {
        clearInterval(refreshIntervalRef.current);
        refreshIntervalRef.current = null;
      }
      return;
    }

    const fetchReceived = async () => {
      try {
        const [receivedRes, unreadRes] = await Promise.all([
          fetch(`${BASE_URL}/time-room/${eventId}/wishes/received`, {
            cache: "no-store",
            headers: authHeaders(),
          }),
          fetch(`${BASE_URL}/time-room/${eventId}/wishes/unread-count`, {
            cache: "no-store",
            headers: authHeaders(),
          }),
        ]);

        const received = await handle<WishResponse[]>(receivedRes);
        const unread = await handle<UnreadCountResponse>(unreadRes);

        setReceivedWishes(received);
        setUnreadCount(unread.count);
      } catch {
        // 새로고침 오류는 무시
      }
    };

    // 탭 진입 시 즉시 새로고침
    fetchReceived();

    // 15초마다 새로고침
    refreshIntervalRef.current = setInterval(fetchReceived, 15000);

    return () => {
      if (refreshIntervalRef.current) {
        clearInterval(refreshIntervalRef.current);
        refreshIntervalRef.current = null;
      }
    };
  }, [activeTab, eventId]);

  const handleSendWish = async () => {
    if (!selectedTargetId) {
      setError("대상을 선택하세요.");
      return;
    }

    const trimmedMessage = message.trim();
    const nonWhitespaceLength = countNonWhitespace(trimmedMessage);

    if (nonWhitespaceLength < 1 || trimmedMessage.length > 100) {
      setError("메시지는 1~100자(공백 제외 1자 이상)여야 합니다.");
      return;
    }

    if (sentCount >= maxWishes) {
      setError(`최대 ${maxWishes}명에게만 덕담을 보낼 수 있습니다.`);
      return;
    }

    setSubmitting(true);
    setError("");
    setSendSuccess(false);

    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/wishes`, {
        method: "POST",
        headers: authHeaders(),
        body: JSON.stringify({
          toUserId: selectedTargetId,
          message: trimmedMessage,
        }),
      });

      await handle<WishResponse>(res);

      // 성공 시 목록 갱신
      const [targetsRes, sentRes] = await Promise.all([
        fetch(`${BASE_URL}/time-room/${eventId}/wishes/targets`, {
          cache: "no-store",
          headers: authHeaders(),
        }),
        fetch(`${BASE_URL}/time-room/${eventId}/wishes/mine`, {
          cache: "no-store",
          headers: authHeaders(),
        }),
      ]);

      const targets = await handle<WishTarget[]>(targetsRes);
      const sent = await handle<WishResponse[]>(sentRes);

      setTargets(targets);
      setSentWishes(sent);

      // UI 초기화
      setMessage("");
      setSelectedTargetId(null);
      setSendSuccess(true);
      setTimeout(() => setSendSuccess(false), 3000);
    } catch (err) {
      setError(err instanceof Error ? err.message : "덕담 전송에 실패했습니다.");
    } finally {
      setSubmitting(false);
    }
  };

  const handleMarkRead = async (wishId: number) => {
    setMarkingRead(true);
    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/wishes/${wishId}/read`, {
        method: "POST",
        headers: authHeaders(),
      });

      await handle<WishResponse>(res);

      // 목록 갱신
      setReceivedWishes((prev) =>
        prev.map((w) => (w.id === wishId ? { ...w, readAt: new Date().toISOString() } : w))
      );
      setUnreadCount((prev) => Math.max(0, prev - 1));
      setExpandedWishId(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : "읽음 처리에 실패했습니다.");
    } finally {
      setMarkingRead(false);
    }
  };

  const handleMarkAllRead = async () => {
    setMarkingRead(true);
    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/wishes/read-all`, {
        method: "POST",
        headers: authHeaders(),
      });

      await handle<{ updated: number }>(res);

      // 모든 받은 덕담을 읽음 처리
      setReceivedWishes((prev) =>
        prev.map((w) => (w.readAt ? w : { ...w, readAt: new Date().toISOString() }))
      );
      setUnreadCount(0);
      setExpandedWishId(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : "모두 읽음 처리에 실패했습니다.");
    } finally {
      setMarkingRead(false);
    }
  };

  if (loading) {
    return (
      <div className="flex flex-col items-center py-6">
        <QuestHeader title="시간 속 덕담" goal="올해 감사 인사를 나눠요" />
        <div className="text-center text-gray-500 py-10">로딩 중...</div>
      </div>
    );
  }

  const availableTargets = targets.filter((t) => !t.alreadySent);
  const unreadWishes = receivedWishes.filter((w) => !w.readAt);

  return (
    <div className="flex flex-col items-center py-4">
      <QuestHeader title="시간 속 덕담" goal="올해 감사 인사를 나눠요" />

      <QuestStatBar
        items={[
          { label: "현재 점수", value: currentScore, tone: "accent" },
          { label: "보낸 덕담", value: `${sentCount}/${maxWishes}` },
          { label: "받은 덕담", value: unreadCount > 0 ? `${unreadCount}✨` : receivedWishes.length, tone: unreadCount > 0 ? "warn" : "default" },
        ]}
      />

      {/* 에러 메시지 */}
      {error && (
        <div className="w-full max-w-sm mx-auto mb-4 p-3 bg-rose-50 border border-rose-200 text-rose-600 text-sm rounded-lg">
          {error}
        </div>
      )}

      {/* 성공 메시지 */}
      {sendSuccess && (
        <div className="w-full max-w-sm mx-auto mb-4 p-3 bg-emerald-50 border border-emerald-200 text-emerald-600 text-sm rounded-lg">
          덕담이 전송되었습니다! 💚
        </div>
      )}

      {/* 탭 */}
      <div className="w-full max-w-sm mx-auto flex gap-4 mb-4 border-b border-gray-200">
        <button
          onClick={() => setActiveTab("send")}
          className={`pb-2 font-semibold text-sm transition ${
            activeTab === "send"
              ? "text-forest-600 border-b-2 border-forest-600"
              : "text-gray-600 hover:text-gray-900"
          }`}
        >
          보내기
        </button>
        <button
          onClick={() => setActiveTab("receive")}
          className={`pb-2 font-semibold text-sm transition relative ${
            activeTab === "receive"
              ? "text-forest-600 border-b-2 border-forest-600"
              : "text-gray-600 hover:text-gray-900"
          }`}
        >
          받기
          {unreadCount > 0 && (
            <span className="absolute -top-1 -right-2 inline-flex items-center justify-center w-5 h-5 text-xs font-bold text-white bg-rose-500 rounded-full">
              {unreadCount}
            </span>
          )}
        </button>
      </div>

      {/* 보내기 탭 */}
      {activeTab === "send" && (
        <div className="w-full max-w-sm mx-auto space-y-4">
          {/* 대상 선택 */}
          {availableTargets.length === 0 ? (
            <div className="p-4 bg-gray-50 border border-gray-200 rounded-lg text-center text-sm text-gray-600">
              아직 시간의 방에 입장한 동료가 없어요
            </div>
          ) : (
            <div>
              <label className="block text-sm font-semibold text-gray-700 mb-2">
                대상 선택 ({Math.min(availableTargets.length, maxWishes - sentCount)}명 가능)
              </label>
              <div className="flex flex-wrap gap-2">
                {availableTargets.map((target) => (
                  <button
                    key={target.id}
                    onClick={() => !target.alreadySent && sentCount < maxWishes && setSelectedTargetId(target.id)}
                    disabled={target.alreadySent || sentCount >= maxWishes || submitting}
                    className={`px-3 py-1 rounded-full font-medium text-sm transition ${
                      target.alreadySent
                        ? "bg-gray-100 text-gray-400 line-through cursor-not-allowed"
                        : selectedTargetId === target.id
                          ? "bg-forest-500 text-white"
                          : "bg-forest-100 text-forest-700 hover:bg-forest-200"
                    } ${sentCount >= maxWishes && !target.alreadySent ? "opacity-50" : ""}`}
                  >
                    {target.nickname}
                    {target.alreadySent && " ✓"}
                  </button>
                ))}
              </div>
            </div>
          )}

          {/* 메시지 입력 */}
          <div>
            <label className="block text-sm font-semibold text-gray-700 mb-2">
              덕담 작성 ({countNonWhitespace(message)}/100자, 공백 제외)
            </label>
            <textarea
              value={message}
              onChange={(e) => setMessage(e.target.value.slice(0, 100))}
              disabled={submitting || sentCount >= maxWishes || availableTargets.length === 0}
              placeholder="1~100자 사이의 덕담을 작성하세요"
              rows={4}
              className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-forest-500 disabled:bg-gray-100 disabled:cursor-not-allowed resize-none"
            />
            <div className="text-xs text-gray-500 mt-1">공백 제외 최소 1자 이상, 최대 100자까지 입력 가능합니다.</div>
          </div>

          {/* 보내기 버튼 */}
          <button
            onClick={handleSendWish}
            disabled={
              submitting ||
              !selectedTargetId ||
              countNonWhitespace(message) < 1 ||
              message.length > 100 ||
              sentCount >= maxWishes
            }
            className="w-full px-4 py-3 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 disabled:bg-gray-300 disabled:cursor-not-allowed transition-colors"
          >
            {submitting ? "전송 중..." : "보내기"}
          </button>

          {/* 보낸 덕담 목록 */}
          {sentWishes.length > 0 && (
            <div className="pt-4 border-t border-gray-200">
              <h3 className="text-sm font-semibold text-gray-700 mb-3">보낸 덕담 ({sentWishes.length})</h3>
              <div className="space-y-2">
                {sentWishes.map((w) => (
                  <div key={w.id} className="p-3 bg-forest-50 border border-forest-100 rounded-lg text-sm">
                    <div className="flex items-start justify-between mb-1">
                      <span className="font-semibold text-forest-700">{w.toUserNickname}</span>
                      {w.readAt && <span className="text-xs text-gray-500">읽음</span>}
                    </div>
                    <div className="text-gray-700 mb-1">{w.message}</div>
                    <div className="text-xs text-gray-500">
                      {new Date(w.createdAt).toLocaleString("ko-KR", {
                        month: "2-digit",
                        day: "2-digit",
                        hour: "2-digit",
                        minute: "2-digit",
                      })}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      )}

      {/* 받기 탭 */}
      {activeTab === "receive" && (
        <div className="w-full max-w-sm mx-auto space-y-4">
          {receivedWishes.length === 0 ? (
            <div className="p-4 bg-gray-50 border border-gray-200 rounded-lg text-center text-sm text-gray-600">
              아직 받은 덕담이 없어요
            </div>
          ) : (
            <>
              <div className="space-y-2">
                {receivedWishes.map((w) => (
                  <div key={w.id} className="border border-gray-200 rounded-lg overflow-hidden">
                    <button
                      onClick={() => setExpandedWishId(expandedWishId === w.id ? null : w.id)}
                      disabled={markingRead}
                      className="w-full p-3 text-left hover:bg-gray-50 disabled:opacity-50 transition"
                    >
                      <div className="flex items-center justify-between">
                        <div className="flex-1">
                          <div className="flex items-center gap-2">
                            <span className="font-semibold text-gray-900">{w.fromUserNickname}</span>
                            {!w.readAt && <span className="inline-block px-2 py-0.5 bg-rose-500 text-white text-xs font-bold rounded">NEW</span>}
                          </div>
                          <div className="text-sm text-gray-600 mt-1 line-clamp-1">{w.message}</div>
                          <div className="text-xs text-gray-500 mt-1">
                            {new Date(w.createdAt).toLocaleString("ko-KR", {
                              month: "2-digit",
                              day: "2-digit",
                              hour: "2-digit",
                              minute: "2-digit",
                            })}
                          </div>
                        </div>
                        <span className="ml-2 text-gray-400">{expandedWishId === w.id ? "▼" : "▶"}</span>
                      </div>
                    </button>

                    {expandedWishId === w.id && (
                      <div className="p-3 bg-gray-50 border-t border-gray-200 space-y-3">
                        <div className="text-sm text-gray-700">{w.message}</div>
                        {!w.readAt && (
                          <button
                            onClick={() => handleMarkRead(w.id)}
                            disabled={markingRead}
                            className="w-full px-3 py-2 bg-forest-500 text-white text-sm rounded-lg font-semibold hover:bg-forest-600 disabled:bg-gray-300 disabled:cursor-not-allowed transition-colors"
                          >
                            {markingRead ? "처리 중..." : "읽음"}
                          </button>
                        )}
                      </div>
                    )}
                  </div>
                ))}
              </div>

              {unreadWishes.length > 0 && (
                <button
                  onClick={handleMarkAllRead}
                  disabled={markingRead}
                  className="w-full px-4 py-3 bg-forest-100 text-forest-700 rounded-lg font-semibold hover:bg-forest-200 disabled:bg-gray-300 disabled:cursor-not-allowed transition-colors"
                >
                  {markingRead ? "처리 중..." : "모두 읽음"}
                </button>
              )}
            </>
          )}
        </div>
      )}

      <QuestGuide
        lines={[
          "올해 감사 인사를 최대 5명에게 보낼 수 있어요. 1명당 200점(최대 1000점)이에요.",
          "메시지는 1~100자(공백 제외 1자 이상)로 작성해요.",
          "이 퀘스트는 랭킹을 매기지 않지만 점수는 종합 점수에 합산돼요.",
          "받은 덕담은 주기적으로 새로고침돼요.",
        ]}
      />

      <QuestActions onClose={onClose} />
    </div>
  );
}
