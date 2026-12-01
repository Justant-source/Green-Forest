---
title: L3 — 엔티티 · enum · 관계
last_updated: 2026-12-02
---

# backend/30-components/entity-and-enum

> `@Entity` 클래스 개수는 **코드가 정본**. 요청 도메인 4개(`SnackCatalogItem`, `SnackRequest`, `SupplyRequest`, `CatalogSyncRun`)가 추가됐다.

상세 테이블명·마이그레이션은 [../40-data.md](../40-data.md).

---

## §1. 도메인별 엔티티

| 도메인 | 엔티티 |
|---|---|
| User | `User`, `Party`, `PlantGrowth`, `GrowthScoreLog`, `BirthdayAcknowledgement` |
| Post | `Post`, `PostImage`, `PostLike`, `PostTag`, `Comment`, `Bookmark`, `Category`, `CategoryRequest` |
| Survey | `Survey`, `SurveyOption`, `SurveyVote`, `SurveyDelivery` |
| Quest | `QuestCompletionLog` (일일/주간 퀘스트, `quest_type` ENUM DAILY/WEEKLY — 상수 `TYPE_DAILY`/`TYPE_WEEKLY`. 레거시 `Quest`·`QuestCompletion`·`Vote`·`EventParticipation` 은 2026-12-01 삭제) |
| Attendance / Gacha | `AttendanceCheckin`, `AttendancePhrase`, `GachaPrize`, `GachaDraw`, `GachaPityStack` |
| Event | `Event`, `PhotoBingoCell`, `PhotoBingoSubmission`, `PhotoExhibitionConfig`, `PhotoExhibitionSubmission`, `PhotoExhibitionImage`, `PhotoExhibitionVote`, `PhotoExhibitionRewardGrant` |
| TimeRoom | `TimeRoomEntry`, `TimeRoomAttempt`, `TimeRoomBest`, `TimeRoomRankView`, `TimeRoomWish`, `TimeRoomAward`, `TimeRoomCell`, `TimeRoomCellHold` |
| System | `SystemSetting`, `Notification`, `Announcement`, `WeeklyReport`, `OutboundEvent`, `DropTransaction` |
| Request | `SnackCatalogItem`, `SnackRequest`, `SupplyRequest`, `CatalogSyncRun`, `SnackOrderBatch`, `SnackOrderBatchItem` (2026-12-01 주문 회차) |

---

## §2. 주요 관계 (요약)

- `Post` ← `Comment`, `PostLike`, `PostImage`, `Bookmark`
- `User` ← `Notification`, `PlantGrowth`, `AttendanceCheckin`, `SnackRequest`, `SupplyRequest`
- `SnackCatalogItem` ← `SnackRequest`, `SnackOrderBatchItem`
- `SnackOrderBatch` ← `SnackOrderBatchItem`, `SnackRequest.orderBatch` (nullable)
- `Event` ← 참여·빙고·사진전 엔티티
- `Survey` ← `SurveyOption` ← `SurveyVote`

`SurveyOption.description`은 항목 설명(최대 300자, nullable). `text_content`는 항목 제목.

---

## §3. 도메인 enum (엔티티 패키지)

`ThumbnailService.Size` 같은 서비스 내부 enum은 제외. 파일 기준 기존 19개 + 요청 도메인 4개.

| enum | 파일 |
|---|---|
| `PostStatus` | `backend/src/main/java/com/vgc/entity/PostStatus.java` |
| `JobClass` | `backend/src/main/java/com/vgc/entity/JobClass.java` |
| `PlantType` | `backend/src/main/java/com/vgc/entity/PlantType.java` |
| `Element` | `backend/src/main/java/com/vgc/entity/Element.java` |
| `Difficulty` | `backend/src/main/java/com/vgc/entity/Difficulty.java` |
| `NotificationType` | `backend/src/main/java/com/vgc/entity/NotificationType.java` |
| `AnnouncementType` | `backend/src/main/java/com/vgc/entity/AnnouncementType.java` |
| `DropReasonType` | `backend/src/main/java/com/vgc/entity/DropReasonType.java` (TIME_ROOM_SPEND 추가) |
| `GrowthScoreReason` | `backend/src/main/java/com/vgc/entity/GrowthScoreReason.java` |
| `AttendanceDeliveryStatus` | `backend/src/main/java/com/vgc/entity/AttendanceDeliveryStatus.java` |
| `AttendanceMessageType` | `backend/src/main/java/com/vgc/entity/AttendanceMessageType.java` |
| `GachaPrizeTier` | `backend/src/main/java/com/vgc/entity/GachaPrizeTier.java` |
| `GachaDeliveryStatus` | `backend/src/main/java/com/vgc/entity/GachaDeliveryStatus.java` |
| `SurveyDeliveryStatus` | `backend/src/main/java/com/vgc/entity/SurveyDeliveryStatus.java` |
| `SurveyOptionType` | `backend/src/main/java/com/vgc/entity/SurveyOptionType.java` |
| `EventStatus` | `backend/src/main/java/com/vgc/entity/event/EventStatus.java` |
| `EventType` | `backend/src/main/java/com/vgc/entity/event/EventType.java` (PHOTO_BINGO, PHOTO_EXHIBITION, TIME_ROOM) |
| `CellScoreStatus` | `backend/src/main/java/com/vgc/entity/event/photobingo/CellScoreStatus.java` |
| `PhotoExhibitionPhase` | `backend/src/main/java/com/vgc/service/event/photoexhibition/PhotoExhibitionPhase.java` |
| `TimeRoomAwardTier` | `backend/src/main/java/com/vgc/entity/timeroom/TimeRoomAwardTier.java` (FIRST, SECOND, PARTICIPANT) |
| `WishAiStatus` | `backend/src/main/java/com/vgc/entity/timeroom/WishAiStatus.java` (PENDING, GRADING, DONE, FAILED — `TimeRoomWish.aiStatus`, NULL=레거시) |
| `RequestStatus` | PENDING, PURCHASED, REJECTED |
| `RequestRejectReason` | OUT_OF_STOCK, POLICY, DUPLICATE, OTHER |
| `SnackStockStatus` | UNKNOWN, IN_STOCK, SOLD_OUT (`SnackCatalogItem.stockStatus`, SSG 판매 상태 수동 조회) |
| `SnackDeliveryType` | DAY(주간배송), PARCEL(택배), MIXED (`SnackOrderBatch.deliveryType`) |
| `CatalogSyncStatus` | RUNNING, SUCCESS, FAIL |
| `RequestKind` | SNACK, SUPPLY (알림 딥링크) |
| `SnackSsgCategory` | 과자/간식 하위: SNACK, COOKIE, SAND, PIE, BABY, TRADITIONAL, ANJU, CANDY, JELLY, CHOCOLATE, CEREAL, ICE_CREAM |

`NotificationType`에 `REQUEST("요청")` 상수가 있다. `Notification.relatedRequestKind`는 `RequestKind`.

## 2026-12-02 에이전트 접근

- `AgentApiKey` (`backend/src/main/java/com/vgc/entity/AgentApiKey.java`, `agent_api_keys`): name, keyPrefix, keyHash(SHA-256), user, createdAt, lastUsedAt, expiresAt, revokedAt.
- `AdminAuditLog` (`backend/src/main/java/com/vgc/entity/AdminAuditLog.java`, `admin_audit_log`): actorEmail, actorType(USER|AGENT, 문자열), agentKeyId/Name, method, path, query, status, durationMs, ip.
