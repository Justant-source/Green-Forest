"use client";

import { useMemo, type CSSProperties, type ReactNode } from "react";
import { IconHolly } from "./XmasIcons";

/**
 * 시간의 방 크리스마스 테마 장식 모음.
 * 그림은 모두 인라인 SVG(외부 이미지 없음). 애니메이션 키프레임은 globals.css 의 xmas-* 클래스.
 */

/** 눈 내리는 효과. 가벼운 텍스트 눈송이 N개를 CSS 애니메이션으로 떨어뜨린다. */
export function Snowfall({ count = 28 }: { count?: number }) {
  const flakes = useMemo(
    () =>
      Array.from({ length: count }, (_, i) => {
        // 렌더마다 위치가 바뀌지 않도록 index 기반 의사 난수
        const r = (n: number) => {
          const x = Math.sin(i * 9301 + n * 49297) * 233280;
          return x - Math.floor(x);
        };
        return {
          left: `${r(1) * 100}%`,
          size: 8 + r(2) * 12,
          duration: 9 + r(3) * 10,
          delay: -r(4) * 18,
          drift: `${(r(5) - 0.5) * 80}px`,
          opacity: 0.45 + r(6) * 0.5,
          glyph: r(7) > 0.6 ? "❅" : r(7) > 0.3 ? "❆" : "•",
        };
      }),
    [count]
  );
  return (
    <div aria-hidden className="pointer-events-none absolute inset-0 overflow-hidden">
      {flakes.map((f, i) => (
        <span
          key={i}
          className="xmas-snowflake"
          style={
            {
              left: f.left,
              fontSize: f.size,
              opacity: f.opacity,
              animationDuration: `${f.duration}s`,
              animationDelay: `${f.delay}s`,
              "--xmas-drift": f.drift,
            } as CSSProperties
          }
        >
          {f.glyph}
        </span>
      ))}
    </div>
  );
}

/** 반짝이는 전구 줄 */
export function StringLights({ count = 14, className = "" }: { count?: number; className?: string }) {
  const colors = ["#ef4444", "#facc15", "#22c55e", "#3b82f6", "#f472b6"];
  return (
    <div aria-hidden className={`relative h-6 w-full ${className}`}>
      <svg className="absolute inset-0 h-full w-full" preserveAspectRatio="none" viewBox="0 0 100 20">
        <path d="M0 4 Q 12.5 14 25 4 T 50 4 T 75 4 T 100 4" fill="none" stroke="#14532d" strokeWidth="0.8" />
      </svg>
      <div className="absolute inset-0 flex justify-between px-1">
        {Array.from({ length: count }, (_, i) => (
          <span
            key={i}
            className="xmas-twinkle mt-1.5 block h-2.5 w-2 rounded-full"
            style={{
              backgroundColor: colors[i % colors.length],
              boxShadow: `0 0 6px 2px ${colors[i % colors.length]}99`,
              animationDelay: `${(i % 4) * 0.4}s`,
              marginTop: i % 2 === 0 ? 8 : 4,
            }}
          />
        ))}
      </div>
    </div>
  );
}

/** 크리스마스 트리 */
export function ChristmasTree({ className = "", lit = true }: { className?: string; lit?: boolean }) {
  return (
    <svg viewBox="0 0 120 160" className={className} aria-hidden>
      {/* 별 */}
      <polygon
        className={lit ? "xmas-twinkle" : undefined}
        points="60,2 65,16 80,16 68,25 72,40 60,31 48,40 52,25 40,16 55,16"
        fill="#fde047"
        stroke="#f59e0b"
        strokeWidth="1.5"
      />
      {/* 잎 3단 */}
      <polygon points="60,26 92,72 28,72" fill="#16a34a" />
      <polygon points="60,50 102,104 18,104" fill="#15803d" />
      <polygon points="60,78 112,138 8,138" fill="#166534" />
      {/* 눈 쌓임 */}
      <path d="M28 72 Q44 66 60 72 Q76 66 92 72 L88 67 Q60 60 32 67Z" fill="#f8fafc" opacity="0.9" />
      <path d="M18 104 Q39 97 60 104 Q81 97 102 104 L97 98 Q60 90 23 98Z" fill="#f8fafc" opacity="0.9" />
      <path d="M8 138 Q34 130 60 138 Q86 130 112 138 L106 131 Q60 122 14 131Z" fill="#f8fafc" opacity="0.9" />
      {/* 줄기 */}
      <rect x="51" y="138" width="18" height="18" rx="2" fill="#78350f" />
      {/* 장식 볼 */}
      {[
        [50, 60, "#ef4444"],
        [72, 64, "#3b82f6"],
        [40, 92, "#facc15"],
        [66, 88, "#ef4444"],
        [84, 96, "#a855f7"],
        [30, 126, "#3b82f6"],
        [54, 120, "#facc15"],
        [78, 128, "#ef4444"],
        [96, 124, "#22c55e"],
      ].map(([cx, cy, c], i) => (
        <circle
          key={i}
          cx={cx as number}
          cy={cy as number}
          r="4.2"
          fill={c as string}
          stroke="#fff"
          strokeWidth="0.8"
          className={lit ? "xmas-twinkle" : undefined}
          style={{ animationDelay: `${(i % 3) * 0.5}s` }}
        />
      ))}
    </svg>
  );
}

