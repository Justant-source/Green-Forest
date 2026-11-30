-- 2026-11-30 시간 속 덕담(감사카드) 메시지 최대 길이 100 → 200자
-- 대상: time_room_wishes.message VARCHAR(100) → VARCHAR(200)
-- 넓히기만 하므로 기존 데이터 손실 없음. 재실행해도 결과 동일.

-- PREFLIGHT: 현재 길이 확인 (100 이어야 함)
SELECT column_type FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_wishes' AND column_name = 'message';

ALTER TABLE time_room_wishes
  MODIFY COLUMN `message` VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL;

-- POSTCHECK: varchar(200) 이어야 함
SELECT column_type FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'time_room_wishes' AND column_name = 'message';
