---
title: L4 Data — MySQL 스키마 · 마이그레이션
last_updated: 2026-12-02
---

# backend/40-data — MySQL 스키마 · 마이그레이션

> 엔티티 개수는 **코드가 정본**. 요청 도메인 테이블 4개가 추가됐다. 스키마 생성은 **dev = JPA `ddl-auto=update`**, **prod = JPA `ddl-auto=validate` + 수작업 SQL**.
> `backend/src/main/resources/db/migration/V*.sql` 3개가 있으나 **Flyway 의존성이 `backend/build.gradle`에 없다.** 런타임에 Flyway가 적용되지 않는다.

---

## §1. 현황

| 환경 | Spring profile | ddl-auto | 파일 |
|---|---|---|---|
| dev | `dev` | `update` | `backend/src/main/resources/application-dev.properties` |
| prod | `prod` | `validate` | `backend/src/main/resources/application-prod.properties` |

compose는 `SPRING_PROFILES_ACTIVE: dev` / `prod`만 주입한다 (`docker-compose.dev.yml`, `docker-compose.prod.yml`). 미사용이던 `application-prd.properties`(`ddl-auto=update`)는 2026-12-01 삭제됐다. 프로필 이름 `prd`를 새로 쓰지 마라.

---

## §2. ER (핵심 관계)

전체 테이블을 한 그림에 나열하지 않는다. 관계는 표, 분기는 아래 핵심 ER.

<!-- last-verified: 2026-09-08 -->
<!-- code-ref: backend/src/main/java/com/vgc/entity/Post.java, backend/src/main/java/com/vgc/entity/User.java, backend/src/main/java/com/vgc/entity/Comment.java, backend/src/main/java/com/vgc/entity/event/Event.java -->

```mermaid
erDiagram
  users ||--o{ posts : writes
  users ||--o{ comments : writes
  posts ||--o{ comments : has
  posts ||--o{ post_images : has
  posts ||--o{ post_likes : has
  users ||--o{ notifications : receives
  users ||--o{ snack_requests : requests
  users ||--o{ supply_requests : requests
  snack_catalog_items ||--o{ snack_requests : has
  snack_order_batches ||--o{ snack_order_batch_items : has
  snack_order_batches ||--o{ snack_requests : groups
  surveys ||--o{ survey_options : has
  survey_options ||--o{ survey_votes : has
```

### 엔티티 → 테이블

| 엔티티 | 테이블 |
|---|---|
| User | `users` |
| Party | `parties` |
| Post | `posts` |
| PostImage | `post_images` |
| PostLike | `post_likes` |
| PostTag | `post_tags` |
| Comment | `comments` |
| Bookmark | `bookmarks` |
| Category | `categories` |
| CategoryRequest | `category_requests` |
| Survey | `surveys` |
| SurveyOption | `survey_options` |
| SurveyVote | `survey_votes` |
| SurveyDelivery | `survey_deliveries` |
| QuestCompletionLog | `quest_completion_log` |
| AttendanceCheckin | `attendance_checkins` |
| AttendancePhrase | `attendance_phrases` |
| GachaPrize | `gacha_prizes` |
| GachaDraw | `gacha_draws` |
| GachaPityStack | `gacha_pity_stacks` |
| Event | `events` |
| PhotoBingoCell | `photo_bingo_cells` |
| PhotoBingoSubmission | `photo_bingo_submissions` |
| PhotoExhibitionConfig | `photo_exhibition_configs` |
| PhotoExhibitionSubmission | `photo_exhibition_submissions` |
| PhotoExhibitionImage | `photo_exhibition_images` |
| PhotoExhibitionVote | `photo_exhibition_votes` |
| PhotoExhibitionRewardGrant | `photo_exhibition_reward_grants` |
| TimeRoomEntry | `time_room_entries` |
| TimeRoomAttempt | `time_room_attempts` |
| TimeRoomBest | `time_room_bests` (최고점. `achieved_at` = 그 점수를 마지막으로 낸 시각: 같은 점수 재달성 시 갱신. 퀘스트 순위 동점은 그 점수를 낸 시도의 원기록(`start_payload._audit` 의 경과시간·오답/시도 수, 스톱워치는 10초 오차)으로 가린다: 숫자판·기억은 더 빠르고 적게 틀린 사람, 스톱워치는 10초에 더 가까운 사람이 위. 원기록이 없거나 같으면 `achieved_at` 최근인 사람이 위. 점령전은 기존 규칙. 2026-11-30) |
| TimeRoomRankView | `time_room_rank_views` |
| TimeRoomWish | `time_room_wishes` (AI 채점 컬럼 7개: `ai_status` ENUM(PENDING·GRADING·DONE·FAILED) NULL(NULL=레거시, PENDING과 동일), `ai_bonus`·`ai_override_bonus`·`ai_attempts` INT NULL, `ai_detail` TEXT NULL(Verdict JSON, prompt v2 부터 항목별 `level` 0~3 — 단계 점수 episode 0/7/14/20·specific 0/5/10/15·impact 0/3/7/10·tailoredWish 0/2/3/5. v1 은 `pass` 만 있고 pass=3단계로 읽음), `ai_claimed_at`·`ai_graded_at` DATETIME(6) NULL. 가산 0~50, 점수 = 150 + 가산. 관리자 수동 가산(`ai_override_bonus`)이 있으면 우선) |
| TimeRoomAward | `time_room_awards` |
| TimeRoomCell | `time_room_cells` (점령전 5x5 보드, UNIQUE(event_id, idx)) |
| TimeRoomCellHold | `time_room_cell_holds` (점령전 소유 구간 원장, insert-only; 점수는 SUM) |
| TimeRoomExclusion | `time_room_exclusions` (관리자 기록 제외. `attempt_id` NULL = 사용자 단위(TERRITORY), `revoked_at` 으로 복구) |
| TimeRoomQuestConfirmation | `time_room_quest_confirmations` (퀘스트 1위 확정, UNIQUE(event_id, quest_key)) |
| PlantGrowth | `plant_growth` |
| GrowthScoreLog | `growth_score_log` |
| Notification | `notifications` |
| Announcement | `announcements` |
| WeeklyReport | `weekly_reports` |
| OutboundEvent | `outbound_events` |
| DropTransaction | `drop_transactions` |
| SystemSetting | `system_settings` |
| BirthdayAcknowledgement | `birthday_acknowledgement` |
| SnackCatalogItem | `snack_catalog_items` |
| SnackRequest | `snack_requests` |
| SnackOrderBatch | `snack_order_batches` |
| SnackOrderBatchItem | `snack_order_batch_items` |
| SupplyRequest | `supply_requests` |
| CatalogSyncRun | `catalog_sync_runs` |

