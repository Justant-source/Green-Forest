"use client";

import { useCallback, useEffect, useState } from "react";
import { BASE_URL, authHeaders } from "@/lib/events/api";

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

interface TimeRoomReceivedWishesProps {
  eventId: number;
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

export default function TimeRoomReceivedWishes({ eventId }: TimeRoomReceivedWishesProps) {
  const [wishes, setWishes] = useState<WishResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>("");
  const [expandedId, setExpandedId] = useState<number | null>(null);
  const [marking, setMarking] = useState(false);

  const fetchWishes = useCallback(async () => {
    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/wishes/received`, {
        cache: "no-store",
        headers: authHeaders(),
      });
      setWishes(await handle<WishResponse[]>(res));
      setError("");
    } catch (err) {
      setError(err instanceof Error ? err.message : "받은 덕담을 불러올 수 없습니다.");
    } finally {
      setLoading(false);
    }
  }, [eventId]);

  useEffect(() => {
    fetchWishes();
  }, [fetchWishes]);

  const handleMarkRead = async (wishId: number) => {
    setMarking(true);
    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/wishes/${wishId}/read`, {
        method: "POST",
        headers: authHeaders(),
      });
      await handle<WishResponse>(res);

      const readAt = new Date().toISOString();
      setWishes((prev) => prev.map((w) => (w.id === wishId ? { ...w, readAt } : w)));
      setExpandedId(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : "읽음 처리에 실패했습니다.");
    } finally {
      setMarking(false);
    }
  };

  const handleMarkAllRead = async () => {
    setMarking(true);
    try {
      const res = await fetch(`${BASE_URL}/time-room/${eventId}/wishes/read-all`, {
        method: "POST",
        headers: authHeaders(),
      });
      await handle<{ updated: number }>(res);

      const readAt = new Date().toISOString();
      setWishes((prev) => prev.map((w) => (w.readAt ? w : { ...w, readAt })));
      setExpandedId(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : "모두 읽음 처리에 실패했습니다.");
    } finally {
      setMarking(false);
    }
  };

  const unreadCount = wishes.filter((w) => !w.readAt).length;

  const formatTime = (iso: string) =>
    new Date(iso).toLocaleString("ko-KR", {
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
    });

  if (loading) {
    return <div className="text-center text-gray-500 text-sm py-6">불러오는 중...</div>;
  }

  return (
    <div className="space-y-3">
      {error && (
        <div className="p-3 bg-rose-50 border border-rose-200 text-rose-600 text-sm rounded-lg">
          {error}
        </div>
      )}

      {wishes.length === 0 ? (
        <div className="p-4 bg-gray-50 border border-gray-200 rounded-lg text-center text-sm text-gray-600">
          아직 받은 덕담이 없어요
        </div>
      ) : (
        <>
          <div className="flex items-center justify-between text-sm">
            <span className="font-semibold text-gray-700">받은 덕담 ({wishes.length})</span>
            {unreadCount > 0 && (
              <span className="text-xs font-semibold text-rose-600">안 읽은 덕담 {unreadCount}개</span>
            )}
          </div>

          <div className="space-y-2">
            {wishes.map((w) => {
              const expanded = expandedId === w.id;
              return (
                <div key={w.id} className="border border-gray-200 rounded-lg overflow-hidden bg-white">
                  <button
                    type="button"
                    onClick={() => setExpandedId(expanded ? null : w.id)}
                    disabled={marking}
                    className="w-full p-3 text-left hover:bg-gray-50 disabled:opacity-50 transition"
                  >
                    <div className="flex items-center justify-between">
                      <div className="flex-1 min-w-0">
                        <div className="flex items-center gap-2">
                          <span className="font-semibold text-gray-900">{w.fromUserNickname}</span>
                          {!w.readAt && (
                            <span className="inline-block px-2 py-0.5 bg-rose-500 text-white text-xs font-bold rounded">
                              NEW
                            </span>
                          )}
                        </div>
                        <div className="text-sm text-gray-600 mt-1 line-clamp-1">{w.message}</div>
                        <div className="text-xs text-gray-500 mt-1">{formatTime(w.createdAt)}</div>
                      </div>
                      <span className="ml-2 text-gray-400">{expanded ? "▼" : "▶"}</span>
                    </div>
                  </button>

                  {expanded && (
                    <div className="p-3 bg-gray-50 border-t border-gray-200 space-y-3">
                      <div className="text-sm text-gray-700 whitespace-pre-wrap break-words">{w.message}</div>
                      {!w.readAt && (
                        <button
                          type="button"
                          onClick={() => handleMarkRead(w.id)}
                          disabled={marking}
                          className="w-full px-3 py-2 bg-forest-500 text-white text-sm rounded-lg font-semibold hover:bg-forest-600 disabled:bg-gray-300 disabled:cursor-not-allowed transition-colors"
                        >
                          {marking ? "처리 중..." : "읽음"}
                        </button>
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </div>

          {unreadCount > 0 && (
            <button
              type="button"
              onClick={handleMarkAllRead}
              disabled={marking}
              className="w-full px-4 py-3 bg-forest-100 text-forest-700 rounded-lg font-semibold hover:bg-forest-200 disabled:bg-gray-300 disabled:cursor-not-allowed transition-colors"
            >
              {marking ? "처리 중..." : "모두 읽음"}
            </button>
          )}
        </>
      )}
    </div>
  );
}
