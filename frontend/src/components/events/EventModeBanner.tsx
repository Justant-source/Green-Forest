"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { useEventMode } from "@/context/EventModeContext";
import { parseServerInstant } from "@/lib/datetime";

function pad(n: number) {
  return n.toString().padStart(2, "0");
}

function formatRemaining(ms: number): {
  days: string;
  hours: string;
  minutes: string;
  totalSec: number;
} {
  const totalSec = Math.max(0, Math.floor(ms / 1000));
  const days = Math.floor(totalSec / 86400);
  const hours = Math.floor((totalSec % 86400) / 3600);
  const minutes = Math.floor((totalSec % 3600) / 60);
  return {
    days: pad(days),
    hours: pad(hours),
    minutes: pad(minutes),
    totalSec,
  };
}

/** 종료까지 남은 시간: 일/시간/분/초(소수점 2자리). 서버 시각 기준 오프셋은 처음 한 번만 잡는다. */
function TimeRoomCountdown({ endMs, serverNowMs }: { endMs: number; serverNowMs: number }) {
  const offsetRef = useRef<number | null>(null);
  if (offsetRef.current === null) offsetRef.current = serverNowMs - Date.now();
  const [tick, setTick] = useState(0);
  useEffect(() => {
    const id = setInterval(() => setTick((t) => t + 1), 40);
    return () => clearInterval(id);
  }, []);
  void tick;
  const remain = Math.max(0, endMs - (Date.now() + (offsetRef.current ?? 0)));
  const days = Math.floor(remain / 86400000);
  const hours = Math.floor((remain % 86400000) / 3600000);
  const minutes = Math.floor((remain % 3600000) / 60000);
  const secs = Math.floor((remain % 60000) / 10) / 100; // 소수점 2자리 (버림)
  const units = [
    { value: pad(days), label: "일" },
    { value: pad(hours), label: "시간" },
    { value: pad(minutes), label: "분" },
    { value: secs.toFixed(2).padStart(5, "0"), label: "초" },
  ];
  return (
    <div className="mx-auto flex max-w-xs items-start justify-center gap-1 font-mono md:max-w-sm md:gap-2">
      {units.map((unit, i) => (
        <div key={unit.label} className="flex items-start gap-1 md:gap-2">
          {i > 0 && <span className="pt-1 text-lg md:text-2xl font-semibold leading-none md:pt-2">:</span>}
          <div className="flex min-w-[2.5rem] md:min-w-[3.25rem] flex-col items-center">
            <span className="text-2xl md:text-4xl font-bold leading-none drop-shadow-md tabular-nums">{unit.value}</span>
            <span className="mt-0.5 text-xs opacity-90 tracking-wide font-medium">{unit.label}</span>
          </div>
        </div>
      ))}
    </div>
  );
}

