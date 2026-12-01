---
title: L3 — 페이지 · Context · 컴포넌트
last_updated: 2026-12-01
---

# frontend/30-components/component-tree

> `page.tsx` 목록은 아래 표가 정본. 요청 탭 라우트가 추가됐다.

---

## §1. App Router 페이지

| 경로 | 파일 |
|---|---|
| `/` | `frontend/src/app/page.tsx` |
| `/login` | `frontend/src/app/login/page.tsx` |
| `/register` | `frontend/src/app/register/page.tsx` |
| `/posts/new` | `frontend/src/app/posts/new/page.tsx` |
| `/posts/[id]` | `frontend/src/app/posts/[id]/page.tsx` |
| `/posts/[id]/edit` | `frontend/src/app/posts/[id]/edit/page.tsx` |
| `/posts/[id]/survey-edit` | `frontend/src/app/posts/[id]/survey-edit/page.tsx` |
| `/admin` | `frontend/src/app/admin/page.tsx` (뽑기 탭: 선물 뽑기 묶음 수정·묶음 활성화/비활성화; 시간의 방 탭: 번들 토글·상태 관리; 사용자 표기는 `lib/displayName.ts` 닉네임(실명)) |
| `/events` | `frontend/src/app/events/page.tsx` |
| `/events/[id]` | `frontend/src/app/events/[id]/page.tsx` |
| `/attendance` | `frontend/src/app/attendance/page.tsx` |
| `/attendance/me` | `frontend/src/app/attendance/me/page.tsx` |
| `/gacha` | `frontend/src/app/gacha/page.tsx` (회원 선물 뽑기 보장 상품 섹션 포함) |
| `/gacha/me` | `frontend/src/app/gacha/me/page.tsx` |
| `/garden` | `frontend/src/app/garden/page.tsx` |
| `/ranking` | `frontend/src/app/ranking/page.tsx` |
| `/notifications` | `frontend/src/app/notifications/page.tsx` |
| `/profile` | `frontend/src/app/profile/page.tsx` |
| `/profile/birthday` | `frontend/src/app/profile/birthday/page.tsx` |
| `/profile/shipping` | `frontend/src/app/profile/shipping/page.tsx` |
| `/requests` | `frontend/src/app/requests/page.tsx` (→ `/requests/snacks`) |
| `/requests/snacks` | `frontend/src/app/requests/snacks/page.tsx` |
| `/requests/supplies` | `frontend/src/app/requests/supplies/page.tsx` |
| `/requests/mine` | `frontend/src/app/requests/mine/page.tsx` |
| `/time-room/[id]` | `frontend/src/app/time-room/[id]/page.tsx` |

레이아웃: `frontend/src/app/layout.tsx`. 요청 셸: `frontend/src/app/requests/layout.tsx`.

`BottomNav` 로그인 후: 광장 / 출석 / 뽑기 / 요청(`/requests/snacks`) / 마이가든. `/ranking`은 하단 네비에 없다. `/garden`은 직업·속성·난도·EXP·파티 칸을 보여 주지 않고, 물방울 탭에도 파티 랭킹 링크가 없다.

---

## §2. Context

`AuthContext` · `CategoryContext` · `EventModeContext` — 경로와 역할은 `docs/frontend/10-context.md`.

---

## §3. 컴포넌트 분류

