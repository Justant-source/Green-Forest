---
title: L3 — 컨트롤러 분류 · HTTP 매핑
last_updated: 2026-12-01
---

# backend/30-components/controller-structure

> `@RestController` / `@Controller` 개수와 HTTP 매핑 합계는 **코드가 정본**. 2026-12-01 `*Controller.java` 실측 36파일, HTTP 매핑 **234** (레거시 `QuestController` 5개·`AdminController` `/quests` 3개 삭제 반영) (TimeRoom 4컨트롤러 31개 — 2026-12-01 `POST .../flip` 추가, 2026-11-30 덕담 AI 채점 관리자 4개 + 덕담 점수 조회 1개 추가 반영).
> 계획서 스냅샷의 199는 코드와 불일치 — **코드가 정본**.

---

## §1. 매핑 분포

| 메서드 | 건수 |
|---|---|
| GET | 101 |
| POST | 60 |
| PUT | 19 |
| DELETE | 18 |
| PATCH | 20 |
| **합계** | **218** |

`ChatMessageController`는 HTTP 매핑이 없고 STOMP `@MessageMapping`만 쓴다.

---

## §2. 패키지별 컨트롤러

<!-- last-verified: 2026-09-08 -->
<!-- code-ref: backend/src/main/java/com/vgc/controller/**/*.java -->

```mermaid
flowchart TB
  subgraph api["/api 공개·회원"]
    AuthController
    UserController
    PostController
    CommentController
    BookmarkController
    CategoryController
    ProfileController
    NotificationController
    ConversationController
    PlantGrowthController
    LeaderboardController
    PlazaController
    SurveyController
    AttendanceController
    GachaController
    AnnouncementController
    WeeklyReportController
    FileServeController
    BotController
    NotifyEventController
    RequestController
  end
  subgraph admin["/api/admin"]
    AdminController
    AdminDropController
    EventAdminController
    PhotoBingoAdminController
    PhotoExhibitionAdminController
    AdminRequestController
    TimeRoomAdminController
  end
  subgraph event["/api/events & /api/time-room"]
    EventController
    PhotoBingoController
    PhotoExhibitionController
    TimeRoomController
    TimeRoomWishController
    TimeRoomTerritoryController
  end
  subgraph ws["STOMP"]
    ChatMessageController
  end
```

---

## §3. RequestMapping 목록

| 클래스 | prefix |
|---|---|
| `AuthController` | `/api/auth` |
| `UserController` | `/api/users` |
| `PostController` | `/api/posts` |
| `CommentController` | `/api/posts/{postId}/comments` |
| `BookmarkController` | `/api/posts` |
| `CategoryController` | `/api/categories` |
| `ProfileController` | `/api/profile` |
| `NotificationController` | `/api/notifications` |
| `ConversationController` | `/api/conversations` |
| `PlantGrowthController` | `/api/plant` |
| `LeaderboardController` | `/api/leaderboard` |
| `PlazaController` | `/api/plaza` |
| `SurveyController` | `/api/surveys` |
| `AttendanceController` | `/api/attendance` |
| `GachaController` | `/api/gacha` |
| `AnnouncementController` | `/api/announcements` |
| `WeeklyReportController` | `/api/weekly-reports` |
| `FileServeController` | `/api/media` |
| `BotController` | `/api/bot` |
| `NotifyEventController` | `/api/notify` |
| `RequestController` | `/api/requests` |
| `AdminController` | `/api/admin` |
| `AdminDropController` | `/api/admin/drop-transactions` |
| `EventAdminController` | `/api/admin/events` |
| `PhotoBingoAdminController` | `/api/admin/events/{eventId}` |
| `PhotoExhibitionAdminController` | `/api/admin/events/{eventId}/photo-exhibition` |
| `AdminRequestController` | `/api/admin/requests` |
| `TimeRoomAdminController` | `/api/admin/time-room/{eventId}` |
| `TimeRoomSuspicionController` | `/api/admin/time-room/{eventId}/suspicion` |
| `EventController` | `/api/events` |
| `PhotoBingoController` | `/api/events/{eventId}/photo-bingo` |
| `PhotoExhibitionController` | `/api/events/{eventId}/photo-exhibition` |
| `TimeRoomController` | `/api/time-room` |
| `TimeRoomWishController` | `/api/time-room/{eventId}/wishes` |
| `TimeRoomTerritoryController` | `/api/time-room/{eventId}/territory` |
| `ChatMessageController` | (없음) `/app/chat/{conversationId}` |