---

## §3. `db/migration` 에 있는 V*.sql 3개 (Flyway 미기동)

| 파일 | 역할 (파일명) |
|---|---|
| `backend/src/main/resources/db/migration/V2026_04_21__attendance_gacha.sql` | attendance / gacha |
| `backend/src/main/resources/db/migration/V2026_08_05__photo_exhibition.sql` | 사진전 |
| `backend/src/main/resources/db/migration/V2026_08_10__photo_exhibition_voting_started.sql` | 사진전 투표 시작 컬럼 |

`org.springframework.boot:spring-boot-starter-flyway` 없음. 이 파일은 **이력·복붙 재료**이지 자동 적용 경로가 아니다.

---

## §4. 수작업 SQL — Flyway 미관리

경로: `backend/db-migrations/` (git 추적됨).

| 파일 |
|---|
| `backend/db-migrations/add_attendance_delivery.sql` |
| `backend/db-migrations/add_earned_drops.sql` |
| `backend/db-migrations/add_event_tables.sql` |
| `backend/db-migrations/add_gacha_secret_event.sql` |
| `backend/db-migrations/add_growth_score_log.sql` |
| `backend/db-migrations/add_outbound_events.sql` |
| `backend/db-migrations/add_survey.sql` |
| `backend/db-migrations/add_survey_delivery.sql` |
| `backend/db-migrations/add_survey_requires_shipping.sql` |
| `backend/db-migrations/add_survey_option_description.sql` |
| `backend/db-migrations/add_user_shipping.sql` |
| `backend/db-migrations/add_weekly_reports.sql` |
| `backend/db-migrations/birth_month_day_and_registration.sql` |
| `backend/db-migrations/prod_2026_08_05_birth_and_photo_exhibition.sql` |
| `backend/db-migrations/set_quest_has_status.sql` |
| `backend/db-migrations/prod_2026_10_28_gacha_guaranteed.sql` |
| `backend/db-migrations/prod_2026_11_29_time_room.sql` |
| `backend/db-migrations/prod_2026_11_30_wish_message_200.sql` |
| `backend/db-migrations/prod_2026_11_30_wish_ai_grading.sql` |
| `backend/db-migrations/prod_2026_11_30_time_room_review.sql` |
| `backend/db-migrations/prod_2026_11_30_time_room_award_memo.sql` |
| `backend/db-migrations/prod_2026_12_01_schema_hardening.sql` |
| `backend/db-migrations/prod_2026_12_01_schema_enum_check.sql` |
| `backend/db-migrations/prod_2026_12_01_collation_unify.sql` (선택, 마지막) |
| `backend/db-migrations/prod_2026_12_02_snack_ordering.sql` |
| `backend/db-migrations/prod_2026_12_02_drop_chat.sql` |