| 종류 | 예 |
|---|---|
| 셸 | `Header.tsx`, `BottomNav.tsx`, `GridFeed.tsx`, `GridItem.tsx`, `TitleCard.tsx` |
| 게시·설문 | `PostContent.tsx`, `PostDetail.tsx`, `CommentSection.tsx`, `SurveyView.tsx`, `SurveyCreateForm.tsx` |
| 기능 | `GachaDrawModal.tsx`, `AttendanceBoard.tsx`, `PlantGrowthBadge.tsx` |
| 이벤트 | `frontend/src/components/events/` (photobingo, photoexhibition, timeroom, `EventModeBanner.tsx`) |
| 시간의 방 | `frontend/src/components/timeroom/` — 덕담 `quests/GoodWords.tsx`: 현재 점수 = `GET /wishes/score` 의 `total`(보낸 덕담 합 + 받은 덕담 가산, 1000 초과 가능), 보낸 덕담 카드 오른쪽 하단에 점수만 굵은 초록 글씨(채점 전에는 점 3개가 파도처럼 출렁이는 `globals.css` `.wish-wave-dot` 애니메이션, 채점 기준·한 줄 평은 비노출), 퀘스트 설명 박스(QuestGuide) 없음. 화면 표시 이름은 "시간 속 감사"(퀘스트 제목 `GoodWordsQuestHandler.title`), 사용자·관리자 화면 문구는 "덕담" 대신 "감사"(코드 식별자·채점 프롬프트는 그대로). 점령전 `quests/Territory.tsx` 는 "실시간" 오른쪽에 접속 인원 `N명`(보드 응답 `onlineCount`, 2초 폴링 갱신). 랭킹 `TimeRoomRankingPanel` 에 덕담 탭이 있고 닉네임 아래 "보냄 N명 · 받음 N명" 표시, PENDING/GRADING 이 있으면 5초 폴링(최대 5분). 크리스마스 테마. `christmas/ChristmasDecor.tsx`(인라인 SVG 산타·루돌프·트리·썰매, 눈 내림, 전구 줄, `ChristmasBackdrop`·`SnowCard`·`RibbonTitle`·`XmasLoading`), `christmas/XmasIcons.tsx`(아이콘은 이모지 대신 SVG로 통일), `christmas/theme.ts`(버튼·알림·모달 공통 스타일 토큰 — 화면별로 따로 정의하지 않는다), 애니메이션은 `globals.css`의 `xmas-*` 클래스(`prefers-reduced-motion` 시 정지) |
| 관리 | `frontend/src/components/admin/DropHistoryPanel.tsx`, `RequestAdminPanel.tsx`, `TimeRoomAdminPanel.tsx` (시간의 방: 시상 확정·재계산(force), 상품 수령 탭(뽑기 수령 관리와 동일: 미수령/수령완료·메모·수령 완료, 3등 트리는 참여자 자동 등록·1·2등은 시상 확정 후, 탭이 열려 있으면 10초 자동 갱신·새로고침 버튼), 시도 감사 탭, 봇 검토·1위 확정 탭), `TimeRoomBestWishesPanel.tsx` (베스트 덕담 순위: 실명 `ㅇㅇㅇ 님이 → ㅇㅇㅇ 님에게` + 본문, 점수→기준 단계 합→먼저 보낸 순, 채점 전·게이트·중복 제외, 상위 N·큰 글씨·전체 복사, 공개 낭독용. `/wishes/grades` 재사용), `TimeRoomWishGradesPanel.tsx` (덕담 AI 채점 현황·재채점·미완료 일괄 재채점·수동 가산, `TimeRoomReviewPanel.tsx` 에 마운트) |
| 요청 | `frontend/src/components/requests/SnackCard.tsx`, `MyRequestList.tsx`, `SnackCategoryTabs.tsx` |
| 관리 · 간식 주문 | `frontend/src/components/admin/snack/` — `SnackPendingView.tsx`(대기), `SnackHistoryView.tsx`(이력), `SnackBatchesView.tsx`(주문 회차), `SnackBatchForm.tsx`(회차 입력 폼, 구매 모달·회차 편집 공용), `snackUi.tsx`(품절 의심 배지·권장 수량·일괄 결과 문구·CSV/JSON 내보내기 버튼). 모두 `RequestAdminPanel.tsx`에 마운트 |

요청 셸 탭: 간식 / 사무용품 / **내 요청**(`/requests/mine`). 내 요청은 간식·사무용품 이력을 **조회만** 한다(취소 없음). 관리자가 구매·거절·사유를 바꾸면 이 목록이 다시 불러와 상태가 맞춰진다. 요청 알림(`NotificationType.REQUEST`)은 `/requests/mine`으로 간다.