/** 산타 */
export function Santa({ className = "" }: { className?: string }) {
  return (
    <svg viewBox="0 0 120 150" className={className} aria-hidden>
      {/* 몸통 */}
      <path d="M22 148 Q20 92 60 84 Q100 92 98 148Z" fill="#dc2626" />
      <rect x="22" y="118" width="76" height="10" fill="#1f2937" />
      <rect x="52" y="116" width="16" height="14" rx="2" fill="#facc15" />
      <rect x="56" y="120" width="8" height="6" fill="#1f2937" />
      <path d="M57 86 L63 86 L63 148 L57 148Z" fill="#f8fafc" />
      {/* 팔 */}
      <path d="M26 100 Q8 104 10 122" stroke="#dc2626" strokeWidth="14" strokeLinecap="round" fill="none" />
      <path d="M94 100 Q112 90 110 70" stroke="#dc2626" strokeWidth="14" strokeLinecap="round" fill="none" />
      <circle cx="10" cy="124" r="7" fill="#1f2937" />
      <circle cx="110" cy="66" r="7" fill="#1f2937" />
      {/* 얼굴 */}
      <circle cx="60" cy="56" r="24" fill="#fcd9b6" />
      {/* 수염 */}
      <path d="M34 58 Q34 98 60 100 Q86 98 86 58 Q78 74 60 72 Q42 74 34 58Z" fill="#f8fafc" />
      <path d="M48 70 Q60 64 72 70 Q66 74 60 72 Q54 74 48 70Z" fill="#e2e8f0" />
      {/* 눈·코·볼 */}
      <circle cx="51" cy="52" r="2.6" fill="#1f2937" />
      <circle cx="69" cy="52" r="2.6" fill="#1f2937" />
      <circle cx="60" cy="61" r="4.5" fill="#f87171" />
      <circle cx="45" cy="60" r="3.5" fill="#fca5a5" opacity="0.7" />
      <circle cx="75" cy="60" r="3.5" fill="#fca5a5" opacity="0.7" />
      {/* 모자 */}
      <path d="M34 42 Q40 8 74 10 Q96 14 100 34 L86 40Z" fill="#dc2626" />
      <rect x="32" y="36" width="58" height="11" rx="5.5" fill="#f8fafc" />
      <circle cx="101" cy="36" r="7" fill="#f8fafc" />
    </svg>
  );
}

/** 루돌프 (빨간 코가 반짝임) */
export function Rudolph({ className = "" }: { className?: string }) {
  return (
    <svg viewBox="0 0 120 140" className={className} aria-hidden>
      {/* 뿔 */}
      <path d="M38 34 Q26 18 30 2 M30 20 Q18 16 14 6 M33 26 Q22 30 12 24" stroke="#92400e" strokeWidth="5" strokeLinecap="round" fill="none" />
      <path d="M82 34 Q94 18 90 2 M90 20 Q102 16 106 6 M87 26 Q98 30 108 24" stroke="#92400e" strokeWidth="5" strokeLinecap="round" fill="none" />
      {/* 귀 */}
      <ellipse cx="30" cy="48" rx="12" ry="6" transform="rotate(-25 30 48)" fill="#a16207" />
      <ellipse cx="90" cy="48" rx="12" ry="6" transform="rotate(25 90 48)" fill="#a16207" />
      {/* 몸 */}
      <path d="M30 138 Q28 98 60 96 Q92 98 90 138Z" fill="#a16207" />
      <path d="M46 138 Q46 108 60 106 Q74 108 74 138Z" fill="#fde68a" />
      {/* 목도리 */}
      <path d="M36 98 Q60 110 84 98 L84 108 Q60 120 36 108Z" fill="#16a34a" />
      <rect x="70" y="104" width="10" height="22" rx="3" fill="#16a34a" />
      {/* 머리 */}
      <ellipse cx="60" cy="64" rx="28" ry="32" fill="#b45309" />
      <ellipse cx="60" cy="80" rx="18" ry="14" fill="#fde68a" />
      {/* 눈 */}
      <circle cx="49" cy="58" r="4" fill="#1f2937" />
      <circle cx="71" cy="58" r="4" fill="#1f2937" />
      <circle cx="50.5" cy="56.5" r="1.3" fill="#fff" />
      <circle cx="72.5" cy="56.5" r="1.3" fill="#fff" />
      {/* 입 */}
      <path d="M52 86 Q60 92 68 86" stroke="#7c2d12" strokeWidth="2" fill="none" strokeLinecap="round" />
      {/* 빨간 코 */}
      <circle cx="60" cy="74" r="8" fill="#ef4444" className="xmas-twinkle" style={{ filter: "drop-shadow(0 0 6px #f87171)" }} />
      <circle cx="57" cy="71" r="2.2" fill="#fff" opacity="0.8" />
    </svg>
  );
}