**2026-12-01 SQL 실행 순서:** `schema_hardening` → `schema_enum_check` → (선택) `collation_unify`. `schema_enum_check` 의 `quest_completion_log.quest_type` 변환(한글 → `DAILY`/`WEEKLY`)은 구 백엔드와 호환되지 않으므로 **백엔드 중지 → 백업 → SQL → 신 백엔드 기동** 순서로 짧은 점검 시간에 실행한다. 같은 파일의 `users` CHECK 도 신 코드(아래)와 함께 적용한다.

prod 반영은 운영자가 이 SQL(또는 `SHOW CREATE TABLE` 복사본)을 **직접** 실행한다.

**마이그레이션 갱신 (2026-11-29):**
- `prod_2026_11_29_time_room.sql`: 신규 테이블 8개 (`time_room_entries`, `time_room_attempts`, `time_room_bests`, `time_room_rank_views`, `time_room_wishes`, `time_room_awards`, `time_room_cells`, `time_room_cell_holds`) + ENUM 2개 ALTER (`drop_transactions.reason_type` TIME_ROOM_SPEND 추가, `events.type` TIME_ROOM 추가). 재실행 가능(`CREATE TABLE IF NOT EXISTS`, `result_*`·`read_at` 은 information_schema 가드 후 ADD). 실행 전 파일 상단 PREFLIGHT 로 prod ENUM 값 목록 확인, 실행 후 POSTCHECK. 2026-11-30 dev 스키마 기반 리허설 2회 + `ddl-auto=validate` 기동 확인.
- **2026-11-30 갱신 (봇 검토·1위 확정):** `prod_2026_11_30_time_room_review.sql` — 신규 테이블 2개 `time_room_exclusions`, `time_room_quest_confirmations` (`CREATE TABLE IF NOT EXISTS`, 재실행 안전, 기존 테이블 변경 없음). prod 는 `ddl-auto=validate` 이므로 **백엔드 배포 전에** 실행.
- **2026-11-30 갱신 (덕담 200자):** `prod_2026_11_30_wish_message_200.sql` — `time_room_wishes.message` VARCHAR(100) → VARCHAR(200) (넓히기만, 재실행 안전). `ddl-auto=update` 는 칼럼 길이를 늘리지 않으므로 dev 도 이 SQL 로 반영.
- **2026-11-30 갱신 (시간의 방 상품 수령):** `prod_2026_11_30_time_room_award_memo.sql` — `time_room_awards.delivery_memo VARCHAR(255) NULL` 추가 (information_schema 가드로 재실행 안전). prod 는 `ddl-auto=validate` 이므로 **백엔드 배포 전에** 실행. dev 는 `ddl-auto=update` 가 반영. `PARTICIPANT` 티어 의미가 "입장자"에서 "한 번이라도 참여한 사람(3등 트리)"으로 바뀜(enum 값은 그대로).
- **2026-11-30 갱신 (덕담 AI 채점):** `prod_2026_11_30_wish_ai_grading.sql` — `time_room_wishes` 에 `ai_status`·`ai_bonus`·`ai_override_bonus`·`ai_detail`·`ai_attempts`·`ai_claimed_at`·`ai_graded_at` 7개 컬럼 추가 (전부 NULL 허용, information_schema 가드로 재실행 안전). prod 는 `ddl-auto=validate` 이므로 **백엔드 배포 전에** 실행. dev 는 `ddl-auto=update` 가 반영.
- **2026-12-01 갱신 (스키마 보강):** `prod_2026_12_01_schema_hardening.sql` — 재실행 안전(information_schema 가드, 위반 시 해당 단계만 SKIP, 마지막 POSTCHECK). 내용: ① `time_room_exclusions` FK(event→events CASCADE, user→users CASCADE, attempt→time_room_attempts SET NULL) + 인덱스(created_by/revoked_by 는 감사 보존을 위해 FK 없이 인덱스만), ② `time_room_quest_confirmations` FK(event CASCADE, first_user SET NULL), ③ `time_room_wishes.event_id` FK CASCADE (from/to_user FK 의 ON DELETE 는 미변경 — 덕담 메시지 삭제 정책은 제품 결정), ④ `time_room_attempts`·`time_room_rank_views` `idempotency_key` 비유니크 인덱스 → UNIQUE (키는 `userId:키` 로 사용자별 스코프), ⑤ 중복 인덱스 6개 삭제(UNIQUE/다른 인덱스가 왼쪽 접두로 덮는 비유니크만), ⑥ `outbound_events.created_at` datetime(3) → datetime(6) — 컬럼에 `DEFAULT CURRENT_TIMESTAMP(3)` 가 있어 dev 에서 SKIP 됨(수동 결정 필요), ⑦ `users` CHECK `chk_users_total_drops_nonneg` (`total_drops >= 0`) — **보류**(스크립트에서 주석 처리): GM 차감·관리자 회수·태그 보너스 회수가 음수 잔액을 만들 수 있어 정책 결정 후 적용. FK/인덱스/CHECK 는 validate 대상이 아니라 배포 순서 무관. 엔티티가 `@Index` 로 선언한 삭제 대상 이름(`idx_users_nickname`, `idx_time_room_bests_event_user`, `idx_time_room_cells_event_idx`, `idx_time_room_entries_event_user`, `idx_time_room_wishes_event_from`)은 2026-12-01 엔티티에서 제거했다(dev 재생성 없음). 2026-12-01 dev 적용·재실행 no-op 확인. 같은 날 `prod_2026_12_01_time_room_attempt_client_info.sql`: `time_room_attempts` 에 `start_ip`·`submit_ip` varchar(64), `start_user_agent`·`submit_user_agent` varchar(300) (모두 NULL 허용) 추가 — prod 는 `validate` 라 **백엔드 배포 전에** 실행. `User` 엔티티는 `@DynamicUpdate`(변경 컬럼만 UPDATE).
- **2026-12-01 갱신 (레거시 퀘스트 제거):** `prod_2026_12_01_drop_legacy_quest.sql` — 재실행 안전(information_schema 가드, 행/NULL 아닌 값이 있으면 SIGNAL 로 중단). 테이블 `votes`·`quest_completions`·`quests`(`target_party_id` 포함)·`event_participations` 삭제, 컬럼 `posts.quest_id`·`drop_transactions.related_quest_id`·`notifications.related_quest_id` 삭제(+인덱스 `idx_posts_quest`·`idx_drop_tx_related_quest`). `quest_completion_log`(일일/주간 퀘스트)·`survey_votes`·`photo_exhibition_votes` 는 그대로. `drop_transactions.reason_type` ENUM 의 `QUEST_COMPLETION` 과 `NotificationType.QUEST_CREATED` 값은 이력 보존을 위해 유지(미사용). 엔티티 필드를 제거한 이미지를 먼저 배포한 뒤 적용(prod `validate`).
- **2026-12-01 (선택, 점검 시간 필요):** `prod_2026_12_01_collation_unify.sql` — unicode_ci 테이블(dev 24개, 자동 탐지)을 `utf8mb4_0900_ai_ci` 로 `CONVERT TO`. 0900 은 NO PAD(끝 공백 구분) 라 문자열 키의 끝 공백/충돌 PREFLIGHT 가 모두 0행일 때만 실행. 필수 아님.
- **2026-12-01 갱신 (대화방 삭제):** `prod_2026_12_02_drop_chat.sql` — 대화방(쪽지) 기능 삭제(아무도 쓰지 않음). `DROP TABLE IF EXISTS messages` → `conversations`(FK 순서). 엔티티 `Conversation`·`Message` 제거. 구 이미지는 `validate` 로 `conversations` 를 요구하므로 **대화방 제거 코드가 들어간 백엔드 이미지와 함께(기동 확인 후)** 실행, 먼저 실행 금지. `mysqldump ... conversations messages` 백업 필수(명령은 파일 상단 주석). `prod_2026_12_01_tz_utc_backfill.sql`(및 ROLLBACK)이 두 테이블을 UPDATE 하므로 backfill 을 실행할 경우 그 **다음에** 실행. dev 2026-12-01 적용(백업 후 DROP, 재기동 후 `ddl update` 가 재생성하지 않음 확인; 삭제 직전 행 수 conversations 13 / messages 4).
- **2026-12-01 갱신 (간식 주문 연동):** `prod_2026_12_02_snack_ordering.sql` — `snack_catalog_items` 에 `default_order_qty` INT NOT NULL DEFAULT 1 (CHECK 1..50), `stock_status` ENUM('UNKNOWN','IN_STOCK','SOLD_OUT') NOT NULL DEFAULT 'UNKNOWN', `stock_checked_at`·`stock_changed_at` DATETIME(6) NULL; 신규 `snack_order_batches`·`snack_order_batch_items`; `snack_requests` 에 `order_batch_id`(FK SET NULL)·`admin_memo` VARCHAR(200)·`admin_memo_at` DATETIME(6). 가드 없음(1회 실행). prod 는 `validate` 라 **백엔드 정지 → SQL → 새 이미지 기동**. dev 적용 완료. 상세 §7.
- **2026-11-29 갱신 (덕담 읽음 확인):** `time_room_wishes.read_at DATETIME(6) NULL` 컬럼 추가 (받은 덕담 읽음 상태 추적).

