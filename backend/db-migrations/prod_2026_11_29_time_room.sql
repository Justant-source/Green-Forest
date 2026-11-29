-- 2026-11-29: 시간의방 이벤트 추가
-- 신규 테이블 및 기존 테이블 수정
-- 재실행 가능 (MySQL 8.0): CREATE TABLE IF NOT EXISTS, 컬럼 추가는 information_schema 가드, ENUM MODIFY 는 멱등
--
-- ============================================================================
-- PREFLIGHT (실행 전 운영자가 prod 에서 직접 확인 — 이 스크립트는 prod 에 자동 접속하지 않는다)
-- ============================================================================
-- P1. 현재 ENUM 정의 확인 (아래 두 결과의 값 목록을 비교)
--   SHOW CREATE TABLE drop_transactions;   -- reason_type 컬럼
--   SHOW CREATE TABLE events;              -- type 컬럼
--   SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE
--     FROM information_schema.columns
--    WHERE TABLE_SCHEMA = DATABASE()
--      AND ((TABLE_NAME = 'drop_transactions' AND COLUMN_NAME = 'reason_type')
--        OR (TABLE_NAME = 'events' AND COLUMN_NAME = 'type'));
--
-- P2. 실제 저장된 값 확인 (MODIFY 는 목록에 없는 기존 값을 잘라내거나 실패시킨다)
--   SELECT DISTINCT reason_type FROM drop_transactions;
--   SELECT DISTINCT type FROM events;
--
--   판정 기준:
--   - drop_transactions.reason_type 의 ENUM 값은 아래 목록과 "정확히 같거나 상위집합"이어야 한다.
--     prod 에 추가 값이 있으면 아래 "7." 블록의 MODIFY 목록에 그 값을 추가한 뒤 실행한다.
--     (목록에서 빠진 기존 값이 있으면 중단하고 보고한다.)
--   - events.type 도 동일 기준: 'PHOTO_BINGO', 'PHOTO_EXHIBITION' 이 있어야 하며, 추가 값이 있으면 "8." 블록에 추가한다.
--   - P2 의 DISTINCT 결과에 목록 밖 값이 있으면 MODIFY 전에 중단한다.
--
--   스크립트가 가정하는 기존 목록 (시간의방 이전):
--     drop_transactions.reason_type: DAILY_QUEST, WEEKLY_QUEST, MONTHLY_QUEST, QUEST_COMPLETION,
--       TAG_BONUS, GM_AWARD, GM_DEDUCT, LIKE_BONUS, COMMENT_BONUS, GIFT_RECEIVED, GIFT_SENT,
--       ATTENDANCE, ATTENDANCE_WINNER, GACHA_BET, EVENT_REWARD
--     events.type: PHOTO_BINGO, PHOTO_EXHIBITION
--   추가로 목록 (Java 엔티티 기준, 2026-11-30 확인): DropReasonType 은 위 15개 + TIME_ROOM_SPEND,
--     EventType 은 위 2개 + TIME_ROOM. 스크립트 MODIFY 목록과 일치.
--
-- P3. 시간의방 테이블 존재 여부 (IF NOT EXISTS 로 안전하지만, 이미 있으면 컬럼 가드가 동작하는지 확인)
--   SELECT TABLE_NAME FROM information_schema.tables
--    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'time_room%';
--   -- 이미 존재하는 테이블이 있으면 SHOW CREATE TABLE 로 컬럼을 Hibernate 엔티티와 대조한다.
--
-- ============================================================================