/** 루돌프가 끄는 산타 썰매 실루엣 (하늘을 가로질러 나는 용도) */
export function SleighSilhouette({ className = "" }: { className?: string }) {
  return (
    <svg viewBox="0 0 220 60" className={className} aria-hidden>
      <g fill="#fef9c3" opacity="0.9">
        {/* 순록 3마리 */}
        {[150, 175, 200].map((x, i) => (
          <g key={i} transform={`translate(${x} ${i % 2 ? 4 : 0})`}>
            <ellipse cx="0" cy="26" rx="10" ry="5" />
            <path d="M8 22 L14 12 L16 14 L11 24Z" />
            <path d="M13 12 L10 4 M13 12 L18 5" stroke="#fef9c3" strokeWidth="1.5" fill="none" />
            <path d="M-7 29 L-11 38 M-3 30 L-4 39 M4 30 L7 38 M7 29 L11 37" stroke="#fef9c3" strokeWidth="1.8" />
            {i === 2 && <circle cx="17" cy="15" r="2.4" fill="#ef4444" className="xmas-twinkle" />}
          </g>
        ))}
        {/* 고삐 */}
        <path d="M100 30 L200 24" stroke="#fef9c3" strokeWidth="0.8" fill="none" />
        {/* 썰매 + 산타 */}
        <path d="M60 34 L110 34 Q118 34 118 24 L122 24 Q122 40 108 42 L62 42 Q54 42 52 34Z" />
        <path d="M56 46 L116 46 Q124 46 126 40" stroke="#fef9c3" strokeWidth="2" fill="none" />
        <circle cx="86" cy="20" r="7" />
        <path d="M80 18 L90 6 L96 16Z" />
        <rect x="74" y="24" width="24" height="12" rx="3" />
        <rect x="60" y="22" width="14" height="13" rx="2" />
      </g>
    </svg>
  );
}

/** 선물 상자 */
export function GiftBox({ className = "", color = "#dc2626", ribbon = "#facc15" }: { className?: string; color?: string; ribbon?: string }) {
  return (
    <svg viewBox="0 0 60 60" className={className} aria-hidden>
      <rect x="6" y="24" width="48" height="32" rx="3" fill={color} />
      <rect x="3" y="16" width="54" height="11" rx="2" fill={color} stroke="#00000022" />
      <rect x="26" y="16" width="8" height="40" fill={ribbon} />
      <path d="M30 16 Q16 2 14 12 Q14 18 30 16Z M30 16 Q44 2 46 12 Q46 18 30 16Z" fill={ribbon} />
    </svg>
  );
}

/**
 * 시간의 방 전체 배경: 겨울밤 하늘 + 눈 + 썰매 + 눈 쌓인 바닥.
 * 레이아웃의 main 패딩(px-4 py-6)을 상쇄해 화면 가로를 꽉 채운다.
 */