---

## §5. 스키마 생성 워크플로우

1. **dev:** `@Entity` 변경 → Hibernate `update`가 `vgc_db_dev`에 반영.
2. **prod 준비:** `SHOW CREATE TABLE` / `INFORMATION_SCHEMA.COLUMNS`로 dev 실제 DDL을 복사. 손으로 VARCHAR/DATETIME을 추측하지 않는다.
3. **prod:** 백업 후 SQL 적용 → 백엔드 `ddl-auto=validate`로 기동 확인.

Hibernate 6 함정 (사고 2026-04-27):

- `@Enumerated(EnumType.STRING)` → MySQL `ENUM(...)` (VARCHAR 불가)
- `LocalDateTime` → `DATETIME(6)` (`DATETIME` 불가)

---

## §6. 상태 enum (전이)

### PostStatus

<!-- last-verified: 2026-08-31 -->
<!-- code-ref: backend/src/main/java/com/vgc/entity/PostStatus.java -->

```mermaid
stateDiagram-v2
    [*] --> REGISTERED
    REGISTERED --> ING
    ING --> COMPLETE
    REGISTERED --> COMPLETE
    COMPLETE --> ING
```

값: `REGISTERED`(등록) · `ING`(진행중) · `COMPLETE`(완료). 작성자가 변경. 5~7단계가 아니다.