경로 권위: 각 파일의 `@RequestMapping`.

`SurveyController` `/api/surveys`: 생성(`POST /`)은 로그인 회원. `PATCH .../close`, `PATCH .../close-by-post/{postId}`는 작성자 또는 관리자. `GET /{id}/votes`는 관리자, 또는 비익명 설문의 작성자. `PATCH /{id}/meta`, `PATCH /{id}/options/{optionId}`, `DELETE .../options/{optionId}`, `POST /{id}/admin-options`는 작성자 또는 관리자. 배송여부 변경은 관리자만 반영. 일반 회원이 보낸 공지/배송/참여자추가 플래그는 서버에서 무시한다. `closesAt`은 타임존 없는 벽시계(서울 시각)로 저장·비교한다.

**시간의 방 (TimeRoom) — 4개 컨트롤러, 25개 엔드포인트.**

`TimeRoomController` `/api/time-room` (인증 필수): 회원 참여 엔드포인트 8개 (2026-12-01 `flip` 추가, 아래 "2026-12-01 보안·공정성 보강").
- `POST /{eventId}/enter` — 참가 등록 (사용자-이벤트 UNIQUE).
- `GET /{eventId}/state` — 현재 상태 조회. 퀘스트별 `locked`·`openAtMs`(오픈 시각: `TimeRoomPolicy.questOpenAt` = 종료 시각 1초 전 날짜의 09/11/13/15/17시 KST — 기억 카드 09·스톱워치 11·숫자 그리드 13·감사(GOOD_WORDS) 15·점령전(TERRITORY) 17, 2026-11-30 감사↔점령전 교체. 퀘스트 목록·랭킹 탭 순서도 이 순서(`TimeRoomQuestRegistry.FIXED_ORDER`). TIME_ROOM 생성·연장 시 오픈 시각이 [startAt, endAt) 밖이면 400). 잠긴 퀘스트는 title `???`로 마스킹. 관리자(ADMIN)는 잠금 면제. 재도전 비용은 전 퀘스트 10💧. `nextAttemptCost`는 시작(begin) 전 미제출 시도가 있으면 0.
- `POST /{eventId}/quests/{key}/attempts` — 퀘스트 시작. Idempotency-Key 헤더 선택 사항. 비용 차감 (`UserRepository.deductDrops`, 원자적). 오픈 전 퀘스트(시작·제출·덕담·점령)는 403 "아직 열리지 않은 퀘스트예요. HH시에 열려요.". 사용자 행 `SELECT ... FOR UPDATE` 직렬화. 5초 이내 재요청은 같은 시도 반환, 시작(begin) 전 미제출 시도는 무과금으로 새 문제를 다시 발급(같은 attemptId), 시작 후 이탈한 시도는 사용한 것으로 센다.
- `POST /{eventId}/quests/{key}/attempts/{attemptId}/begin` — 게임 시작 확정. start payload `_begunAtMs` 에 서버 시각 기록(멱등). 채점 시간 기준점. 제출된 시도·비활성 이벤트는 409.
- `POST /{eventId}/quests/{key}/attempts/{attemptId}/submit` — 퀘스트 제출·채점. begin 한 시도만 클라이언트 경과 시간을 [서버-3초, 서버+50ms] 범위에서 채택, 그 외는 서버 측정 시간(0점 처리 없음). 제출 본문·서버/클라이언트 경과를 start payload `_audit` 에 기록.
- `GET /{eventId}/ranking?questKey=OVERALL|<KEY>` — 탭별 전 참가자 순위 목록(`rank,userId,nickname,score,me`). 1~3위 `score`는 잠금 해제(아래) 전에는 null, 해제 중이면 공개(`unlockedUntilMs`·`serverNowMs`). 잠긴 퀘스트는 `locked=true`·빈 목록. `GOOD_WORDS` 탭은 저장 점수 순위(검토 확정·제외와 무관. 2등 시상은 이 순위에서 사용자 단위 제외자를 뺀 1위)이고 항목에 `sentCount`(덕담 보낸 상대 수)·`receivedCount`(덕담 보내 준 사람 수)를 더한다(다른 탭은 null). 점령전/종합은 점수 동기화 후 계산. 이벤트가 ACTIVE 가 아니면 1~3위 점수도 모두 공개.
- `POST /{eventId}/ranking/top` — body `{questKey, rank(1~3, 기본 1)}`. 해당 순위 1개의 점수만 잠금 해제 (10💧 차감, 그 탭의 그 순위만 1분간 공개, Idempotency-Key 선택). 같은 순위 해제 중 재요청·해당 순위 참가자 없음은 무과금. 이벤트 종료 후 409. 응답 `top[{rank,nickname,score}]`(요청한 순위 1건). `GET /ranking` 은 `unlockedUntilMsByRank`(해제된 순위→만료 epoch ms)를 함께 준다. 이전 `/ranking/first`·`/ranking/second`·`/ranking/me`는 삭제.

