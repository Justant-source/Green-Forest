-- 2026-11-29: 시간의 방 이벤트 추가
-- 신규 테이블 및 기존 테이블 수정

-- 1. time_room_entries: 참가자 입장 기록
CREATE TABLE time_room_entries (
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
CREATE TABLE time_room_attempts (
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
CREATE TABLE time_room_bests (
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
CREATE TABLE time_room_rank_views (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    kind VARCHAR(20) NOT NULL,
    quest_key VARCHAR(50),
    cost_drops INT NOT NULL,
    viewed_at DATETIME(6) NOT NULL,
    idempotency_key VARCHAR(100),
    INDEX idx_time_room_rank_views_event_user (event_id, user_id),
    INDEX idx_time_room_rank_views_viewed_at (viewed_at),
    INDEX idx_time_room_rank_views_idempotency (idempotency_key),
    FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 5. time_room_wishes: 덕담 (D 에이전트 추가)
-- (스키마는 D 에이전트에서 정의)

-- 6. time_room_awards: 시상 (F 에이전트 추가)
CREATE TABLE time_room_awards (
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

-- 7. drop_transactions.reason_type 컬럼 ENUM 확인 및 TIME_ROOM_SPEND 추가
-- MySQL ENUM 는 자동 확장이 안 되므로 수동 ALTER 필요 (기존 ENUM 값 보존)
-- 현재 ENUM 값: DAILY_QUEST, WEEKLY_QUEST, MONTHLY_QUEST, QUEST_COMPLETION,
-- TAG_BONUS, GM_AWARD, GM_DEDUCT, LIKE_BONUS, COMMENT_BONUS, GIFT_RECEIVED,
-- GIFT_SENT, ATTENDANCE, ATTENDANCE_WINNER, GACHA_BET, EVENT_REWARD

-- ENUM 컬럼이 존재하고 문자열이 아니면 ALTER
-- (이미 VARCHAR 형태이면 스킵, 성능 고려)
-- ENUM 추가 (기존 값 모두 포함 + TIME_ROOM_SPEND)
ALTER TABLE drop_transactions
  MODIFY COLUMN reason_type ENUM(
    'DAILY_QUEST', 'WEEKLY_QUEST', 'MONTHLY_QUEST', 'QUEST_COMPLETION',
    'TAG_BONUS', 'GM_AWARD', 'GM_DEDUCT', 'LIKE_BONUS', 'COMMENT_BONUS',
    'GIFT_RECEIVED', 'GIFT_SENT', 'ATTENDANCE', 'ATTENDANCE_WINNER',
    'GACHA_BET', 'EVENT_REWARD', 'TIME_ROOM_SPEND'
  ) NOT NULL;

-- 8. events.type ENUM 에 TIME_ROOM 추가 (ENUM 은 자동 확장 안 됨)
ALTER TABLE events
  MODIFY COLUMN type ENUM('PHOTO_BINGO', 'PHOTO_EXHIBITION', 'TIME_ROOM') NOT NULL;

-- 9. 덕담 (GOOD_WORDS)
CREATE TABLE time_room_wishes (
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

-- 10. 랭킹 조회 결과 스냅샷 (같은 Idempotency-Key 재요청에 첫 결과를 돌려주기 위함)
ALTER TABLE time_room_rank_views
  ADD COLUMN result_score INT NULL,
  ADD COLUMN result_rank INT NULL,
  ADD COLUMN result_total INT NULL;

-- 11. time_room_cells: 시간 조각 점령전 보드 셀
CREATE TABLE time_room_cells (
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

-- 12. time_room_cell_holds: 셀 소유 기록 (insert-only 원장)
CREATE TABLE time_room_cell_holds (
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
