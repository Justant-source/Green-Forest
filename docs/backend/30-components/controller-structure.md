---
title: L3 — 컨트롤러 분류 · HTTP 매핑
last_updated: 2026-11-29
---

# backend/30-components/controller-structure

> `@RestController` / `@Controller` 개수와 HTTP 매핑 합계는 **코드가 정본**. 2026-11-29 `*Controller.java` 실측 36파일, HTTP 매핑 **218** (TimeRoom 4컨트롤러 +19).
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
    QuestController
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
| `QuestController` | `/api/quests` |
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
| `EventController` | `/api/events` |
| `PhotoBingoController` | `/api/events/{eventId}/photo-bingo` |
| `PhotoExhibitionController` | `/api/events/{eventId}/photo-exhibition` |
| `TimeRoomController` | `/api/time-room` |
| `TimeRoomWishController` | `/api/time-room/{eventId}/wishes` |
| `TimeRoomTerritoryController` | `/api/time-room/{eventId}/territory` |
| `ChatMessageController` | (없음) `/app/chat/{conversationId}` |

경로 권위: 각 파일의 `@RequestMapping`.

`SurveyController` `/api/surveys`: 생성(`POST /`)은 로그인 회원. `PATCH .../close`, `PATCH .../close-by-post/{postId}`는 작성자 또는 관리자. `GET /{id}/votes`는 관리자, 또는 비익명 설문의 작성자. `PATCH /{id}/meta`, `PATCH /{id}/options/{optionId}`, `DELETE .../options/{optionId}`, `POST /{id}/admin-options`는 작성자 또는 관리자. 배송여부 변경은 관리자만 반영. 일반 회원이 보낸 공지/배송/참여자추가 플래그는 서버에서 무시한다. `closesAt`은 타임존 없는 벽시계(서울 시각)로 저장·비교한다.

**시간의 방 (TimeRoom) — 4개 컨트롤러, 19개 엔드포인트.**

`TimeRoomController` `/api/time-room` (인증 필수): 회원 참여 엔드포인트 6개.
- `POST /{eventId}/enter` — 참가 등록 (사용자-이벤트 UNIQUE).
- `GET /{eventId}/state` — 현재 상태 조회. 퀘스트별 `locked`·`openAtMs`(오픈 시각: 이벤트 종료일 09/11/13/15/17시 KST, `TimeRoomPolicy.QUEST_OPEN_HOURS`). 잠긴 퀘스트는 title `???`로 마스킹. 관리자(ADMIN)는 잠금 면제. 재도전 비용은 전 퀘스트 10💧.
- `POST /{eventId}/quests/{key}/attempts` — 퀘스트 시작. Idempotency-Key 헤더 선택 사항. 비용 차감 (`UserRepository.deductDrops`, 원자적). 오픈 전 퀘스트(시작·제출·덕담·점령)는 403 "아직 열리지 않은 퀘스트예요. HH시에 열려요.". 사용자 행 `SELECT ... FOR UPDATE` 직렬화.
- `POST /{eventId}/quests/{key}/attempts/{attemptId}/submit` — 퀘스트 제출·채점.
- `GET /{eventId}/ranking?questKey=OVERALL|<KEY>` — 탭별 전 참가자 순위 목록(`rank,userId,nickname,score,me`). 1~3위 `score`는 잠금 해제(아래) 전에는 null, 해제 중이면 공개(`unlockedUntilMs`·`serverNowMs`). 잠긴 퀘스트는 `locked=true`·빈 목록. 점령전/종합은 점수 동기화 후 계산.
- `POST /{eventId}/ranking/top` — body `{questKey, rank(1~3, 기본 1)}`. 해당 순위 1개의 점수만 잠금 해제 (10💧 차감, 그 탭의 그 순위만 1분간 공개, Idempotency-Key 선택). 같은 순위 해제 중 재요청·해당 순위 참가자 없음은 무과금. 응답 `top[{rank,nickname,score}]`(요청한 순위 1건). `GET /ranking` 은 `unlockedUntilMsByRank`(해제된 순위→만료 epoch ms)를 함께 준다. 이전 `/ranking/first`·`/ranking/second`·`/ranking/me`는 삭제.

`TimeRoomWishController` `/api/time-room/{eventId}/wishes` (인증 필수): 덕담 엔드포인트 4개.
- `GET /targets` — 덕담 대상 목록.
- `POST /` — 덕담 전송.
- `GET /mine` — 내가 보낸 덕담.
- `GET /received` — 내가 받은 덕담 (이벤트 ENDED/SCORED만).

`TimeRoomTerritoryController` `/api/time-room/{eventId}/territory` (인증 필수): 시간 조각 점령전(`TERRITORY`) 엔드포인트 2개. 응답의 시각은 모두 epoch ms.
- `GET /` — 5x5 보드(칸 소유자 id·닉네임·잠금 만료) + 내 보유 칸 수·누적 보유 시간(`myHoldMs`)·쿨다운·실시간 내 점수(`myScore`, 종료 전 1위 999·종료 후 `scoreFinal=true` 이면 1000) (클라이언트가 `myHoldMs` 기준으로 보간). 순위는 응답·push에 포함하지 않으며, 다른 퀘스트와 같이 랭킹 목록(`GET /ranking`)으로 조회하며 1~3위 점수만 `/ranking/top`(10💧, 1분간 공개)으로 확인한다.
- `POST /claim` — 칸 점령 `{cell:0..24}`. 사용자 행 FOR UPDATE → 칸 행 FOR UPDATE 순으로 직렬화(READ_COMMITTED). 잠금 10초·쿨다운 3초·최대 4칸. 400(내 칸/종료)·403(미입장)·409(잠금/쿨다운/최대/DB 잠금 경합). 커밋 후 `/topic/time-room/{eventId}/territory` 로 공개 보드를 push(150ms 합치기). 운영 환경은 `NEXT_PUBLIC_WS_URL` 미설정이라 클라이언트 2초 폴링이 주 채널.

`TimeRoomAdminController` `/api/admin/time-room/{eventId}` (관리자): 시상 관리 엔드포인트 7개.
- `GET /results` — 순위 미리보기.
- `POST /awards/finalize` — 시상 확정 (비관적 락).
- `GET /awards` — 확정된 시상 목록 (지급 체크).
- `PATCH /awards/{id}/delivered` — 배송 상태 토글.
- `GET /entries` — 참가자 목록.
- `POST /entries` — 수동 참가자 추가 (멱등).
- `GET /non-entrants` — 미입장자 목록.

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
