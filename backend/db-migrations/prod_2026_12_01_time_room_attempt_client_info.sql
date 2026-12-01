-- 2026-12-01 시간의 방 시도 출처 기록: time_room_attempts 에 시작/제출 요청의 IP·User-Agent 컬럼 추가
-- 대상: time_room_attempts.start_ip / submit_ip VARCHAR(64) NULL, start_user_agent / submit_user_agent VARCHAR(300) NULL
-- 기존 행 값 변경 없음(모두 NULL). 콜레이션은 테이블 기본값을 따른다(컬럼에 지정하지 않음).
-- 재실행해도 결과 동일: information_schema 확인 후 없는 컬럼만 ADD (MySQL 8.0 은 ADD COLUMN IF NOT EXISTS 미지원).
-- prod 는 ddl-auto=validate 이므로 백엔드 배포 전에 실행한다.

-- PREFLIGHT: 현재 컬럼 목록 (네 컬럼이 없어야 정상. 있으면 아래 가드가 해당 컬럼을 건너뛴다)
SELECT column_name, column_type, is_nullable
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_attempts'
 ORDER BY ordinal_position;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_attempts' AND COLUMN_NAME = 'start_ip');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_attempts ADD COLUMN start_ip VARCHAR(64) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_attempts' AND COLUMN_NAME = 'start_user_agent');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_attempts ADD COLUMN start_user_agent VARCHAR(300) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_attempts' AND COLUMN_NAME = 'submit_ip');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_attempts ADD COLUMN submit_ip VARCHAR(64) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_attempts' AND COLUMN_NAME = 'submit_user_agent');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_attempts ADD COLUMN submit_user_agent VARCHAR(300) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- POSTCHECK: 네 컬럼이 모두 varchar, is_nullable=YES 로 보여야 한다
SELECT column_name, column_type, is_nullable
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_attempts'
   AND column_name IN ('start_ip', 'start_user_agent', 'submit_ip', 'submit_user_agent');
