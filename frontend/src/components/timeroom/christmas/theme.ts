/**
 * 시간의 방 크리스마스 테마 공통 스타일 토큰.
 * 화면마다 버튼·알림·모달 모양이 달라지지 않도록 여기 한 곳에서만 정의한다.
 *
 * 색의 역할:
 *  - 빨강(primary)  : 진행하는 행동 (입장·시작·재도전·보내기·확인)
 *  - 초록(nav)      : 이동·마무리 (돌아가기·읽음)
 *  - 노랑(soft)     : 보조 행동 (랭킹 보기·모두 읽음)
 *  - 흰색(ghost)    : 취소
 */

const BTN_BASE =
  "inline-flex items-center justify-center gap-1.5 rounded-xl font-black transition active:scale-[0.98] " +
  "disabled:cursor-not-allowed disabled:active:scale-100 disabled:shadow-none";

export const xmasBtn = {
  primary: `${BTN_BASE} bg-gradient-to-r from-red-600 to-red-500 text-white shadow-md disabled:from-gray-300 disabled:to-gray-300`,
  nav: `${BTN_BASE} bg-gradient-to-r from-green-700 to-emerald-600 text-white shadow-md disabled:from-gray-300 disabled:to-gray-300`,
  soft: `${BTN_BASE} bg-yellow-100 text-yellow-900 ring-1 ring-yellow-300 disabled:bg-gray-100 disabled:text-gray-400 disabled:ring-gray-200`,
  ghost: `${BTN_BASE} bg-white text-gray-700 ring-1 ring-gray-300 disabled:bg-gray-100`,
} as const;

/** 버튼 크기 (가로 꽉 채움) */
export const xmasBtnSize = {
  lg: "w-full px-5 py-3.5 text-base",
  md: "w-full px-4 py-3 text-sm",
  sm: "w-full px-3 py-2 text-sm",
} as const;

/** 흰 카드 위에 놓이는 알림 상자 */
export const xmasNotice = {
  error: "rounded-xl bg-red-50 p-3 text-sm text-red-700 ring-1 ring-red-200",
  success: "rounded-xl bg-green-50 p-3 text-sm font-semibold text-green-800 ring-1 ring-green-200",
  empty: "rounded-xl border border-dashed border-green-300 bg-green-50/70 p-4 text-center text-sm text-gray-600",
} as const;

/** 어두운 배경 위에 바로 놓이는 알림 상자 */
export const xmasNoticeOnDark = "rounded-xl bg-white p-3 text-sm text-red-700 shadow-lg ring-2 ring-red-300";

/** 확인 모달 */
export const xmasModal = {
  overlay: "fixed inset-0 z-50 flex items-center justify-center bg-black/55 px-4",
  panel: "xmas-candy-border w-full max-w-sm space-y-4 rounded-2xl p-5 shadow-2xl",
  title: "text-lg font-black text-red-700",
  body: "space-y-2 text-sm text-gray-700",
  actions: "flex gap-3 pt-1",
} as const;

/** 목록 항목(덕담 등) */
export const xmasListItem = "overflow-hidden rounded-xl bg-white ring-1 ring-red-100";

/** 작은 배지 */
export const xmasBadge = "inline-block rounded-full bg-red-600 px-2 py-0.5 text-[10px] font-black text-white";

/** 게임 안 인라인 오류 문구 */
export const xmasInlineError = "mb-3 text-center text-sm font-semibold text-red-600";

/** 게임 안 진행 상태 문구 */
export const xmasStatusText = "text-center text-sm font-semibold text-green-800";
