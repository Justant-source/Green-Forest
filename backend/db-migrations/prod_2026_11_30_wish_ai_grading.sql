-- 2026-11-30 시간 속 덕담 AI 채점: time_room_wishes 에 채점 컬럼 7개 추가
-- 대상: time_room_wishes (전부 NULL 허용, 기존 행 값 변경 없음)
--   ai_status ENUM('PENDING','GRADING','DONE','FAILED') NULL  (NULL = 이 기능 이전 레거시 행, PENDING 과 동일 취급)
--   ai_bonus INT NULL, ai_override_bonus INT NULL, ai_detail TEXT NULL, ai_attempts INT NULL
--   ai_claimed_at DATETIME(6) NULL, ai_graded_at DATETIME(6) NULL
-- 재실행해도 결과 동일: 각 컬럼은 information_schema 확인 후 없을 때만 ADD (MySQL 8.0 은 ADD COLUMN IF NOT EXISTS 미지원).
-- prod 는 ddl-auto=validate 이므로 백엔드 배포 전에 실행한다.

-- ============================================================================
-- PREFLIGHT (운영자가 prod 에서 직접 확인 — 이 스크립트는 prod 에 자동 접속하지 않는다)
-- ============================================================================
-- P1. time_room_wishes 현재 컬럼 목록 (ai_* 가 0건이어야 정상. 이미 일부 있으면 아래 가드가 건너뛴다)
SELECT column_name, column_type, is_nullable
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_wishes'
 ORDER BY ordinal_position;

-- ============================================================================

-- 1. ai_status
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'ai_status');
SET @ddl = IF(@col_exists = 0, "ALTER TABLE time_room_wishes ADD COLUMN ai_status ENUM('PENDING','GRADING','DONE','FAILED') NULL", 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. ai_bonus
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'ai_bonus');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_wishes ADD COLUMN ai_bonus INT NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. ai_override_bonus
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'ai_override_bonus');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_wishes ADD COLUMN ai_override_bonus INT NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. ai_detail
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'ai_detail');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_wishes ADD COLUMN ai_detail TEXT NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. ai_attempts
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'ai_attempts');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_wishes ADD COLUMN ai_attempts INT NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. ai_claimed_at
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'ai_claimed_at');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_wishes ADD COLUMN ai_claimed_at DATETIME(6) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 7. ai_graded_at
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_wishes' AND COLUMN_NAME = 'ai_graded_at');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_wishes ADD COLUMN ai_graded_at DATETIME(6) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- POSTCHECK: ai_* 7개가 모두 보여야 하고 타입이 위와 같아야 한다 (7행)
SELECT column_name, column_type, is_nullable
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_wishes' AND column_name LIKE 'ai\_%'
 ORDER BY ordinal_position;