`TimeRoomWishController` `/api/time-room/{eventId}/wishes` (인증 필수): 덕담 엔드포인트 8개. 덕담 순위는 `GET /ranking?questKey=GOOD_WORDS`(위). GOOD_WORDS 점수 = 보낸 덕담 points 합(1개당 기본 150 + AI 채점 가산 0~50, 최대 5명) + 받은 덕담 가산(받은 덕담 points 합 / 20, .5 올림). **상한 없음 — 1000점 초과 허용** (2026-11-30 사용자 결정, `WishAiScoring.questScore(sent, received)`, `TimeRoomScoreService.setScoreUncapped`). 덕담 전송·채점·재채점·수동 가산 때 보낸 사람과 받는 사람 점수를 모두 다시 계산한다.
- `GET /targets` — 덕담 대상 목록(`id,nickname,name,alreadySent`). 대상 = 가입자 전원(ADMIN 제외, 시간의 방 입장 여부 무관) + 입장한 ADMIN, 본인 제외. `POST`도 받는 사람 입장을 요구하지 않는다(ADMIN만 입장 필요). 2026-11-30 미입장 가입자 누락 버그 수정. 대상 선택은 실명(`name`)으로 하므로 일반 사용자에게도 실명을 준다(2026-11-30 사용자 결정). 프론트는 `실명 님`(직함 지정자는 `실명 직함님`) 드롭다운으로 표시.
- `POST /` — 덕담 전송 `{toUserId,message(1~100자, trim 후 길이)}`. 수신자별 멱등. 트랜잭션 첫 문장에서 보내는 사람·받는 사람 `users` 행을 id 오름차순으로 FOR UPDATE (A→B·B→A 동시 전송 시 INSERT FK 검사 S 락과 엇갈리던 데드락 방지, 2026-11-30). 저장 후 `aiStatus=PENDING`·150점으로 응답하고, 커밋 후 AI 채점을 비동기로 요청한다.
- `GET /mine` — 내가 보낸 덕담(`readAt` 포함). 추가 필드 `aiStatus`(null이면 `PENDING`)·`points`·`aiCriteria`(`episode` 0~20·`specific` 0~15·`impact` 0~10·`tailoredWish` 0~5 기준별 획득 가산 int, 게이트·중복이면 전부 0, DONE 또는 관리자 수동 가산이 있을 때만)·`aiComment`(한 줄 평). 게이트·중복 사유는 노출하지 않는다.
- `GET /received` — 내가 받은 덕담(언제든, 종료 후에도). AI 필드 4개(`aiStatus`·`points`·`aiCriteria`·`aiComment`)는 모두 null (받는 사람에게 점수 비공개).
- `GET /score` — 내 덕담 점수 구성 `{sentPoints, receivedBonus, receivedCount, total}`. 받은 덕담의 개별 점수는 주지 않고 합산 가산만.
- `POST /{wishId}/read` — 읽음 처리(수신자만).
- `POST /read-all` — 모두 읽음.
- `GET /unread-count` — 안 읽은 수.

