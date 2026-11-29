"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { getToken } from "@/lib/auth";

interface WishTarget {
  id: number;
  nickname: string;
  displayName: string;
  alreadySent: boolean;
}

interface WishResponse {
  id: number;
  message: string;
  createdAt: string;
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

export default function GoodWords({ attempt, onClose }: QuestRunnerProps) {
  const params = useParams();
  const eventId = params.id as string;
  const [targets, setTargets] = useState<WishTarget[]>([]);
  const [myWishes, setMyWishes] = useState<WishResponse[]>([]);
  const [selectedTargetId, setSelectedTargetId] = useState<number | null>(null);
  const [message, setMessage] = useState("");
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string>("");
  const [success, setSuccess] = useState(false);

  const maxWishes = 5;
  const currentWishCount = myWishes.length;
  const currentScore = Math.min(currentWishCount * 200, 1000);

  useEffect(() => {
    const fetchData = async () => {
      try {
        setLoading(true);
        const targetsRes = await fetch(
          `${BASE_URL}/time-room/${eventId}/wishes/targets`,
          { cache: "no-store", headers: authHeaders() }
        );
        const targetsList = await handle<WishTarget[]>(targetsRes);
        setTargets(targetsList);

        const wishesRes = await fetch(
          `${BASE_URL}/time-room/${eventId}/wishes/mine`,
          { cache: "no-store", headers: authHeaders() }
        );
        const wishesList = await handle<WishResponse[]>(wishesRes);
        setMyWishes(wishesList);

        setLoading(false);
      } catch (err) {
        setError(err instanceof Error ? err.message : "데이터를 불러올 수 없습니다.");
        setLoading(false);
      }
    };

    fetchData();
  }, [eventId]);

  const handleSend = async () => {
    if (!selectedTargetId || !message.trim()) {
      setError("대상과 메시지를 선택하세요.");
      return;
    }

    const trimmedMessage = message.trim();
    if (trimmedMessage.length < 10 || trimmedMessage.length > 100) {
      setError("메시지는 10-100자여야 합니다.");
      return;
    }

    if (currentWishCount >= maxWishes) {
      setError(`최대 ${maxWishes}명에게만 덕담을 보낼 수 있습니다.`);
      return;
    }

    setSubmitting(true);
    setError("");
    setSuccess(false);

    try {
      const res = await fetch(
        `${BASE_URL}/time-room/${eventId}/wishes`,
        {
          method: "POST",
          headers: authHeaders(),
          body: JSON.stringify({
            toUserId: selectedTargetId,
            message: trimmedMessage,
          }),
        }
      );

      await handle(res);

      // 성공 시 목록 갱신
      const updatedWishes = await fetch(
        `${BASE_URL}/time-room/${eventId}/wishes/mine`,
        { cache: "no-store", headers: authHeaders() }
      );
      const wishesList = await handle<WishResponse[]>(updatedWishes);
      setMyWishes(wishesList);

      // UI 초기화
      setMessage("");
      setSelectedTargetId(null);
      setSuccess(true);
      setTimeout(() => setSuccess(false), 3000);

      // 대상 목록 갱신
      const updatedTargets = await fetch(
        `${BASE_URL}/time-room/${eventId}/wishes/targets`,
        { cache: "no-store", headers: authHeaders() }
      );
      const targetsList = await handle<WishTarget[]>(updatedTargets);
      setTargets(targetsList);
    } catch (err) {
      setError(err instanceof Error ? err.message : "덕담 전송에 실패했습니다.");
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) {
    return (
      <div className="p-6 text-center">
        <div className="text-gray-500">로딩 중...</div>
      </div>
    );
  }

  const availableTargets = targets.filter((t) => !t.alreadySent);

  return (
    <div className="p-4 md:p-6 max-w-md mx-auto">
      {/* 진행도 표시 */}
      <div className="mb-6">
        <div className="text-sm font-semibold text-gray-700 mb-2">
          진행도: {currentWishCount}/{maxWishes}
        </div>
        <div className="w-full bg-gray-200 rounded-full h-2">
          <div
            className="bg-blue-500 h-2 rounded-full transition-all"
            style={{ width: `${(currentWishCount / maxWishes) * 100}%` }}
          />
        </div>
      </div>

      {/* 현재 점수 표시 */}
      <div className="mb-6 p-4 bg-blue-50 rounded-lg border border-blue-200">
        <div className="text-sm text-gray-600">현재 점수</div>
        <div className="text-2xl font-bold text-blue-600">{currentScore} 점</div>
      </div>

      {/* 에러 메시지 */}
      {error && (
        <div className="mb-4 p-3 bg-red-50 border border-red-200 text-red-600 text-sm rounded">
          {error}
        </div>
      )}

      {/* 성공 메시지 */}
      {success && (
        <div className="mb-4 p-3 bg-green-50 border border-green-200 text-green-600 text-sm rounded">
          덕담이 전송되었습니다!
        </div>
      )}

      {/* 대상 선택 */}
      <div className="mb-4">
        <label className="block text-sm font-semibold text-gray-700 mb-2">
          대상 선택 ({availableTargets.length}명 가능)
        </label>
        <select
          value={selectedTargetId || ""}
          onChange={(e) => setSelectedTargetId(e.target.value ? Number(e.target.value) : null)}
          disabled={submitting || currentWishCount >= maxWishes}
          className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 disabled:bg-gray-100 disabled:cursor-not-allowed"
        >
          <option value="">선택하세요</option>
          {availableTargets.map((t) => (
            <option key={t.id} value={t.id}>
              {t.displayName}
            </option>
          ))}
        </select>
      </div>

      {/* 메시지 입력 */}
      <div className="mb-4">
        <label className="block text-sm font-semibold text-gray-700 mb-2">
          덕담 작성 ({message.length}/100자)
        </label>
        <textarea
          value={message}
          onChange={(e) => setMessage(e.target.value)}
          disabled={submitting || currentWishCount >= maxWishes}
          placeholder="10-100자 사이의 덕담을 작성하세요"
          rows={4}
          maxLength={100}
          className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 disabled:bg-gray-100 disabled:cursor-not-allowed resize-none"
        />
        <div className="text-xs text-gray-500 mt-1">최소 10자 이상 입력하세요.</div>
      </div>

      {/* 전송 버튼 */}
      <div className="flex gap-3">
        <button
          onClick={handleSend}
          disabled={
            submitting ||
            !selectedTargetId ||
            message.trim().length < 10 ||
            message.trim().length > 100 ||
            currentWishCount >= maxWishes
          }
          className="flex-1 px-4 py-2 bg-blue-500 text-white rounded-lg font-semibold hover:bg-blue-600 disabled:bg-gray-300 disabled:cursor-not-allowed transition-colors"
        >
          {submitting ? "전송 중..." : "덕담 보내기"}
        </button>
        <button
          onClick={onClose}
          disabled={submitting}
          className="flex-1 px-4 py-2 bg-gray-200 text-gray-700 rounded-lg font-semibold hover:bg-gray-300 disabled:cursor-not-allowed transition-colors"
        >
          나가기
        </button>
      </div>

      {/* 보낸 덕담 목록 */}
      {myWishes.length > 0 && (
        <div className="mt-6 pt-6 border-t border-gray-200">
          <h3 className="text-sm font-semibold text-gray-700 mb-3">보낸 덕담 ({myWishes.length})</h3>
          <div className="space-y-2">
            {myWishes.map((w, idx) => (
              <div key={idx} className="p-2 bg-gray-50 rounded text-xs text-gray-600">
                <div className="truncate">{w.message}</div>
                <div className="text-gray-400 text-xs mt-1">
                  {new Date(w.createdAt).toLocaleString("ko-KR")}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
