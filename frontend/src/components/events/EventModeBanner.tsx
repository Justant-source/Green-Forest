"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { useEventMode } from "@/context/EventModeContext";
import { parseKstWall, parseServerInstant } from "@/lib/datetime";
import { GiftBox, Rudolph, Santa, Snowfall, StringLights } from "@/components/timeroom/christmas/ChristmasDecor";
import { IconClock } from "@/components/timeroom/christmas/XmasIcons";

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
            <span className="text-2xl md:text-4xl font-bold leading-none text-yellow-200 drop-shadow-md tabular-nums">{unit.value}</span>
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

  // 시간의 방의 endAt 은 KST 벽시계 값이다(허브 화면과 같은 해석). UTC 로 읽으면 남은 시간이 9시간 길게 나온다.
  const endMs = (timeRoom ? parseKstWall(deadline) : parseServerInstant(deadline))?.getTime() ?? 0;
  const { days, hours, minutes, totalSec } = formatRemaining(endMs - now.getTime());
  const urgent = totalSec <= 3600;
  const voting = phase === "VOTING";
  const cta = timeRoom ? "2026 시간의 방 입장 →" : voting ? "투표하러 가기 →" : "이벤트 참여하기 →";
  const label = voting ? "투표 마감까지" : exhibition ? "출품 마감까지" : timeRoom ? "종료까지" : "종료까지";

  // TIME_ROOM 배너: 시간의 방 화면의 상단 카드와 같은 크리스마스 테마 (christmas/ChristmasDecor)
  if (timeRoom) {
    return (
      <div className="relative overflow-hidden rounded-3xl bg-gradient-to-br from-red-700 via-red-600 to-rose-700 px-4 pb-5 pt-3 text-white shadow-2xl ring-4 ring-white/80">
        <div aria-hidden className="xmas-wrap absolute inset-0" />
        <Snowfall count={14} />

        <div className="relative">
          <StringLights className="-mx-2 mb-1" />

          <div className="flex items-end justify-between gap-2">
            <Santa className="xmas-sway h-20 w-16 shrink-0 drop-shadow-lg" />
            <div className="min-w-0 flex-1 pb-1 text-center">
              <p className="text-[11px] font-bold uppercase tracking-[0.25em] text-yellow-200">Merry Christmas</p>
              <h2 className="mt-0.5 text-xl font-black leading-tight drop-shadow md:text-3xl">
                시간의 방 문이
                <br className="md:hidden" /> 열렸어요!
              </h2>
            </div>
            <Rudolph className="xmas-bob h-20 w-16 shrink-0 drop-shadow-lg" />
          </div>

          <p className="mt-2 text-center text-xs font-semibold text-red-100 md:text-sm">
            퀘스트 5개 · 1등 호텔 숙박권 · 총 상품 128만원
          </p>

          {/* 종료까지 남은 시간 */}
          <div className="mt-3 rounded-2xl bg-black/20 px-2 py-3 ring-1 ring-white/20">
            <div className="mb-1.5 flex items-center justify-center gap-1.5 text-xs font-semibold text-yellow-100">
              <IconClock className="h-3.5 w-3.5" />
              {label}
            </div>
            <TimeRoomCountdown endMs={endMs} serverNowMs={now.getTime()} />
          </div>

          {/* 입장 버튼 */}
          <Link
            href={`/time-room/${event.id}`}
            className="relative mt-4 flex w-full items-center justify-center gap-2 overflow-hidden rounded-2xl bg-gradient-to-r from-yellow-300 to-amber-400 px-6 py-3.5 text-lg font-black text-red-900 shadow-[0_5px_0_#7f1d1d] ring-2 ring-white/80 transition active:translate-y-1 active:shadow-[0_1px_0_#7f1d1d] md:text-xl"
          >
            <span aria-hidden className="xmas-shine absolute inset-0" />
            <GiftBox className="relative h-7 w-7" />
            <span className="relative">입장하기</span>
          </Link>
        </div>
      </div>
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
