-- 2026-12-01 스키마 정리 2차: varchar -> ENUM 8개 / outbound_events.created_at / users.total_drops CHECK
--
-- 실행 순서 (필수):
--   1) prod_2026_12_01_schema_hardening.sql        (FK / 인덱스 / UNIQUE. 이 파일과 순서 무관하지만 먼저 권장)
--   2) 이 파일 prod_2026_12_01_schema_enum_check.sql
--   3) prod_2026_12_01_collation_unify.sql         (선택, 점검 시간. 이 파일 뒤에 실행 — ENUM 컬럼도 함께 0900_ai_ci 로 변환됨)
--   백엔드 배포와의 관계:
--     * quest_completion_log.quest_type 은 값이 '일일'/'주간' -> 'DAILY'/'WEEKLY' 로 바뀐다. 구 코드는 한글 리터럴을 쓰므로
--       이 파일을 적용한 DB 에 구 백엔드가 쓰면 INSERT 가 실패한다(일일/주간 퀘스트 지급 오류).
--       => 백엔드 중지 -> DB 백업 -> 이 파일 -> 신 백엔드 기동 순서(짧은 점검). 나머지 컬럼(varchar->ENUM)은 구/신 코드 모두 호환.
--     * users.total_drops CHECK 는 신 코드(GM 차감 400 거부, 회수 0 클램프)와 함께 적용해야 한다.
--       구 코드에서 GM 차감/회수가 잔액을 음수로 만들면 CHECK 위반으로 500 이 난다.
-- 재실행 안전: 모든 단계는 information_schema 가드. 이미 적용됐으면 no-op(SKIP/already 행만 출력). 위반 데이터가 있으면 그 단계만 SKIP.
-- 실행: mysql -uroot -p --default-character-set=utf8mb4 <db> < 이 파일  (DELIMITER 사용 -> mysql 클라이언트)
-- prod 는 ddl-auto=validate. 엔티티는 String/enum 필드 그대로 ENUM 컬럼에 매핑된다(검증 완료: dev 에서 validate 기동 성공).
-- 롤백: 변환 전 백업 복원. (ENUM -> VARCHAR 역변환은 가능하나 quest_type 한글 복원은 수동)

SET NAMES utf8mb4;

-- ============================================================================
-- PREFLIGHT (조회만): 현재 값 분포. ENUM 목록에 없는 값이 있으면 해당 컬럼 변환은 SKIP 된다.
-- ============================================================================
SELECT 'users.role' AS col, role AS v, COUNT(*) AS n FROM users GROUP BY role;
SELECT 'category_requests.status' AS col, status AS v, COUNT(*) AS n FROM category_requests GROUP BY status;
SELECT 'notifications.type' AS col, type AS v, COUNT(*) AS n FROM notifications GROUP BY type;
SELECT 'outbound_events.event_type' AS col, event_type AS v, COUNT(*) AS n FROM outbound_events GROUP BY event_type;
SELECT 'time_room_rank_views.kind' AS col, kind AS v, COUNT(*) AS n FROM time_room_rank_views GROUP BY kind;
SELECT 'photo_exhibition_reward_grants.grant_kind' AS col, grant_kind AS v, COUNT(*) AS n FROM photo_exhibition_reward_grants GROUP BY grant_kind;
SELECT 'photo_exhibition_submissions.result_tier' AS col, result_tier AS v, COUNT(*) AS n FROM photo_exhibition_submissions GROUP BY result_tier;
SELECT 'quest_completion_log.quest_type' AS col, HEX(quest_type) AS v_hex, COUNT(*) AS n FROM quest_completion_log GROUP BY quest_type;
SELECT 'users.total_drops < 0' AS chk, COUNT(*) AS n FROM users WHERE total_drops < 0;
SELECT 'outbound_events.created_at NULL rows' AS chk, COUNT(*) AS n FROM outbound_events WHERE created_at IS NULL;

DROP PROCEDURE IF EXISTS gf_to_enum;

DELIMITER $$

