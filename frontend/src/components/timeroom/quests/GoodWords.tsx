"use client";

import { useEffect, useState, useRef } from "react";
import { XmasLoading } from "../christmas/ChristmasDecor";
import { xmasBtn, xmasBtnSize, xmasNotice, xmasListItem, xmasBadge } from "../christmas/theme";
import { useParams } from "next/navigation";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import { getToken } from "@/lib/auth";
import { QuestHeader, QuestStatBar, QuestGuide, QuestActions } from "./common";

interface WishTarget {
  id: number;
  nickname: string;
  name: string | null;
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
  aiStatus?: "PENDING" | "GRADING" | "DONE" | "FAILED" | null;
  points?: number | null;
  aiCriteria?: { episode: boolean; specific: boolean; impact: boolean; tailoredWish: boolean } | null;
  aiComment?: string | null;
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

// 덕담 대상 호칭: 기본 "실명 님", 직함이 있는 분은 "실명 직함님"
const TITLE_BY_NAME: Record<string, string> = {
  이윤수: "팀장",
};

function targetLabel(t: { name: string | null; nickname: string }): string {
  const name = t.name || t.nickname;
  const title = TITLE_BY_NAME[name];
  return title ? `${name} ${title}님` : `${name} 님`;
}

function countNonWhitespace(str: string): number {
  return str.replace(/\s/g, "").length;
}

// 덕담 기본 점수 (AI 가산 전)와 채점 폴링 주기/유효 시간
const BASE_WISH_POINTS = 150;
const POLL_INTERVAL_MS = 5000;
const POLL_WINDOW_MS = 5 * 60 * 1000;

// AI 채점 기준 (가산점)
const AI_CRITERIA: { key: "episode" | "specific" | "impact" | "tailoredWish"; label: string; points: number }[] = [
  { key: "episode", label: "구체적인 일화", points: 20 },
  { key: "specific", label: "그 사람만의 이야기", points: 15 },
  { key: "impact", label: "나에게 준 영향", points: 10 },
  { key: "tailoredWish", label: "맞춤 응원", points: 5 },
];

// 채점 대기 중(또는 상태 미정)인 덕담인지
function isWishGradingPending(w: WishResponse): boolean {
  return w.aiStatus == null || w.aiStatus === "PENDING" || w.aiStatus === "GRADING";
}

function WishScoreStatus({ wish }: { wish: WishResponse }) {
  // FAILED 는 백엔드가 재시도하므로 채점 중으로 표시
  if (wish.aiStatus !== "DONE" && wish.aiCriteria == null) {
    return <div className="text-xs font-semibold text-gray-500 mb-2">{`채점 중 · ${BASE_WISH_POINTS}점`}</div>;
  }
  const criteria = wish.aiCriteria;
  return (
    <div className="mb-2 p-2 rounded-lg bg-white/70 ring-1 ring-green-100 space-y-1.5">
      <div className="flex items-baseline justify-between">
        <span className="text-xs font-semibold text-green-700">AI 채점</span>
        <span className="text-base font-extrabold text-red-600">{`${wish.points ?? BASE_WISH_POINTS}점`}</span>
      </div>
      {criteria && (
        <ul className="grid grid-cols-2 gap-x-2 gap-y-0.5 text-xs">
          {AI_CRITERIA.map(({ key, label, points }) => {
            const passed = criteria[key] === true;
            return (
              <li key={key} className={passed ? "font-semibold text-green-800" : "text-gray-400"}>
                {`${passed ? "✓" : "·"} ${label} (+${points})`}
              </li>
            );
          })}
        </ul>
      )}
      {wish.aiComment && (
        <p className="text-xs text-gray-600 whitespace-pre-wrap break-words">{wish.aiComment}</p>
      )}
    </div>
  );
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

  // AI 채점 폴링: 마지막 전송(또는 진입 시 대기 덕담 발견)부터 5분간, 대기 덕담이 있을 때만
  const pollDeadlineRef = useRef(0);
  const [pollRound, setPollRound] = useState(0);

  const maxWishes = 5;
  const sentCount = sentWishes.length;
  const currentScore = Math.min(1000, sentWishes.reduce((sum, w) => sum + (w.points ?? BASE_WISH_POINTS), 0));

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
        if (sent.some(isWishGradingPending)) {
          pollDeadlineRef.current = Date.now() + POLL_WINDOW_MS;
        }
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

  // AI 채점 대기 덕담 폴링 (5초 주기, 5분 유효, 대기 덕담이 없어지면 중단, 언마운트 시 정리)
  const hasPendingWish = sentWishes.some(isWishGradingPending);
  useEffect(() => {
    if (!hasPendingWish || Date.now() >= pollDeadlineRef.current) return;

    const timer = setInterval(async () => {
      if (Date.now() >= pollDeadlineRef.current) {
        clearInterval(timer);
        return;
      }
      try {
        const res = await fetch(`${BASE_URL}/time-room/${eventId}/wishes/mine`, {
          cache: "no-store",
          headers: authHeaders(),
        });
        const sent = await handle<WishResponse[]>(res);
        setSentWishes(sent);
      } catch {
        // 폴링 오류는 무시하고 다음 주기에 재시도
      }
    }, POLL_INTERVAL_MS);

    return () => clearInterval(timer);
  }, [hasPendingWish, eventId, pollRound]);

  const handleSendWish = async () => {
    if (!selectedTargetId) {
      setError("대상을 선택하세요.");
      return;
    }

    const trimmedMessage = message.trim();
    const nonWhitespaceLength = countNonWhitespace(trimmedMessage);

    if (nonWhitespaceLength < 1 || trimmedMessage.length > 200) {
      setError("메시지는 1~200자(공백 제외 1자 이상)여야 합니다.");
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
      pollDeadlineRef.current = Date.now() + POLL_WINDOW_MS;
      setSentWishes(sent);
      setPollRound((r) => r + 1);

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
        <XmasLoading />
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
          { label: "받은 덕담", value: unreadCount > 0 ? `새 글 ${unreadCount}` : receivedWishes.length, tone: unreadCount > 0 ? "warn" : "default" },
        ]}
      />

      {/* 에러 메시지 */}
      {error && (
        <div className={`w-full max-w-sm mx-auto mb-4 ${xmasNotice.error}`}>
          {error}
        </div>
      )}

      {/* 성공 메시지 */}
      {sendSuccess && (
        <div className={`w-full max-w-sm mx-auto mb-4 ${xmasNotice.success}`}>
          덕담이 전송되었습니다!
        </div>
      )}

      {/* 탭 */}
      <div className="w-full max-w-sm mx-auto grid grid-cols-2 gap-1 mb-4 rounded-full bg-gray-100 p-1">
        <button
          onClick={() => setActiveTab("send")}
          className={`rounded-full py-2 font-bold text-sm transition ${
            activeTab === "send" ? "bg-red-600 text-white shadow" : "text-gray-600"
          }`}
        >
          보내기 ({sentCount})
        </button>
        <button
          onClick={() => setActiveTab("receive")}
          className={`relative rounded-full py-2 font-bold text-sm transition ${
            activeTab === "receive" ? "bg-red-600 text-white shadow" : "text-gray-600"
          }`}
        >
          받기 ({receivedWishes.length})
          {unreadCount > 0 && (
            <span className="absolute -top-1 right-1 inline-flex items-center justify-center w-5 h-5 text-xs font-bold text-red-900 bg-yellow-300 ring-2 ring-white rounded-full">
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
            <div className={xmasNotice.empty}>
              아직 시간의 방에 입장한 동료가 없어요
            </div>
          ) : (
            <div>
              <label htmlFor="wish-target" className="block text-sm font-bold text-green-800 mb-2">
                대상 선택
              </label>
              {/* 실명으로 고르는 드롭다운 (가나다순) */}
              <select
                id="wish-target"
                value={selectedTargetId ?? ""}
                onChange={(e) => setSelectedTargetId(e.target.value ? Number(e.target.value) : null)}
                disabled={sentCount >= maxWishes || submitting}
                className="w-full appearance-none rounded-xl border border-red-200 bg-white bg-[length:16px] bg-[right_12px_center] bg-no-repeat px-3 py-2.5 pr-10 text-sm font-bold text-gray-800 focus:outline-none focus:ring-2 focus:ring-red-400 disabled:cursor-not-allowed disabled:bg-gray-100"
                style={{
                  backgroundImage:
                    "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 20 20' fill='%23dc2626'%3E%3Cpath d='M5.3 7.3a1 1 0 011.4 0L10 10.6l3.3-3.3a1 1 0 111.4 1.4l-4 4a1 1 0 01-1.4 0l-4-4a1 1 0 010-1.4z'/%3E%3C/svg%3E\")",
                }}
              >
                <option value="">받을 사람을 선택하세요</option>
                {[...availableTargets]
                  .sort((a, b) => (a.name || a.nickname).localeCompare(b.name || b.nickname, "ko"))
                  .map((target) => (
                    <option key={target.id} value={target.id}>
                      {targetLabel(target)}
                    </option>
                  ))}
              </select>
            </div>
          )}

          {/* 메시지 입력 */}
          <div>
            <label className="block text-sm font-bold text-green-800 mb-2">
              덕담 작성 ({countNonWhitespace(message)}/200자, 공백 제외)
            </label>
            <textarea
              value={message}
              onChange={(e) => setMessage(e.target.value.slice(0, 200))}
              disabled={submitting || sentCount >= maxWishes || availableTargets.length === 0}
              placeholder="1~200자 사이의 덕담을 작성하세요"
              rows={4}
              className="w-full px-3 py-2 border border-red-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-red-400 disabled:bg-gray-100 disabled:cursor-not-allowed resize-none"
            />
            <div className="text-xs text-gray-500 mt-1">공백 제외 최소 1자 이상, 최대 200자까지 입력 가능합니다.</div>
          </div>

          {/* 보내기 버튼 */}
          <button
            onClick={handleSendWish}
            disabled={
              submitting ||
              !selectedTargetId ||
              countNonWhitespace(message) < 1 ||
              message.length > 200 ||
              sentCount >= maxWishes
            }
            className={`${xmasBtn.primary} ${xmasBtnSize.md}`}
          >
            {submitting ? "전송 중..." : "덕담 보내기"}
          </button>

          {/* 보낸 덕담 목록 */}
          {sentWishes.length > 0 && (
            <div className="pt-4 border-t border-dashed border-red-200">
              <h3 className="text-sm font-bold text-green-800 mb-3">보낸 덕담 ({sentWishes.length})</h3>
              <div className="space-y-2">
                {sentWishes.map((w) => (
                  <div key={w.id} className="p-3 bg-green-50 ring-1 ring-green-200 rounded-xl text-sm">
                    <div className="flex items-start justify-between mb-1">
                      <span className="font-bold text-green-800">To. {w.toUserNickname}</span>
                      {w.readAt && <span className="text-xs font-semibold text-green-700">✓ 읽음</span>}
                    </div>
                    <div className="text-gray-700 mb-2 whitespace-pre-wrap break-words">{w.message}</div>
                    <WishScoreStatus wish={w} />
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
            <div className={xmasNotice.empty}>
              아직 받은 덕담이 없어요
            </div>
          ) : (
            <>
              <div className="space-y-2">
                {receivedWishes.map((w) => (
                  <div key={w.id} className={xmasListItem}>
                    <button
                      onClick={() => setExpandedWishId(expandedWishId === w.id ? null : w.id)}
                      disabled={markingRead}
                      className="w-full p-3 text-left disabled:opacity-50 transition"
                    >
                      <div className="flex items-center justify-between">
                        <div className="flex-1">
                          <div className="flex items-center gap-2">
                            <span className="font-semibold text-gray-900">{w.fromUserNickname}</span>
                            {!w.readAt && <span className={xmasBadge}>NEW</span>}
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
                      <div className="p-3 bg-red-50/60 border-t border-red-100 space-y-3">
                        <div className="text-sm text-gray-700 whitespace-pre-wrap break-words">{w.message}</div>
                        {!w.readAt && (
                          <button
                            onClick={() => handleMarkRead(w.id)}
                            disabled={markingRead}
                            className={`${xmasBtn.nav} ${xmasBtnSize.sm}`}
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
                  className={`${xmasBtn.soft} ${xmasBtnSize.md}`}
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
          "덕담 1개당 150~200점이에요. AI가 아래 기준으로 가산점(최대 +50)을 매겨요.",
          "구체적인 일화 (+20점): 실제 있었던 장면이나 사건이 들어가요.",
          "그 사람만의 이야기 (+15점): 이름만 바꿔도 통하는 말이 아니라 그 사람에게만 해당하는 내용이에요.",
          "나에게 준 영향 (+10점): 그 행동이 나에게 준 영향이나 감정을 적어요.",
          "맞춤 응원 (+5점): 그 사람 상황에 맞춘 바람이나 응원이 담겨 있어요.",
          "이름만 바꿔 누구에게나 보낼 수 있는 인사말은 기본 150점이에요.",
        ]}
      />

      {/* 마지막 덕담 상자와 버튼이 붙지 않도록 간격 */}
      <div className="mt-6 w-full">
        <QuestActions onClose={onClose} />
      </div>
    </div>
  );
}