`TimeRoomTerritoryController` `/api/time-room/{eventId}/territory` (인증 필수): 시간 조각 점령전(`TERRITORY`) 엔드포인트 2개. 응답의 시각은 모두 epoch ms.
- `GET /` — 5x5 보드(칸 소유자 id·닉네임·잠금 만료) + 내 보유 칸 수·누적 보유 시간(`myHoldMs`)·쿨다운·실시간 내 점수(`myScore`, 종료 전 1위 999·종료 후 `scoreFinal=true` 이면 1000) (클라이언트가 `myHoldMs` 기준으로 보간). `onlineCount` = 최근 10초 안에 보드를 조회(또는 점령)한 사용자 수(나 포함, 백엔드 메모리 전용 — 재시작 시 10초 안에 다시 참). 프론트 2초 폴링이 접속 신호. 순위는 응답·push에 포함하지 않으며, 다른 퀘스트와 같이 랭킹 목록(`GET /ranking`)으로 조회하며 1~3위 점수만 `/ranking/top`(10💧, 1분간 공개)으로 확인한다.
- `POST /claim` — 칸 점령 `{cell:0..24}`. 사용자 행 FOR UPDATE → 칸 행 FOR UPDATE 순으로 직렬화(READ_COMMITTED). 잠금 10초·쿨다운 3초·최대 4칸. 400(내 칸/종료)·403(미입장)·409(잠금/쿨다운/최대/DB 잠금 경합). 커밋 후 `/topic/time-room/{eventId}/territory` 로 공개 보드를 push(150ms 합치기). 2026-11-30 이벤트 당시 운영은 `NEXT_PUBLIC_WS_URL` 미설정으로 2초 폴링이 주 채널이었다(2026-12-01 부터 프론트가 API 기본 URL 에서 `wss://…/ws` 를 유도). 본문의 선택 필드 `trusted`(클릭 `isTrusted`)는 클라이언트 자기 신고라 약한 신호로만 쓰고, 서버가 관측한 IP·User-Agent 수·호출 간격 변동계수·종료 후 호출 수를 의심 리포트에 함께 싣는다(메모리 카운터, 임계 초과 시 WARN 로그).

`TimeRoomAdminController` `/api/admin/time-room/{eventId}` (관리자): 시상 관리 엔드포인트 9개 + 봇 검토 5개 + 덕담 AI 채점 4개(아래 `/wishes/...`).
- `GET /wishes/grades` — 덕담 채점 현황. `{enabled, summary:{pending,grading,done,failed,total}, items:[wishId, fromUser·toUser 이름, message, aiStatus, aiAttempts, aiBonus, overrideBonus, effectiveBonus, points, gradedAt, detail(Verdict JSON)]}`. status NULL 은 pending 으로 집계.
- `POST /wishes/{wishId}/regrade` — 재채점 큐 등록 (204).
- `POST /wishes/regrade-outstanding` — 미완료(NULL·PENDING·FAILED) 덕담 일괄 재채점 큐 등록 → `{queued: n}`.
- `PUT /wishes/{wishId}/override` — body `{bonus: number|null}` 관리자 수동 가산(0~50, null = 해제). 저장 후 보낸 사람 점수 재계산. 응답은 해당 item.
- `GET /results` — 순위 미리보기.
- `POST /awards/finalize[?force=true]` — 시상 확정 (비관적 락). 이벤트 종료 전 409. 순위 대상 4개 퀘스트(MEMORY_CARDS·STOP_WATCH·NUMBER_GRID·TERRITORY) 1위 확정이 모두 없으면 409, 확정 이후 보정 1위가 바뀐 퀘스트가 있으면 409. 시상은 제외를 반영한 보정 순위로 계산(제외 없으면 원본과 동일). 1등 = 보정 종합 1위, 2등 = 퀘스트별 1위(고정 순서 MEMORY_CARDS·STOP_WATCH·NUMBER_GRID·GOOD_WORDS·TERRITORY, 1등·기존 2등 수상자는 건너뜀, 최대 5명). GOOD_WORDS 2등은 저장 점수 순위에서 사용자 단위 제외(점령전 제외)된 사람을 뺀 1위. `finalize` 는 1·2등만 저장하고(이미 1·2등이 있으면 기존 결과 반환) 3등은 참여자 동기화로 채운다. `force=true` 는 1·2등만 삭제 후 재계산하되 1·2등 중 지급 처리된 상이 있으면 409 (3등 수령 기록은 유지).
- `GET /awards[?status=PENDING|DELIVERED]` — 상품 수령 관리 목록 (뽑기 수령 관리와 동일). 호출 시 참여자 3등(트리) 상을 먼저 동기화(멱등). 참여자 = 관리자 제외, 퀘스트 기록 제출·감사 전송·점령전 칸 점령 중 하나라도 있는 사람. 1등(호텔 숙박권)·2등(텀블러)은 `finalize` 후에만 포함. 항목: `id, userId, userNickname, userName, tier(FIRST|SECOND|PARTICIPANT), tierLabel(1등|2등|3등), prizeName, questKey, delivered, deliveredAt, deliveryMemo`. 미수령은 1등→2등(퀘스트 순)→3등, 수령완료는 최근 수령 순.
- `PATCH /awards/{id}/deliver` body `{memo?}` — 수령 완료 처리 (한 방향, 이미 완료면 그대로, 메모 최대 255자). 다른 이벤트의 상이면 404.
- `GET /entries` — 참가자 목록.
- `POST /entries` — 수동 참가자 추가 (멱등).
- `GET /non-entrants` — 미입장자 목록.
- `GET /attempts?questKey=&limit=50` — 제출된 시도 감사 목록(점수순, `serverElapsedMs·clientElapsedMs·begun·flags[NOT_BEGUN, CLIENT_GAP>1.5s, NO_AUDIT]`).
- `GET /attempts/{attemptId}` — 시도 1건의 `_audit` 원본(제출 본문 포함).
- `GET /review` — 봇 검토 화면 데이터: 퀘스트별 원본/보정 점수 순위, 1위 확정 상태(`stale`), 보정 종합 순위, 활성 제외 목록.
- `POST /exclusions` `{questKey, userId, attemptId?, reason(1~300자)}` — 기록 제외. MEMORY_CARDS·STOP_WATCH·NUMBER_GRID 는 시도 단위(`attemptId` 필수, 남은 정상 시도 중 최고점 인정), TERRITORY 는 사용자 단위(`attemptId` 금지, 나머지 사용자 점수 재계산). 원본 점수는 변경하지 않음. 같은 활성 제외는 멱등. 퀘스트 확정 중이거나 시상 확정 후 409.
- `DELETE /exclusions/{id}` — 제외 복구(`revoked_at` 기록). 409 조건 동일.
- `POST /quests/{questKey}/confirm` — 보정 순위 현재 1위를 확정(재확정은 덮어쓰기). 이벤트 종료 전·시상 확정 후 409.
- `DELETE /quests/{questKey}/confirm` — 확정 취소. 시상 확정 후 409.