-- p_vals 예: "'USER','ADMIN'". 컬럼의 NULL 허용/기본값은 그대로 보존한다.
CREATE PROCEDURE gf_to_enum(IN p_tbl VARCHAR(64), IN p_col VARCHAR(64), IN p_vals VARCHAR(500))
BEGIN
    DECLARE v_type VARCHAR(64);
    DECLARE v_null VARCHAR(3);
    DECLARE v_def TEXT;
    DECLARE v_bad INT DEFAULT 0;
    SELECT data_type, is_nullable, column_default INTO v_type, v_null, v_def
      FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = p_tbl AND column_name = p_col;
    IF v_type IS NULL THEN
        SELECT CONCAT('absent, skip ', p_tbl, '.', p_col) AS result;
    ELSEIF v_type = 'enum' THEN
        SELECT CONCAT('already enum, skip ', p_tbl, '.', p_col) AS result;
    ELSE
        SET @gf_sql = CONCAT('SELECT COUNT(*) INTO @gf_bad FROM `', p_tbl, '` WHERE `', p_col, '` IS NOT NULL AND `', p_col, '` NOT IN (', p_vals, ')');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        SET v_bad = @gf_bad;
        IF v_bad > 0 THEN
            SELECT CONCAT('SKIP ', p_tbl, '.', p_col, ': ', v_bad, ' rows outside enum list') AS result;
        ELSE
            SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` MODIFY COLUMN `', p_col, '` ENUM(', p_vals, ') ',
                                 IF(v_null = 'NO', 'NOT NULL', 'NULL'),
                                 IF(v_def IS NULL, '', CONCAT(' DEFAULT ', QUOTE(v_def))));
            PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
            SELECT CONCAT('CONVERTED ', p_tbl, '.', p_col, ' -> ENUM(', p_vals, ')') AS result;
        END IF;
    END IF;
END$$

DELIMITER ;

-- ============================================================================
-- A. varchar -> ENUM  (값 목록 = dev/prod 실제 값 ∪ 코드가 쓰는 모든 값)
-- ============================================================================
CALL gf_to_enum('users', 'role', "'USER','ADMIN'");
CALL gf_to_enum('category_requests', 'status', "'PENDING','APPROVED','REJECTED'");
-- NotificationType 전체(구 퀘스트 알림 QUEST_CREATED/QUEST_DEADLINE 포함: 과거 행 보호)
CALL gf_to_enum('notifications', 'type', "'TAG','COMMENT','DROP_AWARD','QUEST_CREATED','QUEST_DEADLINE','HAZARD','ANNOUNCEMENT','EVENT_REWARD','REQUEST'");
CALL gf_to_enum('outbound_events', 'event_type', "'ATTENDANCE_WINNER','GACHA_WIN','STAGE_UP'");
CALL gf_to_enum('time_room_rank_views', 'kind', "'RANK1','RANK2','RANK3'");
CALL gf_to_enum('photo_exhibition_reward_grants', 'grant_kind', "'PARTICIPANT','VOTER','FIRST','SECOND','THIRD'");
CALL gf_to_enum('photo_exhibition_submissions', 'result_tier', "'FIRST','SECOND','THIRD'");

-- quest_completion_log.quest_type: 한글 -> 영문 데이터 변환 후 ENUM. (컬럼이 아직 varchar 일 때만 UPDATE: 재실행 no-op)
-- 한글은 클라이언트 인코딩 영향을 피하려고 HEX 리터럴로 비교한다. 일일=0xEC9DBCEC9DBC, 주간=0xECA3BCEAB084
DELIMITER $$
CREATE PROCEDURE gf_quest_type_to_enum()
BEGIN
    DECLARE v_type VARCHAR(64);
    SELECT data_type INTO v_type FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'quest_completion_log' AND column_name = 'quest_type';
    IF v_type = 'varchar' THEN
        UPDATE quest_completion_log SET quest_type = 'DAILY'  WHERE HEX(quest_type) = 'EC9DBCEC9DBC';
        UPDATE quest_completion_log SET quest_type = 'WEEKLY' WHERE HEX(quest_type) = 'ECA3BCEAB084';
    END IF;
END$$
DELIMITER ;
CALL gf_quest_type_to_enum();
DROP PROCEDURE IF EXISTS gf_quest_type_to_enum;
CALL gf_to_enum('quest_completion_log', 'quest_type', "'DAILY','WEEKLY'");

DROP PROCEDURE IF EXISTS gf_to_enum;

-- ============================================================================
-- C. outbound_events.created_at -> datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
--    (기존 datetime(3) DEFAULT CURRENT_TIMESTAMP(3) 는 하드닝 6단계가 default 때문에 SKIP 했던 것. 값은 보존, 정밀도만 확장)
-- ============================================================================
SET @oe_ok = (SELECT COUNT(*) FROM information_schema.columns
               WHERE table_schema = DATABASE() AND table_name = 'outbound_events' AND column_name = 'created_at'
                 AND datetime_precision = 6 AND is_nullable = 'NO' AND column_default = 'CURRENT_TIMESTAMP(6)');
SET @oe_exists = (SELECT COUNT(*) FROM information_schema.columns
                   WHERE table_schema = DATABASE() AND table_name = 'outbound_events' AND column_name = 'created_at');
SET @oe_nulls = (SELECT COUNT(*) FROM outbound_events WHERE created_at IS NULL);
SET @ddl = IF(@oe_exists = 0, "SELECT 'outbound_events.created_at absent, skip' AS result",
              IF(@oe_ok > 0, "SELECT 'outbound_events.created_at already datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), skip' AS result",
                 IF(@oe_nulls > 0, CONCAT("SELECT 'SKIP outbound_events.created_at: NULL rows=", @oe_nulls, "' AS result"),
                    'ALTER TABLE outbound_events MODIFY COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)')));
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- D. users.total_drops >= 0 CHECK (신 코드: GM 차감은 잔액 초과 시 400, 회수는 0 클램프)
--    음수 행이 있으면 SKIP. MySQL 8.0.16+ 은 CHECK 를 강제한다.
-- ============================================================================
SET @chk_exists = (SELECT COUNT(*) FROM information_schema.table_constraints
                    WHERE table_schema = DATABASE() AND table_name = 'users'
                      AND constraint_name = 'chk_users_total_drops_nonneg' AND constraint_type = 'CHECK');
SET @neg_rows = (SELECT COUNT(*) FROM users WHERE total_drops < 0);
SET @ddl = IF(@chk_exists > 0, "SELECT 'chk_users_total_drops_nonneg exists, skip' AS result",
              IF(@neg_rows > 0, CONCAT("SELECT 'SKIP chk_users_total_drops_nonneg: negative rows=", @neg_rows, "' AS result"),
                 'ALTER TABLE users ADD CONSTRAINT chk_users_total_drops_nonneg CHECK (total_drops >= 0)'));
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- POSTCHECK (조회만)
-- ============================================================================
SELECT table_name, column_name, column_type, is_nullable, column_default
  FROM information_schema.columns
 WHERE table_schema = DATABASE()
   AND ((table_name = 'users' AND column_name = 'role')
     OR (table_name = 'category_requests' AND column_name = 'status')
     OR (table_name = 'notifications' AND column_name = 'type')
     OR (table_name = 'outbound_events' AND column_name IN ('event_type', 'created_at'))
     OR (table_name = 'time_room_rank_views' AND column_name = 'kind')
     OR (table_name = 'photo_exhibition_reward_grants' AND column_name = 'grant_kind')
     OR (table_name = 'photo_exhibition_submissions' AND column_name = 'result_tier')
     OR (table_name = 'quest_completion_log' AND column_name = 'quest_type'))
 ORDER BY table_name, column_name;
SELECT tc.constraint_name, cc.check_clause, tc.enforced
  FROM information_schema.table_constraints tc
  JOIN information_schema.check_constraints cc
    ON cc.constraint_schema = tc.constraint_schema AND cc.constraint_name = tc.constraint_name
 WHERE tc.table_schema = DATABASE() AND tc.table_name = 'users' AND tc.constraint_type = 'CHECK';
SELECT quest_type, COUNT(*) AS n FROM quest_completion_log GROUP BY quest_type;