-- 1. time_room_entries: 참가자 입장 기록
CREATE TABLE IF NOT EXISTS time_room_entries (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    entered_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_time_room_entries_event_user (event_id, user_id),
    INDEX idx_time_room_entries_event_user (event_id, user_id),
    INDEX idx_time_room_entries_entered_at (entered_at),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 2. time_room_attempts: 퀘스트 시도 기록
CREATE TABLE IF NOT EXISTS time_room_attempts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    quest_key VARCHAR(50) NOT NULL,
    attempt_no INT NOT NULL,
    cost_drops INT NOT NULL,
    start_payload TEXT,
    started_at DATETIME(6) NOT NULL,
    submitted_at DATETIME(6),
    score INT,
    idempotency_key VARCHAR(100),
    INDEX idx_time_room_attempts_event_user (event_id, user_id),
    INDEX idx_time_room_attempts_quest (quest_key),
    INDEX idx_time_room_attempts_started_at (started_at),
    INDEX idx_time_room_attempts_idempotency (idempotency_key),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3. time_room_bests: 최고 점수 기록 (퀘스트별)
CREATE TABLE IF NOT EXISTS time_room_bests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    quest_key VARCHAR(50) NOT NULL,
    best_score INT NOT NULL,
    achieved_at DATETIME(6) NOT NULL,
    attempts INT NOT NULL,
    UNIQUE KEY uk_time_room_bests_event_user_quest (event_id, user_id, quest_key),
    INDEX idx_time_room_bests_event_user (event_id, user_id),
    INDEX idx_time_room_bests_event_user_quest (event_id, user_id, quest_key),
    INDEX idx_time_room_bests_quest (quest_key),
    INDEX idx_time_room_bests_quest_score (quest_key, best_score DESC, achieved_at),
    INDEX idx_time_room_bests_achieved_at (achieved_at),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4. time_room_rank_views: 랭킹 조회 기록 (차감용)
--    result_score/result_rank/result_total: 랭킹 조회 결과 스냅샷 (같은 Idempotency-Key 재요청에 첫 결과를 돌려주기 위함)
CREATE TABLE IF NOT EXISTS time_room_rank_views (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    kind VARCHAR(20) NOT NULL,
    quest_key VARCHAR(50),
    cost_drops INT NOT NULL,
    viewed_at DATETIME(6) NOT NULL,
    idempotency_key VARCHAR(100),
    result_score INT NULL,
    result_rank INT NULL,
    result_total INT NULL,
    INDEX idx_time_room_rank_views_event_user (event_id, user_id),
    INDEX idx_time_room_rank_views_viewed_at (viewed_at),
    INDEX idx_time_room_rank_views_idempotency (idempotency_key),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4-1. 가드: time_room_rank_views 가 이미 (result_* 없이) 존재하는 경우에만 컬럼 추가
--      MySQL 8.0 은 ADD COLUMN IF NOT EXISTS 를 지원하지 않으므로 information_schema 확인 후 PREPARE/EXECUTE
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_rank_views' AND COLUMN_NAME = 'result_score');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_rank_views ADD COLUMN result_score INT NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_rank_views' AND COLUMN_NAME = 'result_rank');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_rank_views ADD COLUMN result_rank INT NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_rank_views' AND COLUMN_NAME = 'result_total');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_rank_views ADD COLUMN result_total INT NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. time_room_wishes: 덕담 (GOOD_WORDS)
CREATE TABLE IF NOT EXISTS time_room_wishes (
  id BIGINT NOT NULL AUTO_INCREMENT,
  event_id BIGINT NOT NULL,
  from_user_id BIGINT NOT NULL,
  to_user_id BIGINT NOT NULL,
  message VARCHAR(100) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  read_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_time_room_wishes_event_from_to (event_id, from_user_id, to_user_id),
  KEY idx_time_room_wishes_event_from (event_id, from_user_id),
  KEY idx_time_room_wishes_event_to (event_id, to_user_id),
  CONSTRAINT fk_time_room_wishes_from FOREIGN KEY (from_user_id) REFERENCES users (id),
  CONSTRAINT fk_time_room_wishes_to FOREIGN KEY (to_user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 5-1. 가드: time_room_wishes 가 read_at 없이 이미 존재하는 경우에만 컬럼 추가
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'read_at');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_wishes ADD COLUMN read_at DATETIME(6) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. time_room_awards: 시상
CREATE TABLE IF NOT EXISTS time_room_awards (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    tier ENUM('FIRST', 'SECOND', 'PARTICIPANT') NOT NULL,
    quest_key VARCHAR(50),
    delivered BOOLEAN NOT NULL DEFAULT FALSE,
    delivered_at DATETIME(6),
    UNIQUE KEY uk_time_room_awards_event_user_tier_quest (event_id, user_id, tier, quest_key),
    INDEX idx_time_room_awards_event_user (event_id, user_id),
    INDEX idx_time_room_awards_tier (tier),
    INDEX idx_time_room_awards_quest_key (quest_key),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 7. drop_transactions.reason_type ENUM 에 TIME_ROOM_SPEND 추가
-- MySQL ENUM 는 자동 확장이 안 되므로 수동 ALTER 필요 (기존 ENUM 값 보존)
-- 재실행 안전: 이미 TIME_ROOM_SPEND 가 있어도 같은 정의로 MODIFY 되므로 no-op
-- 기존 값 (PREFLIGHT P1/P2 로 확인): DAILY_QUEST, WEEKLY_QUEST, MONTHLY_QUEST, QUEST_COMPLETION,
-- TAG_BONUS, GM_AWARD, GM_DEDUCT, LIKE_BONUS, COMMENT_BONUS, GIFT_RECEIVED,
-- GIFT_SENT, ATTENDANCE, ATTENDANCE_WINNER, GACHA_BET, EVENT_REWARD
ALTER TABLE drop_transactions
  MODIFY COLUMN reason_type ENUM(
    'DAILY_QUEST', 'WEEKLY_QUEST', 'MONTHLY_QUEST', 'QUEST_COMPLETION',
    'TAG_BONUS', 'GM_AWARD', 'GM_DEDUCT', 'LIKE_BONUS', 'COMMENT_BONUS',
    'GIFT_RECEIVED', 'GIFT_SENT', 'ATTENDANCE', 'ATTENDANCE_WINNER',
    'GACHA_BET', 'EVENT_REWARD', 'TIME_ROOM_SPEND'
  ) NOT NULL;

-- 8. events.type ENUM 에 TIME_ROOM 추가 (ENUM 은 자동 확장 안 됨)
-- 재실행 안전: 같은 정의로 MODIFY 되므로 no-op
ALTER TABLE events
  MODIFY COLUMN type ENUM('PHOTO_BINGO', 'PHOTO_EXHIBITION', 'TIME_ROOM') NOT NULL;

-- 9. time_room_cells: 시간 조각 점령전 보드 셀
CREATE TABLE IF NOT EXISTS time_room_cells (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    idx INT NOT NULL,
    owner_user_id BIGINT,
    owned_since DATETIME(6),
    locked_until DATETIME(6),
    UNIQUE KEY uk_time_room_cells_event_idx (event_id, idx),
    INDEX idx_time_room_cells_event_idx (event_id, idx),
    INDEX idx_time_room_cells_owner (owner_user_id),
    INDEX idx_time_room_cells_locked_until (locked_until),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (owner_user_id) REFERENCES users(id) ON DELETE SET NULL
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 10. time_room_cell_holds: 셀 소유 기록 (insert-only 원장)
CREATE TABLE IF NOT EXISTS time_room_cell_holds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    cell_idx INT NOT NULL,
    user_id BIGINT NOT NULL,
    held_from DATETIME(6) NOT NULL,
    held_to DATETIME(6),
    INDEX idx_time_room_cell_holds_event_cell (event_id, cell_idx),
    INDEX idx_time_room_cell_holds_event_user (event_id, user_id),
    INDEX idx_time_room_cell_holds_held_from (held_from),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================================
-- POSTCHECK (실행 후 운영자 확인 — 8개 테이블 + 컬럼 존재)
-- ============================================================================
-- Q1. 시간의방 테이블 8개 (time_room_entries, _attempts, _bests, _rank_views, _wishes, _awards, _cells, _cell_holds)
--   SELECT TABLE_NAME FROM information_schema.tables
--    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'time_room%' ORDER BY TABLE_NAME;
--   -- 기대: 8 행
--
-- Q2. 추가 컬럼 확인 (기대 6행: rank_views 의 result_score/result_rank/result_total, wishes.read_at,
--     drop_transactions.reason_type, events.type 은 ENUM 값 포함 확인)
--   SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE FROM information_schema.columns
--    WHERE TABLE_SCHEMA = DATABASE()
--      AND ((TABLE_NAME = 'time_room_rank_views' AND COLUMN_NAME IN ('result_score','result_rank','result_total'))
--        OR (TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'read_at')
--        OR (TABLE_NAME = 'drop_transactions' AND COLUMN_NAME = 'reason_type')
--        OR (TABLE_NAME = 'events' AND COLUMN_NAME = 'type'));
--
-- Q3. ENUM 값에 TIME_ROOM_SPEND / TIME_ROOM 포함 확인 (각 1행 이상이어야 함)
--   SELECT COLUMN_TYPE FROM information_schema.columns
--    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'drop_transactions' AND COLUMN_NAME = 'reason_type'
--      AND COLUMN_TYPE LIKE '%TIME_ROOM_SPEND%';
--   SELECT COLUMN_TYPE FROM information_schema.columns
--    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'events' AND COLUMN_NAME = 'type'
--      AND COLUMN_TYPE LIKE '%TIME_ROOM%';