공개 랭킹(`GET /api/time-room/{eventId}/ranking`)은 해당 퀘스트가 확정된 경우에만 보정 순위, 종합은 4개 퀘스트가 모두 확정된 경우에만 보정 순위를 쓴다. 그 외에는 기존과 동일한 원본 순위.

`TimeRoomSuspicionController` `GET /api/admin/time-room/{eventId}/suspicion?questKey=` (관리자): 봇 의심 리포트(읽기 전용). 사용자별 `level`(HIGH/MEDIUM/NONE)·`reasons`·`flaggedAttempts[evidence]`·`metrics`. 신호: 기억의 조각 8~9회 완주, 초침 ±20ms 반복·CLIENT_GAP, 숫자판 8/10초 미만, 입력 로그(`inputs`·`untrusted`: 비신뢰 입력·60ms 미만 간격·간격 변동계수·중앙 좌표), `/begin` 누락, 시도 40회 초과, 점령전 잠금 해제 직후 200ms 내 점령·3시간 연속 활동·간격 변동계수·보드 조회율·비신뢰 클릭(메모리 카운터, 재시작 시 초기화). 임계값은 `TimeRoomSuspicionService` 상수. 표시만 하며 차단하지 않는다.

퀘스트 제출 본문의 선택 필드 `inputs`(최대 200개 `[tMs, xPct, yPct, trusted]`)·`untrusted` 는 채점에 쓰지 않고 `_audit` 에만 남는다. 제출 본문 직렬화가 4000자를 넘으면 `inputs` 를 먼저 빼고(`inputsDropped:true`) 그래도 크면 기존처럼 크기만 기록.

Idempotency-Key 범위: 사용자별 스코프.

`RequestController` 카탈로그: `GET /api/requests/snacks/categories`(사용자에게 **보이는 상품이 있는 분류만**), `GET /api/requests/snacks/catalog?category=`(`category` 생략·공백·`ALL`이면 전체 분류).
관리자 화면 닉네임(실명) 표기를 위해 `GachaController` `/admin/draws`, `AdminController` `/gacha/deliveries`, `AdminRequestController` 간식·비품 목록 응답에 `userName`(실명)이 포함된다.

`AdminRequestController` 카탈로그: `GET /api/admin/requests/catalog/categories`(12분류 전부), `GET /api/admin/requests/catalog?category=`, `PATCH /api/admin/requests/catalog/{id}/visibility`, `PATCH /api/admin/requests/catalog/categories/{category}/visibility`, `POST /api/admin/requests/catalog/sync`(관리자 버튼만, 쿨다운 없음).
이력: `GET /api/admin/requests/snacks/history`, `GET /api/admin/requests/supplies/history`.
구매 완료 → 거절 변경: `POST /api/admin/requests/snacks/{id}/reject-purchased` (body: `reason`, `note`; PURCHASED만 허용, 사용자에게 거절 알림).