### EventStatus

`DRAFT` → `SCHEDULED` → `ACTIVE` → `ENDED` → `SCORED`  
코드: `backend/src/main/java/com/vgc/entity/event/EventStatus.java`  
전이 실행: `backend/src/main/java/com/vgc/service/EventScheduler.java` (매 분 `activateDueEvents` / `endDueEvents`).

### 배송·전달

| enum | 값 |
|---|---|
| `SurveyDeliveryStatus` | PENDING, SHIPPED, DELIVERED, CANCELED |
| `AttendanceDeliveryStatus` | NONE, PENDING, DELIVERED |
| `RequestStatus` | PENDING → PURCHASED \| REJECTED (취소는 행 DELETE) |

---

## §7. 요청 탭 테이블 (2026-09-08)

`snack_catalog_items`: UNIQUE (ssg_item_id, category). `category` ENUM 문자열(`SnackSsgCategory`) — 과자/간식 하위 12분류. name, image_url, ssg_url, display_order, available, hidden_from_users, hidden_locked_by_admin, last_seen_at.

`snack_requests`: user_id, catalog_item_id, quantity(1), status, reject_reason, reject_note, pending_owner_id (PENDING일 때만 user_id). UNIQUE (catalog_item_id, pending_owner_id).

간식 주문 연동 (2026-12-01, `prod_2026_12_02_snack_ordering.sql`):
- `snack_catalog_items` + `default_order_qty`(1..50, 기본 1 — 권장 주문 수량 = max(대기 신청 합계, 이 값)), `stock_status`(UNKNOWN/IN_STOCK/SOLD_OUT, SSG 판매 상태 수동 확인 결과), `stock_checked_at`(확인 성공 시각), `stock_changed_at`(값이 바뀐 시각 — 재입고 의심 판단 `stock_changed_at > rejected_at`).
- `snack_requests` + `order_batch_id`(→ `snack_order_batches`, ON DELETE SET NULL), `admin_memo` VARCHAR(200), `admin_memo_at`. 대기로 복구하면 `order_batch_id` 를 비운다.
- `snack_order_batches`: ssg_order_no(≤40), total_amount, delivery_type ENUM('DAY','PARCEL','MIXED')(주간배송/택배/혼합), expected_arrival_date DATE(KST 달력 날짜), memo(≤200), created_by_user_id(FK SET NULL), created_at, updated_at.
- `snack_order_batch_items`: batch_id(FK CASCADE), catalog_item_id, requested_qty(회차에 담긴 신청 수량 합), order_qty(실제 주문 수량). UNIQUE (batch_id, catalog_item_id).

`supply_requests`: user_id, title(1–80), quantity(1–5), memo(0–300), status, reject_reason, reject_note.

`catalog_sync_runs`: status RUNNING/SUCCESS/FAIL, started_at, finished_at, item_count, error_message, started_by.

`survey_options.description`: VARCHAR(300) NULL. 항목 설명. prod SQL `add_survey_option_description.sql`.

`notifications.type`는 ENUM (`NotificationType` 9개 값 전부, 2026-12-01 varchar(32) → ENUM). `related_request_kind` ENUM('SNACK','SUPPLY') NULL.

카탈로그 목록 갱신은 관리자 **목록 갱신 버튼만**. 쿨다운 없음.

