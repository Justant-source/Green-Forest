/**
 * 시간의 방 크리스마스 테마 아이콘 (인라인 SVG).
 * 이모지는 기기마다 모양이 달라 화면이 들쭉날쭉해지므로, 아이콘 역할은 전부 여기 그림으로 통일한다.
 * 모든 아이콘은 viewBox 48x48, className 으로 크기를 정한다.
 */

interface IconProps {
  className?: string;
}

const base = { viewBox: "0 0 48 48", "aria-hidden": true } as const;

/** 기억의 조각: 겹친 카드 두 장 */
export function IconCards({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="6" y="10" width="22" height="30" rx="4" fill="#fecaca" transform="rotate(-10 17 25)" />
      <rect x="18" y="8" width="24" height="32" rx="4" fill="#fff" stroke="#fca5a5" strokeWidth="1.5" />
      <polygon points="30,15 32.6,21 39,21.6 34.2,25.8 35.7,32 30,28.6 24.3,32 25.8,25.8 21,21.6 27.4,21" fill="#facc15" />
    </svg>
  );
}

/** 초침 멈추기: 스톱워치 */
export function IconStopwatch({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="20" y="3" width="8" height="6" rx="2" fill="#fde047" />
      <rect x="34" y="9" width="6" height="4" rx="1.5" fill="#fde047" transform="rotate(40 37 11)" />
      <circle cx="24" cy="27" r="17" fill="#fff" stroke="#fde047" strokeWidth="3" />
      <path d="M24 27 L24 15" stroke="#dc2626" strokeWidth="3" strokeLinecap="round" />
      <path d="M24 27 L32 31" stroke="#1f2937" strokeWidth="3" strokeLinecap="round" />
      <circle cx="24" cy="27" r="2.6" fill="#1f2937" />
    </svg>
  );
}

