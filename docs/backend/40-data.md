---
title: L4 Data — MySQL 스키마 · 마이그레이션
last_updated: 2026-11-30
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
| (미사용) | `prd` 파일만 존재 | `update` | `backend/src/main/resources/application-prd.properties` — compose가 이 프로필을 쓰지 않음. **삭제하지 말고 무시.** |

compose는 `SPRING_PROFILES_ACTIVE: dev` / `prod`만 주입한다 (`docker-compose.dev.yml`, `docker-compose.prod.yml`).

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
  posts ||--o{ votes : has
  users ||--o{ notifications : receives
  users ||--o{ snack_requests : requests
  users ||--o{ supply_requests : requests
  snack_catalog_items ||--o{ snack_requests : has
  events ||--o{ event_participations : has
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
| Vote | `votes` |
| Bookmark | `bookmarks` |
| Category | `categories` |
| CategoryRequest | `category_requests` |
| Survey | `surveys` |
| SurveyOption | `survey_options` |
| SurveyVote | `survey_votes` |
| SurveyDelivery | `survey_deliveries` |
| Quest | `quests` |
| QuestCompletion | `quest_completions` |
| QuestCompletionLog | `quest_completion_log` |
| AttendanceCheckin | `attendance_checkins` |
| AttendancePhrase | `attendance_phrases` |
| GachaPrize | `gacha_prizes` |
| GachaDraw | `gacha_draws` |
| GachaPityStack | `gacha_pity_stacks` |
| Event | `events` |
| EventParticipation | `event_participations` |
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
| Conversation | `conversations` |
| Message | `messages` |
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

## §4. 수작업 SQL 16개 — Flyway 미관리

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

prod 반영은 운영자가 이 SQL(또는 `SHOW CREATE TABLE` 복사본)을 **직접** 실행한다.

**마이그레이션 갱신 (2026-11-29):**
- `prod_2026_11_29_time_room.sql`: 신규 테이블 8개 (`time_room_entries`, `time_room_attempts`, `time_room_bests`, `time_room_rank_views`, `time_room_wishes`, `time_room_awards`, `time_room_cells`, `time_room_cell_holds`) + ENUM 2개 ALTER (`drop_transactions.reason_type` TIME_ROOM_SPEND 추가, `events.type` TIME_ROOM 추가). 재실행 가능(`CREATE TABLE IF NOT EXISTS`, `result_*`·`read_at` 은 information_schema 가드 후 ADD). 실행 전 파일 상단 PREFLIGHT 로 prod ENUM 값 목록 확인, 실행 후 POSTCHECK. 2026-11-30 dev 스키마 기반 리허설 2회 + `ddl-auto=validate` 기동 확인.
- **2026-11-30 갱신 (봇 검토·1위 확정):** `prod_2026_11_30_time_room_review.sql` — 신규 테이블 2개 `time_room_exclusions`, `time_room_quest_confirmations` (`CREATE TABLE IF NOT EXISTS`, 재실행 안전, 기존 테이블 변경 없음). prod 는 `ddl-auto=validate` 이므로 **백엔드 배포 전에** 실행.
- **2026-11-30 갱신 (덕담 200자):** `prod_2026_11_30_wish_message_200.sql` — `time_room_wishes.message` VARCHAR(100) → VARCHAR(200) (넓히기만, 재실행 안전). `ddl-auto=update` 는 칼럼 길이를 늘리지 않으므로 dev 도 이 SQL 로 반영.
- **2026-11-30 갱신 (시간의 방 상품 수령):** `prod_2026_11_30_time_room_award_memo.sql` — `time_room_awards.delivery_memo VARCHAR(255) NULL` 추가 (information_schema 가드로 재실행 안전). prod 는 `ddl-auto=validate` 이므로 **백엔드 배포 전에** 실행. dev 는 `ddl-auto=update` 가 반영. `PARTICIPANT` 티어 의미가 "입장자"에서 "한 번이라도 참여한 사람(3등 트리)"으로 바뀜(enum 값은 그대로).
- **2026-11-30 갱신 (덕담 AI 채점):** `prod_2026_11_30_wish_ai_grading.sql` — `time_room_wishes` 에 `ai_status`·`ai_bonus`·`ai_override_bonus`·`ai_detail`·`ai_attempts`·`ai_claimed_at`·`ai_graded_at` 7개 컬럼 추가 (전부 NULL 허용, information_schema 가드로 재실행 안전). prod 는 `ddl-auto=validate` 이므로 **백엔드 배포 전에** 실행. dev 는 `ddl-auto=update` 가 반영.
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

`supply_requests`: user_id, title(1–80), quantity(1–5), memo(0–300), status, reject_reason, reject_note.

`catalog_sync_runs`: status RUNNING/SUCCESS/FAIL, started_at, finished_at, item_count, error_message, started_by.

`survey_options.description`: VARCHAR(300) NULL. 항목 설명. prod SQL `add_survey_option_description.sql`.

`notifications.type`는 VARCHAR(32) (`NotificationType`에 `REQUEST` 포함). `related_request_kind` ENUM('SNACK','SUPPLY') NULL.

카탈로그 목록 갱신은 관리자 **목록 갱신 버튼만**. 쿨다운 없음.

prod 수작업 SQL 파일명: `prod_2026_09_08_requests.sql`, `prod_2026_09_08_snack_catalog_categories.sql`, `prod_2026_09_08_notification_request_type.sql`, `prod_2026_10_21_hide_unavailable_snacks.sql` (`backend/db-migrations/`). **실행하지 않음.**