---

## §4. NotifyTokenFilter

`/api/notify/**`만 검사한다. Bearer 토큰을 timing-safe 비교하고 `ROLE_NOTIFY_POLLER`를 심는다.

코드: `backend/src/main/java/com/vgc/security/NotifyTokenFilter.java`
등록: `backend/src/main/java/com/vgc/config/SecurityConfig.java`

## 2026-12-01 보안·공정성 보강

**권한.**
- `/api/admin/**` 는 `SecurityConfig` 에서 `hasRole("ADMIN")`. `JwtAuthenticationFilter` 가 요청마다 `users.role` 을 읽어 `ROLE_ADMIN` 을 부여한다. 비관리자는 403. `AdminController` 의 출석·뽑기 관리 메서드에도 `getAdminUser` 를 추가했다.
- `/api/bot/**`: `BotTokenFilter` 종전 동작 유지(기본값 `CHANGEME`). fail-closed 전환은 polling 소비자 수정 후로 보류.
- `GET /api/users/{id}`: 타인 조회는 공개 필드만(id·nickname·name·식물·직업·속성·난이도·파티·totalDrops·createdAt). 이메일·전화·주소·생일·role 제외. `GET /api/users/me` 는 전체.
- `GET /api/auth/find-id`: IP 당 10분 5회, 로그인 실패: IP 당 10분 10회. 초과 시 429 `{"message": ...}`. IP 는 `CF-Connecting-IP` → `X-Real-IP` → `X-Forwarded-For` 마지막 홉 → remoteAddr (`security/ClientIp`).
- STOMP: 유효한 JWT 없는 CONNECT 거부, 인증 없는 SUBSCRIBE/SEND 거부, `/topic/messages/{conversationId}` 는 대화 참여자만 (`config/StompSubscriptionGuard`).
- 오류 응답: `com.vgc` 코드가 던진 메시지만 그대로 노출, 그 외(DataAccess·NPE 등)는 "서버 오류가 발생했습니다". `server.error.include-message=never`.

**시간의 방 미니게임.**
- `POST /api/time-room/{eventId}/quests/{key}/attempts/{attemptId}/flip` `{index:0..15, seq}` → `{index, symbol, seq, matched}`. 기억 카드 배치는 시작 payload 에 없다(`cardCount` 만). 점수는 서버 뒤집기 기록(`_flips`)으로 계산. `seq` = 지금까지 기록된 뒤집기 수(0부터), 같은 `seq`·같은 카드 재전송은 중복 기록하지 않는다. 409: 시작 전·제출 후·이미 열린 카드·순서 불일치.
- 숫자판 제출: `{cells:[칸 위치 0..24 …], tapTimes:[ms …], clientElapsedMs}`. 서버가 `layout` 으로 숫자를 복원한다. 탭 간격 중앙값 80ms 미만 또는 25탭 2.5초 미만이면 0점(`IMPOSSIBLE_TAP_TIMING`). 예전 `taps` 계약은 새 시도에서 0점.
- 경과시간: 클라이언트 값은 서버 값보다 최대 1000ms(스톱워치 400ms) 빠를 때만 채택.
- 시작: begin 후 미제출 시도가 180초 안이면 새 시작 409. begin 전 미제출 시도 재입장은 무료이되 기존 payload 재사용. `Idempotency-Key` 는 사용자·이벤트·퀘스트 단위로 스코프.
- 시도 행에 `start_ip`·`start_user_agent`·`submit_ip`·`submit_user_agent` 저장.
- `TIME_ROOM_OPEN_ALL` 은 `dev` 프로필에서만 적용.
- 감사(GOOD_WORDS) 전송은 `startAt`~`endAt` 밖이면 거부. 점령은 칸 잠금 뒤 `endAt` 을 다시 확인.
- 시상 확정(`finalize`): 점수 동기화를 트랜잭션 밖에서 먼저 수행. 기존 수상 행이 기대 집합과 같으면 그대로 반환, 부분집합이면 누락분만 추가, 다르면 409(force 필요).

**물방울.** 잔액 증감은 전부 원자적 UPDATE(`UserRepository.addDrops`/`deductDrops`/`adjustDropsClamped`). 뽑기·선물은 잔액 부족 시 400. `User` 는 `@DynamicUpdate`.