export default function EventModeBanner() {
  const { mode, event, now } = useEventMode();
  if (mode !== "ACTIVE" || !event || !now) return null;

  const phase = event.phase;
  const exhibition = event.type === "PHOTO_EXHIBITION";
  const timeRoom = event.type === "TIME_ROOM";

  // 잠금/종료 단계에서는 배너 숨김 (사진전만)
  if (exhibition && phase !== "SUBMISSION" && phase !== "VOTING") return null;

  const deadline = timeRoom
    ? event.endAt
    : exhibition && phase === "SUBMISSION" && event.photoExhibitionConfig?.submissionEnd
      ? event.photoExhibitionConfig.submissionEnd
      : exhibition && phase === "VOTING" && event.photoExhibitionConfig?.votingEnd
        ? event.photoExhibitionConfig.votingEnd
        : event.endAt;

  const endMs = parseServerInstant(deadline)?.getTime() ?? 0;
  const { days, hours, minutes, totalSec } = formatRemaining(endMs - now.getTime());
  const urgent = totalSec <= 3600;
  const voting = phase === "VOTING";
  const cta = timeRoom ? "2026 시간의 방 입장 →" : voting ? "투표하러 가기 →" : "이벤트 참여하기 →";
  const label = voting ? "투표 마감까지" : exhibition ? "출품 마감까지" : timeRoom ? "종료까지" : "종료까지";

  // TIME_ROOM 배너는 별도의 화려한 디자인
  if (timeRoom) {
    return (
      <>
        <style jsx>{`
          @keyframes gradientShift {
            0% {
              background-position: 0% 50%;
            }
            50% {
              background-position: 100% 50%;
            }
            100% {
              background-position: 0% 50%;
            }
          }
          @keyframes pulse-glow {
            0%, 100% {
              opacity: 1;
            }
            50% {
              opacity: 0.7;
            }
          }
          @keyframes float {
            0%, 100% {
              transform: translateY(0px);
            }
            50% {
              transform: translateY(-8px);
            }
          }
          @keyframes sparkle {
            0%, 100% {
              opacity: 0.4;
              transform: scale(1);
            }
            50% {
              opacity: 1;
              transform: scale(1.2);
            }
          }
          @media (prefers-reduced-motion: reduce) {
            @keyframes gradientShift {
              0% {
                background-position: 0% 50%;
              }
              100% {
                background-position: 0% 50%;
              }
            }
            @keyframes pulse-glow {
              0%, 100% {
                opacity: 1;
              }
              50% {
                opacity: 1;
              }
            }
            @keyframes float {
              0%, 100% {
                transform: translateY(0px);
              }
              50% {
                transform: translateY(0px);
              }
            }
            @keyframes sparkle {
              0%, 100% {
                opacity: 0.4;
                transform: scale(1);
              }
              50% {
                opacity: 0.4;
                transform: scale(1);
              }
            }
          }
          .time-room-banner {
            position: relative;
            overflow: hidden;
            border-radius: 1rem;
            border: 2px solid;
            background: linear-gradient(
              135deg,
              #d946ef 0%,
              #ec4899 25%,
              #f97316 50%,
              #eab308 75%,
              #06b6d4 100%
            );
            background-size: 200% 200%;
            animation: gradientShift 8s ease infinite;
            box-shadow: 0 0 20px rgba(217, 70, 239, 0.5),
                        0 0 40px rgba(236, 72, 153, 0.3);
          }
          @media (prefers-reduced-motion: reduce) {
            .time-room-banner {
              animation: none;
              background-position: 50% 50%;
            }
          }
          .time-room-banner-pulse {
            animation: pulse-glow 2s ease-in-out infinite;
          }
          .sparkle {
            position: absolute;
            font-size: 1.25rem;
            pointer-events: none;
            animation: sparkle 1.5s ease-in-out infinite;
          }
          .cta-button {
            animation: float 2s ease-in-out infinite;
          }
        `}</style>
        <div className="time-room-banner p-6 md:p-8 text-white time-room-banner-pulse">
          {/* Floating sparkles */}
          <div className="sparkle" style={{ top: "10%", left: "5%", animationDelay: "0s" }}>
            ✨
          </div>
          <div className="sparkle" style={{ top: "20%", right: "8%", animationDelay: "0.5s" }}>
            🌟
          </div>
          <div className="sparkle" style={{ bottom: "15%", left: "12%", animationDelay: "1s" }}>
            ⭐
          </div>
          <div className="sparkle" style={{ bottom: "10%", right: "5%", animationDelay: "1.5s" }}>
            ✨
          </div>

          {/* Main content */}
          <div className="relative z-10 text-center">
            {/* Headline */}
            <h2 className="text-3xl md:text-4xl font-black mb-2 drop-shadow-lg">
              ⏳ 시간의 방 문이 열렸어요!
            </h2>

            {/* Sub-info */}
            <p className="text-sm md:text-base font-semibold opacity-95 mb-4 drop-shadow-md">
              퀘스트 5개 · 1등 호텔 숙박권 · 총 상품 128만원
            </p>

            {/* Countdown */}
            <div className="mb-6">
              <div className="text-xs md:text-sm opacity-90 mb-2 font-medium">{label}</div>
              <TimeRoomCountdown endMs={endMs} serverNowMs={now.getTime()} />
            </div>

            {/* CTA Button */}
            <Link
              href={`/time-room/${event.id}`}
              className="cta-button block w-full text-center bg-gradient-to-r from-yellow-300 to-amber-400 text-indigo-950 font-black text-xl md:text-2xl px-6 py-3 md:py-4 rounded-full border-4 border-indigo-900 shadow-[0_6px_0_#312e81,0_0_24px_rgba(0,0,0,0.35)] hover:from-yellow-200 hover:to-amber-300 transition-all duration-200 relative overflow-hidden"
            >
              <span className="relative z-10">입장하기</span>
            </Link>
          </div>
        </div>
      </>
    );
  }

  return (
    <div
      className={`rounded-2xl p-5 border shadow-sm transition-colors ${
        urgent
          ? "bg-red-500 border-red-600 text-white animate-pulse"
          : voting
            ? "bg-amber-500 border-amber-600 text-white"
            : "bg-forest-500 border-forest-600 text-white"
      }`}
    >
      <div className="text-sm font-semibold opacity-90">
        {voting ? "사진전 투표" : event.title}
      </div>
      {voting && (
        <p className="mt-1 text-center text-xs opacity-90">익명 작품 · 최대 3개 선택</p>
      )}
      <div className="mt-1 text-center text-xs opacity-80">{label}</div>
      <div className="py-3">
        <div className="mx-auto flex max-w-xs items-start justify-center gap-1 font-mono sm:max-w-sm sm:gap-2">
          {[
            { value: days, label: "일" },
            { value: hours, label: "시간" },
            { value: minutes, label: "분" },
          ].map((unit, i) => (
            <div key={unit.label} className="flex items-start gap-1 sm:gap-2">
              {i > 0 && (
                <span className="pt-1 text-2xl font-semibold leading-none sm:pt-2 sm:text-3xl">:</span>
              )}
              <div className="flex min-w-[3.25rem] flex-col items-center sm:min-w-[3.75rem]">
                <span className="text-4xl font-bold leading-none sm:text-5xl">{unit.value}</span>
                <span className="mt-1 text-xs opacity-80 tracking-wide">{unit.label}</span>
              </div>
            </div>
          ))}
        </div>
      </div>
      <Link
        href={`/events/${event.id}`}
        className="block text-center bg-white/95 text-forest-700 hover:bg-white rounded-full py-2 text-sm font-semibold"
      >
        {cta}
      </Link>
    </div>
  );
}
