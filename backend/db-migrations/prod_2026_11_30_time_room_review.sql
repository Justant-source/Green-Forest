-- 2026-11-30 시간의 방 부정 의심 수동 검토: 제외 처리 + 퀘스트 1위 확정 테이블 추가
-- 대상: time_room_exclusions (시도/사용자 단위 제외 기록, 취소는 revoked_at으로 소프트 삭제)
--       time_room_quest_confirmations (퀘스트별 1위 확정 스냅샷, 이벤트·퀘스트당 1행)
-- 신규 테이블만 생성하므로 기존 데이터 영향 없음. 재실행해도 결과 동일(IF NOT EXISTS).

-- PREFLIGHT: 두 테이블이 없어야 정상 (있으면 기존 구조를 먼저 확인)
SELECT table_name FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name IN ('time_room_exclusions', 'time_room_quest_confirmations');

CREATE TABLE IF NOT EXISTS time_room_exclusions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    quest_key VARCHAR(50) NOT NULL,
    user_id BIGINT NOT NULL,
    attempt_id BIGINT NULL,  -- NULL = 사용자 단위 제외 (TERRITORY)
    reason VARCHAR(300) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    revoked_by BIGINT NULL,
    INDEX idx_tre_event_quest (event_id, quest_key)
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS time_room_quest_confirmations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    quest_key VARCHAR(50) NOT NULL,
    first_user_id BIGINT NULL,
    first_score INT NULL,
    confirmed_by BIGINT NOT NULL,
    confirmed_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_trqc_event_quest (event_id, quest_key)
) CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ENGINE=InnoDB;

-- POSTCHECK: 두 테이블이 모두 보여야 한다
SELECT table_name, table_rows FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name IN ('time_room_exclusions', 'time_room_quest_confirmations');