/** 시간의 숫자판: 숫자 격자 */
export function IconGrid({ className }: IconProps) {
  const cells = [0, 1, 2].flatMap((r) => [0, 1, 2].map((c) => ({ r, c })));
  return (
    <svg {...base} className={className}>
      {cells.map(({ r, c }) => (
        <rect
          key={`${r}${c}`}
          x={6 + c * 13}
          y={6 + r * 13}
          width="10"
          height="10"
          rx="2.5"
          fill={(r + c) % 2 === 0 ? "#fff" : "#fde047"}
        />
      ))}
      <path d="M10.5 14 L10.5 8.6 L9 9.8" stroke="#2563eb" strokeWidth="1.6" fill="none" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

/** 시간 조각 점령전: 깃발 */
export function IconFlag({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="10" y="5" width="4" height="38" rx="2" fill="#fff" />
      <path d="M14 8 Q24 3 30 9 T42 9 L42 26 Q36 31 30 26 T14 26Z" fill="#fde047" />
      <circle cx="12" cy="43" r="4" fill="#fff" opacity="0.6" />
    </svg>
  );
}

/** 시간 속 덕담: 하트 봉인 편지 */
export function IconLetter({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="5" y="11" width="38" height="27" rx="4" fill="#fff" />
      <path d="M5 15 L24 28 L43 15" stroke="#fdba74" strokeWidth="2" fill="none" />
      <path d="M24 34 C17 28.5 17 23 20.5 23 C22.4 23 24 25 24 25 C24 25 25.6 23 27.5 23 C31 23 31 28.5 24 34Z" fill="#ef4444" />
    </svg>
  );
}

/** 트로피 (랭킹) */
export function IconTrophy({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M13 8 H35 V18 C35 26 30 31 24 31 C18 31 13 26 13 18Z" fill="#fde047" />
      <path d="M13 11 H6 C6 19 9 23 14 23 M35 11 H42 C42 19 39 23 34 23" stroke="#fde047" strokeWidth="3" fill="none" strokeLinecap="round" />
      <rect x="21" y="30" width="6" height="7" fill="#f59e0b" />
      <rect x="14" y="37" width="20" height="5" rx="2" fill="#f59e0b" />
      <path d="M19 12 V19" stroke="#fff" strokeWidth="2.5" strokeLinecap="round" opacity="0.7" />
    </svg>
  );
}

/** 시계 (남은 시간) */
export function IconClock({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <circle cx="24" cy="24" r="18" fill="none" stroke="currentColor" strokeWidth="4" />
      <path d="M24 13 V24 L32 29" stroke="currentColor" strokeWidth="4" fill="none" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

/** 자물쇠 */
export function IconLock({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M15 22 V15 C15 9 19 6 24 6 C29 6 33 9 33 15 V22" stroke="currentColor" strokeWidth="4.5" fill="none" strokeLinecap="round" />
      <rect x="9" y="21" width="30" height="22" rx="5" fill="currentColor" />
      <circle cx="24" cy="31" r="3.2" fill="#fff" opacity="0.9" />
    </svg>
  );
}

/** 눈송이 */
export function IconSnowflake({ className }: IconProps) {
  const arms = [0, 60, 120];
  return (
    <svg {...base} className={className}>
      <g stroke="currentColor" strokeWidth="3" strokeLinecap="round" fill="none">
        {arms.map((a) => (
          <g key={a} transform={`rotate(${a} 24 24)`}>
            <path d="M24 5 V43" />
            <path d="M24 12 L19 7 M24 12 L29 7 M24 36 L19 41 M24 36 L29 41" />
          </g>
        ))}
      </g>
    </svg>
  );
}

/** 별 */
export function IconStar({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <polygon points="24,4 29.6,17.4 44,18.6 33,28 36.4,42 24,34.4 11.6,42 15,28 4,18.6 18.4,17.4" fill="#facc15" stroke="#f59e0b" strokeWidth="1.5" strokeLinejoin="round" />
    </svg>
  );
}

/** 종 */
export function IconBell({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M17 9 Q24 2 31 9" stroke="#16a34a" strokeWidth="3" fill="none" strokeLinecap="round" />
      <path d="M24 8 C15 8 12 16 12 24 C12 31 9 33 7 36 H41 C39 33 36 31 36 24 C36 16 33 8 24 8Z" fill="#facc15" stroke="#f59e0b" strokeWidth="1.5" />
      <circle cx="24" cy="40" r="4" fill="#f59e0b" />
      <circle cx="24" cy="9" r="3" fill="#dc2626" />
    </svg>
  );
}

/** 눈사람 */
export function IconSnowman({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <circle cx="24" cy="33" r="12" fill="#f8fafc" stroke="#cbd5e1" strokeWidth="1.5" />
      <circle cx="24" cy="16" r="8.5" fill="#f8fafc" stroke="#cbd5e1" strokeWidth="1.5" />
      <rect x="17" y="3" width="14" height="7" rx="1.5" fill="#1f2937" />
      <rect x="14" y="9" width="20" height="2.6" rx="1.3" fill="#1f2937" />
      <circle cx="21" cy="15" r="1.4" fill="#1f2937" />
      <circle cx="27" cy="15" r="1.4" fill="#1f2937" />
      <path d="M24 17.5 L30 19.5 L24 20.5Z" fill="#f97316" />
      <path d="M16 23 Q24 27 32 23 L32 26.5 Q24 30.5 16 26.5Z" fill="#dc2626" />
      <circle cx="24" cy="32" r="1.5" fill="#1f2937" />
      <circle cx="24" cy="38" r="1.5" fill="#1f2937" />
    </svg>
  );
}

/** 지팡이 사탕 */
export function IconCandyCane({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M20 43 V18 C20 11 24 7 29 7 C34 7 37 11 37 16 V19" stroke="#f8fafc" strokeWidth="9" fill="none" strokeLinecap="round" />
      <path d="M20 43 V18 C20 11 24 7 29 7 C34 7 37 11 37 16 V19" stroke="#dc2626" strokeWidth="9" fill="none" strokeLinecap="butt" strokeDasharray="5 6" />
    </svg>
  );
}

/** 산타 모자 */
export function IconSantaHat({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M8 34 Q12 8 30 8 Q40 9 43 20 L36 24 Q32 16 28 18 Q34 26 36 34Z" fill="#dc2626" />
      <rect x="4" y="31" width="36" height="10" rx="5" fill="#f8fafc" stroke="#e2e8f0" strokeWidth="1" />
      <circle cx="42" cy="22" r="5" fill="#f8fafc" stroke="#e2e8f0" strokeWidth="1" />
    </svg>
  );
}

/** 호랑가시 잎 (제목 장식) */
export function IconHolly({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M24 26 C14 30 6 26 3 16 C9 17 11 13 12 9 C18 12 24 18 24 26Z" fill="#16a34a" />
      <path d="M24 26 C34 30 42 26 45 16 C39 17 37 13 36 9 C30 12 24 18 24 26Z" fill="#15803d" />
      <circle cx="20" cy="30" r="5" fill="#dc2626" />
      <circle cx="28" cy="30" r="5" fill="#ef4444" />
      <circle cx="24" cy="36" r="5" fill="#dc2626" />
      <circle cx="18.5" cy="28.5" r="1.3" fill="#fff" opacity="0.7" />
    </svg>
  );
}