SSG 목록 수집 (2026-12-01 변경, `SsgSnackCatalogClient`): m.ssg.com 테마 HTML(`/disp/theme/category.ssg`)이 Next.js 로 바뀌어 `page` 파라미터를 무시하고 첫 40개만 준다. 그래서 이전에는 카테고리마다 40개(전체 480개)만 들어왔다. 지금은 모바일 웹 JS `fetchCategoryItem` 과 같은 `POST https://frontapi.ssg.com/dp/api/v3/category/category-item` 을 쓴다. 본문은 `{"common":{"viewSiteNo":"6005","ts":"yyyyMMddHHmmss"},"params":{"dispCtgId","siteNo":"6005","itemImgSize":"500","page"}}` 이고 쿠키가 필요 없다. 1페이지부터 상품이 0건이거나 새 상품이 없을 때까지 읽는다. 페이지 사이 간격은 150ms다. 결과는 12분류 1,581건이었다(SSG 표시 1,588). API 1페이지가 실패하면 HTML 1페이지로 대신한다. 2페이지 이후가 실패하면 그 카테고리 전체를 건너뛴다. 일부만 읽은 목록으로 기존 상품을 판매 중지 처리하지 않기 위해서다. 둘 다 0건이면 원인이 담긴 FAIL 메시지를 남긴다. 상품 이미지는 갱신 요청 안에서 받지 않는다. 커밋 뒤 `SnackCatalogImageFiller`(@Async, 한 번에 하나)가 `image_url IS NULL AND ssg_image_url IS NOT NULL` 인 판매 중 상품을 받는다. 연속 20회 실패하면 멈추고, 남은 상품은 다음 갱신 때 다시 시도한다. 갱신 요청은 nginx 기본 60초 안에 끝나야 한다. dev 실측으로 갱신은 약 25초, 이미지 633장은 약 2분 걸렸다.

사용자 노출 규칙 (2026-12-01): 사용자 목록·카테고리·'신청된 상품' 탭에는 `available = true AND hidden_from_users = false AND stock_status <> 'SOLD_OUT'` 인 상품만 나온다. 이 조건에 걸리는 상품은 신청하면 400이다(품절이면 "SSG에서 품절된 상품입니다."). 관리자 화면에는 그대로 보인다.
- 사라진 상품: 갱신 때 카테고리 목록에 없으면 `available=false`, `hidden_from_users=true` 가 된다. 다시 나타나면 `available=true` 가 되고, 숨김은 관리자 잠금이 없을 때 숨김 규칙으로 다시 정한다.
- 품절 상품: 갱신 때 목록의 판매 상태로 `stock_status` 를 정한다. frontapi 는 `soldOutYn=Y`(일시품절) 또는 `stoppedSellingYn=Y`(판매중지)면 SOLD_OUT, 아니면 IN_STOCK 이다. HTML 대체 경로는 `soldOutMessage` 가 비어 있지 않으면 SOLD_OUT 이다. 값이 바뀌면 `stock_changed_at`, 판정할 때마다 `stock_checked_at` 를 갱신한다. 판매 상태 필드가 없으면 바꾸지 않는다. 다음 갱신에서 판매중으로 돌아오면 다시 보인다. 관리자 수동 재고 확인(`SnackStockCheckService`)도 같은 컬럼을 쓴다.
- 2026-12-01 SSG 실측: 1,591건 중 일시품절 11건, 판매중지 3건이었다.

- **2026-12-01 (스키마 정리 2차):** `prod_2026_12_01_schema_enum_check.sql` — 재실행 안전(information_schema 가드; 목록 밖 값이 있으면 그 컬럼만 SKIP). ① varchar → ENUM 8개: `users.role` ENUM('USER','ADMIN') NULL, `category_requests.status` ('PENDING','APPROVED','REJECTED'), `notifications.type` (`NotificationType` 9개 전부: TAG·COMMENT·DROP_AWARD·QUEST_CREATED·QUEST_DEADLINE·HAZARD·ANNOUNCEMENT·EVENT_REWARD·REQUEST), `outbound_events.event_type` ('ATTENDANCE_WINNER','GACHA_WIN','STAGE_UP'), `time_room_rank_views.kind` ('RANK1','RANK2','RANK3'), `photo_exhibition_reward_grants.grant_kind` ('PARTICIPANT','VOTER','FIRST','SECOND','THIRD'), `photo_exhibition_submissions.result_tier` ('FIRST','SECOND','THIRD') NULL, `quest_completion_log.quest_type` ('DAILY','WEEKLY' — 기존 한글 `일일`/`주간` 데이터를 HEX 비교로 변환). 값 목록은 dev(prod 복제본) `GROUP BY` 결과 ∪ 코드가 쓰는 모든 값. String 필드는 엔티티를 바꾸지 않고 `@Column(columnDefinition="enum(...)")` 만 추가(`User.role`, `CategoryRequest.status`, `TimeRoomRankView.kind`, `PhotoExhibitionRewardGrant.grantKind`, `PhotoExhibitionSubmission.resultTier`, `OutboundEvent.eventType`, `QuestCompletionLog.questType`); `Notification.type` 은 이미 `@Enumerated` 라 `columnDefinition="varchar(32)"` 만 제거. 코드 상수: `QuestCompletionLog.TYPE_DAILY/TYPE_WEEKLY`. 새 값을 코드에 추가하면 ENUM 에도 ALTER 가 필요하다. ② `outbound_events.created_at` → `DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)`. ③ `users` CHECK `chk_users_total_drops_nonneg` (`total_drops >= 0`) 활성화 — 하드닝 7단계 보류 해제. 전제 코드: GM 차감은 보유량 초과 시 400(`recordSpend` 조건부 UPDATE), 태그 보너스 회수·관리자 회수/조정은 0 클램프 + 원장에 실제 적용량만 기록(정책은 `70-policy.md` §4). dev 적용·재실행 no-op 확인, `ddl-auto=validate` 로 별도 컨텍스트 기동 성공 확인(엔티티 String ↔ ENUM 컬럼은 `columnDefinition` 이 있어야 validate 통과; 없으면 `found [enum (Types#CHAR)], but expecting [varchar(255)]`).
- **2026-12-01 (콜레이션, dev 적용):** `collation_unify.sql` 은 하드코딩 목록 대신 `information_schema` 에서 0900_ai_ci 가 아닌 테이블을 전부 찾아 변환하고, 문자열 컬럼이 없는 테이블의 기본 콜레이션과 **데이터베이스 기본 콜레이션**(`ALTER DATABASE`)도 맞춘다. dev: PREFLIGHT 끝 공백·UNIQUE 충돌 0행, 문자열 FK 없음, 24개 테이블 + DB 기본 변환, 재실행 no-op.