export function ChristmasBackdrop({ children }: { children: ReactNode }) {
  return (
    <div className="relative -mx-4 -my-6 min-h-[calc(100vh-4rem)] overflow-hidden bg-gradient-to-b from-[#0b1a3a] via-[#123566] to-[#0f3d2e] px-4 pb-28 pt-4">
      {/* 달 */}
      <div aria-hidden className="pointer-events-none absolute right-6 top-6 h-14 w-14 rounded-full bg-yellow-100 opacity-90 shadow-[0_0_40px_12px_rgba(254,249,195,0.35)]" />
      {/* 별 */}
      <div aria-hidden className="pointer-events-none absolute inset-x-0 top-0 h-40">
        {[8, 22, 37, 51, 64, 79, 90].map((l, i) => (
          <span
            key={i}
            className="xmas-twinkle absolute block h-1 w-1 rounded-full bg-white"
            style={{ left: `${l}%`, top: `${10 + ((i * 37) % 60)}%`, animationDelay: `${i * 0.3}s` }}
          />
        ))}
      </div>
      {/* 하늘을 나는 썰매 */}
      <div aria-hidden className="pointer-events-none absolute left-0 top-16 w-40 xmas-sleigh">
        <SleighSilhouette className="w-full" />
      </div>
      <Snowfall />
      {/* 눈 쌓인 바닥 + 양옆 트리 */}
      <div aria-hidden className="pointer-events-none absolute inset-x-0 bottom-0 h-28">
        <ChristmasTree className="absolute bottom-6 left-1 h-24 w-20 opacity-90" lit={false} />
        <ChristmasTree className="absolute bottom-8 right-2 h-20 w-16 opacity-80" lit={false} />
        <svg className="absolute bottom-0 h-14 w-full" preserveAspectRatio="none" viewBox="0 0 100 20">
          <path d="M0 8 Q15 0 30 7 T60 6 T100 5 L100 20 L0 20Z" fill="#f1f5f9" />
          <path d="M0 13 Q20 6 45 12 T100 10 L100 20 L0 20Z" fill="#e2e8f0" />
        </svg>
      </div>
      {/* z-index 를 주지 않는다: 주면 안쪽 확인 모달(fixed)이 앱 헤더 아래 층에 갇힌다 */}
      <div className="relative mx-auto max-w-xl">{children}</div>
    </div>
  );
}

/** 흰 바탕 콘텐츠 카드 (눈 덮인 테두리) */
export function SnowCard({ children, className = "" }: { children: ReactNode; className?: string }) {
  return (
    <div className={`relative rounded-2xl bg-white/95 p-4 shadow-xl ring-1 ring-white/60 backdrop-blur ${className}`}>
      <svg aria-hidden className="pointer-events-none absolute -top-2 left-0 h-4 w-full" preserveAspectRatio="none" viewBox="0 0 100 10">
        <path d="M2 10 Q2 2 8 3 Q12 0 18 3 Q24 -1 30 3 Q36 0 44 3 Q50 -1 58 3 Q64 0 72 3 Q78 -1 86 3 Q92 0 98 4 L98 10Z" fill="#fff" />
      </svg>
      {children}
    </div>
  );
}

/** 섹션 제목 (리본 스타일) */
export function RibbonTitle({ children }: { children: ReactNode }) {
  return (
    <div className="flex items-center justify-center">
      <span className="relative rounded-md bg-gradient-to-r from-red-700 via-red-600 to-red-700 px-5 py-1.5 text-sm font-extrabold tracking-wide text-white shadow-lg">
        <span aria-hidden className="absolute -left-3 top-1 h-full w-4 -skew-y-12 rounded-l bg-red-800" />
        <span aria-hidden className="absolute -right-3 top-1 h-full w-4 skew-y-12 rounded-r bg-red-800" />
        <span className="relative inline-flex items-center gap-2">
          <IconHolly className="h-4 w-4" />
          {children}
          <IconHolly className="h-4 w-4" />
        </span>
      </span>
    </div>
  );
}

/** 상단 뒤로가기 버튼 (어두운 배경용) */
export function XmasBackButton({ onClick, label = "뒤로" }: { onClick: () => void; label?: string }) {
  return (
    <button
      onClick={onClick}
      className="inline-flex items-center gap-1 rounded-full bg-white/10 px-3 py-1.5 text-sm font-semibold text-white ring-1 ring-white/25 backdrop-blur transition hover:bg-white/20"
    >
      ← {label}
    </button>
  );
}

/** 불러오는 중 표시. dark: 어두운 배경 위 / 기본: 흰 카드 안 */
export function XmasLoading({ label = "불러오는 중...", dark = false }: { label?: string; dark?: boolean }) {
  return (
    <div className={`flex flex-col items-center gap-3 py-10 text-sm font-semibold ${dark ? "text-white/85" : "text-gray-500"}`} role="status">
      <div
        className={`h-9 w-9 animate-spin rounded-full border-4 ${
          dark ? "border-white/30 border-t-red-400" : "border-red-100 border-t-red-500"
        }`}
      />
      <p>{label}</p>
    </div>
  );
}