`/requests/snacks`는 맨 왼쪽 **전체** 탭으로 보이는 상품을 모두 본다. 상품 이름 검색과 **신청된 것만**은 전체 탭에만 있다. 그 오른쪽은 보이는 상품이 있는 SSG 분류 탭이다. 상품 사진은 `https://www.ssg.com/item/itemView.ssg?itemId={ssg_item_id}` 로 새 탭을 연다. 관리자 카탈로그는 12분류를 모두 보여 숨김을 설정한다. 관리자 요청 탭은 **대기 / 이력**으로 구매·거절 기록을 본다. 간식은 **주문 회차**가 하나 더 있다.

관리자 간식 주문 흐름(API는 모두 `/api/admin/requests` 하위, `lib/api.ts`):

- **대기**: 품목 그룹마다 신청 인원·수량, 권장 주문 수량(`suggestedOrderQty`), 기본 주문 수량 입력(1–50, blur/Enter 시 `PATCH /catalog/{id}/default-order-qty`), 판매 상태 배지(`SOLD_OUT` → "품절 의심", `IN_STOCK` → 작은 "판매중", `UNKNOWN` 숨김), 재고 확인 시각(KST)을 보인다. 그룹 체크박스(품목 전체 = `catalogItemIds`)와 줄 체크박스(`requestIds`)로 고른다. 상단 고정 바: 선택 n건 · 일괄 구매 완료 · 일괄 거절 · 재고 확인(선택 품목, 없으면 서버 기본 대상, `POST /catalog/stock-check`) · CSV/JSON 내보내기(`status=PENDING`).
- **일괄 구매 완료** 모달: 품목별 실주문 수량(기본 = 품목 전체 선택 시 권장 수량, 일부 선택 시 max(선택 수량, 기본 주문 수량)), SSG 주문번호(≤40), 총 결제금액, 배송 구분(주간배송/택배/혼합), 도착 예정일(`YYYY-MM-DD`), 메모(≤200). "회차 기록 없이 완료"를 켜면 `batch` 없이 보낸다. `POST /snacks/bulk` `action=PURCHASE`.
- **일괄 거절**: 기존 거절 사유 모달을 재사용해 `POST /snacks/bulk` `action=REJECT`. 결과의 `skipped`는 패널 상단 안내에 보인다. 줄 단위 구매 완료·거절 버튼은 그대로 남는다(기존 엔드포인트).
- **이력**: 상태 필터(전체/구매 완료/거절 → `GET /snacks/history?status=`), 거절 행 체크박스 + 일괄 "대기로 복구"(`action=RESTORE_PENDING`). 행별 메모(알림 전송 체크, 비우고 알림 끄면 삭제 → `POST /snacks/{id}/memo`), 거절 행의 "대기로 복구"·"구매 완료로 변경"(선택 메모, `POST /snacks/{id}/restore`), 구매 완료 행의 "거절로 변경"(기존). 배지: "재입고됨"(`restockSuspected`), "품절 의심", 회차 번호. CSV/JSON 내보내기는 현재 필터 상태로.
- **주문 회차**: `GET /snacks/batches?limit=50` 목록(주문번호·금액·배송 구분·도착 예정일·품목별 주문/신청 수량), 편집 모달 → `PATCH /snacks/batches/{id}`.
- 내보내기는 `fetch` + Bearer 헤더 → blob 저장. 파일명은 `Content-Disposition`.

`/requests/mine`: 간식 신청에 `adminMemo`가 있으면 "관리자 메모"와 메모 날짜(KST)를 보인다. 간식 수량은 서버 규칙상 1개 고정이라 수량 스테퍼를 두지 않는다.

`/posts/new` 카테고리 선택: 퀘스트 타일은 숨긴다. **투표**(`survey`) 타일은 로그인 회원 전원에게 보이며 `SurveyCreateForm`으로 이어진다. 공지 배너·상품 배송·참여자 항목 추가는 관리자 폼에만 있다. 작성자는 투표를 수정·강제 종료할 수 있다. `/posts/[id]/survey-edit`는 작성자 또는 관리자. 종료 시각은 입력값을 그대로 저장·표시한다(UTC 변환 없음).

API 클라이언트: `frontend/src/lib/api.ts`, `frontend/src/lib/events/api.ts`.