prod 수작업 SQL 파일명: `prod_2026_09_08_requests.sql`, `prod_2026_09_08_snack_catalog_categories.sql`, `prod_2026_09_08_notification_request_type.sql`, `prod_2026_10_21_hide_unavailable_snacks.sql` (`backend/db-migrations/`). **실행하지 않음.**

---

## §8. 보류 항목 (2026-12-01 결정: 변경하지 않음)

| 항목 | 현황 | 보류 사유 |
|---|---|---|
| 빈 레거시 테이블 1개 (prod 0행): `category_requests` | 엔티티 `CategoryRequest` 존재, `CategoryService` 가 `CategoryRequestRepository` 사용 중. | 삭제는 엔티티·리포지토리·호출부와 함께 별도 결정. (`quests`·`quest_completions`·`votes`·`event_participations` 는 2026-12-01 제거 — 아래 갱신 이력) |
| `users` 평문 PII: `zipcode`, `address_main`, `address_detail`, `phone` | 평문 저장(`User` 엔티티). 배송/수령 용도. | 암호화는 컬럼 타입·검색·마이그레이션 영향이 커 별도 결정. 백업 파일에도 평문으로 들어간다는 점에 유의. |
| 타임존 | 아래 §9 (2026-12-01 DB=UTC 로 개정) | 백필 스크립트 없이 구 데이터에 새 백엔드를 붙이면 9시간/18시간 어긋난다. |

---

## §9. 타임존 규약 (2026-12-01 개정: DB=UTC, 화면=KST)

### 정책

- **DB 의 모든 DATETIME 은 UTC 벽시계**다. 백엔드의 `LocalDateTime` 도 항상 UTC 벽시계다.
- 업무 규칙이 KST 인 것만 KST 로 계산한다: 출석 시간대(06:00~11:00), 날짜 키(`attendance_checkins.checkin_date`, `weekly_reports.week_start/week_end`, `period_key`), ISO 주 키, `@Scheduled(zone="Asia/Seoul")` 크론, `TimeRoomPolicy.questOpenAt` 의 KST 오픈 시각. DATE 컬럼은 KST 달력일 그대로이며 백필 대상이 아니다.
- 시각 API 는 `com.vgc.util.AppTime` 하나다. 이 클래스 밖에서 `LocalDateTime.now(...)` / `ZoneId.of("Asia/Seoul")` 를 쓰지 않는다 (예외: `@Scheduled(zone=...)` 문자열 5곳).

### 설정

| 계층 | 값 |
|---|---|
| 백엔드 JVM | UTC 고정: `Dockerfile` ENTRYPOINT `-Duser.timezone=UTC`, compose `TZ=UTC` (dev 는 `JAVA_TOOL_OPTIONS` 도) |
| JDBC URL | `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` (dev·prod 동일). 예전 `serverTimezone=Asia/Seoul` 는 제거 |
| Hibernate | `spring.jpa.properties.hibernate.jdbc.time_zone=UTC` (`application.properties`) |
| MySQL `@@global.time_zone` | `SYSTEM` (= UTC), 서버 쪽 `NOW()`/DEFAULT 도 UTC |

