-- 2026-11-30 시간의 방 상품 수령 관리: time_room_awards 에 수령 메모 컬럼 추가
-- 대상: time_room_awards.delivery_memo VARCHAR(255) NULL (기존 행 값 변경 없음)
-- 재실행해도 결과 동일: information_schema 확인 후 없을 때만 ADD (MySQL 8.0 은 ADD COLUMN IF NOT EXISTS 미지원).
-- prod 는 ddl-auto=validate 이므로 백엔드 배포 전에 실행한다.

-- PREFLIGHT: 현재 컬럼 목록 (delivery_memo 가 없어야 정상. 있으면 아래 가드가 건너뛴다)
SELECT column_name, column_type, is_nullable
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_awards'
 ORDER BY ordinal_position;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'time_room_awards' AND COLUMN_NAME = 'delivery_memo');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE time_room_awards ADD COLUMN delivery_memo VARCHAR(255) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- POSTCHECK: delivery_memo varchar(255) YES 1건
SELECT column_name, column_type, is_nullable
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_awards' AND column_name = 'delivery_memo';
