"use client";

import Link from "next/link";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState, Suspense } from "react";
import TimeRoomHub from "@/components/timeroom/TimeRoomHub";
import { ChristmasBackdrop } from "@/components/timeroom/christmas/ChristmasDecor";
import { timeRoomState, timeRoomEnter, TimeRoomError } from "@/lib/timeroom/api";
import type { TimeRoomState } from "@/lib/timeroom/api";
import { useAuth } from "@/context/AuthContext";

function TimeRoomPageContent() {
  const params = useParams<{ id: string }>();
  const router = useRouter();
  const searchParams = useSearchParams();
  const { isLoggedIn, authLoaded } = useAuth();
  const eventId = Number(params?.id);

  const view = searchParams.get("view");
  const questKey = searchParams.get("quest");
  const rankingTab = searchParams.get("tab");

  const [state, setState] = useState<TimeRoomState | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const enterAttemptedRef = useRef(false);

  useEffect(() => {
    if (authLoaded && !isLoggedIn) {
      router.replace("/login?redirect=" + encodeURIComponent(`/time-room/${eventId}`));
    }
  }, [authLoaded, isLoggedIn, eventId, router]);

  useEffect(() => {
    if (!Number.isFinite(eventId) || !isLoggedIn) return;

    let mounted = true;

    const loadState = async () => {
      try {
        setLoading(true);
        const data = await timeRoomState(eventId);
        if (mounted) setState(data);
      } catch (err) {
        if (mounted) {
          setError(err instanceof Error ? err.message : "상태를 불러올 수 없습니다.");
        }
      }
    };

    loadState().then(() => {
      if (!mounted) return;
      setLoading(false);

      if (!enterAttemptedRef.current && Number.isFinite(eventId)) {
        enterAttemptedRef.current = true;
        timeRoomEnter(eventId).catch(() => {
          // 진입 실패는 무시, 다음 진입 때 재시도
        });
      }
    });

    return () => {
      mounted = false;
    };
  }, [eventId, isLoggedIn]);

  if (!authLoaded || !isLoggedIn) {
    return (
      <ChristmasBackdrop>
        <div className="flex flex-col items-center gap-3 py-24 text-white/80">
          <div className="w-10 h-10 border-4 border-white/30 border-t-red-400 rounded-full animate-spin" />
          <p className="text-sm">시간의 방으로 가는 중…</p>
        </div>
      </ChristmasBackdrop>
    );
  }

  if (error) {
    return (
      <ChristmasBackdrop>
      <div className="space-y-4">
        <div className="flex items-center gap-2 text-sm">
          <Link href="/" className="inline-flex items-center rounded-full bg-white/10 px-3 py-1.5 font-semibold text-white ring-1 ring-white/25">
            ← 뒤로
          </Link>
        </div>
        <div className="bg-white/95 rounded-2xl p-5 text-red-700 text-center shadow-xl">
          <p className="font-semibold mb-2">{error}</p>
          <button
            onClick={() => {
              setError(null);
              setLoading(true);
              timeRoomState(eventId)
                .then(setState)
                .catch((err) => setError(err?.message ?? "재로드 실패"))
                .finally(() => setLoading(false));
            }}
            className="text-red-600 underline text-sm hover:text-red-800"
          >
            다시 시도
          </button>
        </div>
      </div>
      </ChristmasBackdrop>
    );
  }

  if (loading || !state) {
    return (
      <ChristmasBackdrop>
        <div className="flex flex-col items-center gap-3 py-24 text-white/80">
          <div className="w-10 h-10 border-4 border-white/30 border-t-red-400 rounded-full animate-spin" />
          <p className="text-sm">시간의 방으로 가는 중…</p>
        </div>
      </ChristmasBackdrop>
    );
  }

  return (
    <ChristmasBackdrop>
      <TimeRoomHub
        eventId={eventId}
        initialState={state}
        onStateChange={setState}
        view={view as "ranking" | null}
        questKey={questKey}
        rankingTab={rankingTab}
      />
    </ChristmasBackdrop>
  );
}

export default function TimeRoomPage() {
  return (
    <Suspense
      fallback={
        <ChristmasBackdrop>
          <div className="flex justify-center py-24">
            <div className="w-10 h-10 border-4 border-white/30 border-t-red-400 rounded-full animate-spin" />
          </div>
        </ChristmasBackdrop>
      }
    >
      <TimeRoomPageContent />
    </Suspense>
  );
}