세 곳이 모두 UTC 라 바인딩·조회에서 시프트가 없다. raw 컬럼 값 = 엔티티 값.

### AppTime API

| 메서드 | 용도 |
|---|---|
| `nowUtc()` | 저장·비교하는 모든 현재 시각 |
| `nowKstZoned()`, `nowKstWall()`, `todayKst()`, `currentMonthKst()` | KST 업무 규칙 판정 전용 (저장 금지) |
| `kstDayRangeUtc(date)`, `todayKstDayRangeUtc()`, `kstDateSpanRangeUtc(first,last)`, `kstMonthRangeUtc(ym)` | KST 일/주/월 경계를 UTC `[start,end)` 로. 예: 2026-12-01(KST) = `[2026-11-30T15:00, 2026-12-01T15:00)` |
| `toKstWall`, `fromKstWall`, `toEpochMs`, `fromEpochMs` | 변환 |
| `isoUtc(ldt)` | `2026-12-01T02:00:00.123Z` |
| `legacyKstWall(ldt)` / `legacyUtcWall(ldt)` | 외부 polling 소비자 호환용. 2026-12-01 이전과 같은 오프셋 없는 문자열 |
| `parseToUtc(text)` | 오프셋(`Z`, `+09:00`) 있으면 UTC 로 환산, 없는 값은 UTC 로 해석 |

### JSON 계약

- 출력: 전역 Jackson 모듈(`config/JacksonTimeConfig`)이 모든 `LocalDateTime` 을 `...Z`(밀리초 3자리) 로 직렬화한다. HTTP 와 STOMP 가 같은 ObjectMapper 를 쓴다. 손으로 만든 문자열은 `AppTime.isoUtc`. epoch ms 와 `LocalDate` 필드는 불변.
- 입력: 오프셋 포함 ISO 는 UTC 로 환산, 오프셋 없는 값은 UTC 로 해석. 프론트는 항상 오프셋을 붙인다.
- 예외(외부 polling 소비자 미수정): `/api/bot/**` 응답, `outbound_events.payload` 안의 시각, `/api/notify/events` 의 `createdAt` 은 2026-12-01 이전 형식을 유지한다(오프셋 없음. 출석 시각·`ATTENDANCE_WINNER.drawnAt` 은 KST 벽시계, `GACHA_WIN.drawnAt`·`createdAt` 은 UTC 벽시계). 소비자를 고치기 전에는 바꾸지 않는다.
- `new ObjectMapper()` 로 만든 blob 매퍼(시간의 방 `start_payload`, 소원 AI 판정, 설문 등)는 의도적으로 전역 모듈을 쓰지 않는다. 저장된 JSON 이 그대로 읽히게 하기 위함이다. 이 blob 에는 epoch ms 만 넣고 `LocalDateTime` 을 직접 넣지 않는다.

### 기존 데이터 백필 (1회성)

- 스크립트: `backend/db-migrations/prod_2026_12_01_tz_utc_backfill.sql`, 되돌리기: `..._ROLLBACK.sql`. 단일 트랜잭션, `system_settings` 마커 `tz_utc_backfill_v1` 로 2회 실행 거부, 분류표에 없는 시간 컬럼이 있으면 SIGNAL 로 실패, PRE/POST assert 출력.
- 이전 규약에서 저장된 raw 값: zone 없는 `now()` 는 실제 UTC+9h, KST 변형 값과 관리자 입력(이벤트 기간, 설문 마감, 공지 만료)은 UTC+18h, 서버 `NOW()`/DEFAULT 는 이미 UTC. 출석 `checkin_at`, 지급 `delivered_at`, `winner_drawn_at`, `password_changed_at`, `surveys.closes_at` 는 2026-09-08 경 회귀로 혼재하여 결정 규칙(`created_at` 과의 차, 임계 시각)으로 분기한다. 규칙은 스크립트 주석 참조.
- 이전 버그(일일 상한·가챠·리더보드·주간 리포트가 00:00 KST 가 아니라 09:00 KST 에 리셋)는 `kst*RangeUtc` 로 해결된다.
- 실행 순서와 prod 사전 점검은 `docs/shared/70-policy.md` §8.

### AI 에이전트 접근 테이블 (2026-12-02)

- `agent_api_keys`, `admin_audit_log` 신규. 스크립트: `backend/db-migrations/prod_2026_12_02_agent_keys.sql`(에이전트 계정 `pickle-agent` INSERT 포함), `backend/db-migrations/prod_2026_12_02_admin_audit_log.sql`, 각 `_ROLLBACK.sql`. prod 는 `ddl-auto=validate` 이므로 **SQL 먼저 → 백엔드 이미지 나중**.
- 롤백 시 감사 로그가 있으면 `admin_audit_log` 삭제로 기록이 사라진다.
