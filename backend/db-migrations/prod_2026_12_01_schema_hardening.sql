-- 2026-12-01 스키마 보강: FK / 인덱스 정리 / 멱등키 UNIQUE / 시각 정밀도 / total_drops CHECK
-- 대상: time_room_exclusions, time_room_quest_confirmations, time_room_wishes, time_room_attempts,
--       time_room_rank_views, time_room_bests, time_room_cells, time_room_entries, users, outbound_events
-- 재실행해도 결과 동일: 모든 단계는 information_schema 가드(없을 때만 적용). 두 번째 실행은 no-op.
-- 사전 조건: DB 백업 완료. 실행: mysql --table vgc_db < 이 파일  (DELIMITER 사용 → mysql 클라이언트로 실행)
-- prod 는 ddl-auto=validate. 이 스크립트는 컬럼 "타입 종류"를 바꾸지 않는다(outbound_events.created_at 정밀도만 3→6).
--   FK/인덱스/CHECK 는 validate 대상이 아니므로 백엔드 배포 순서와 무관하게 먼저 적용해도 안전하다.
-- 각 단계는 PREFLIGHT 결과가 위반이면 그 단계만 건너뛰고(SKIP 행 출력) 계속 진행한다. 맨 끝 POSTCHECK 로 최종 상태 확인.
-- 의도적으로 하지 않는 것:
--   * time_room_wishes.from_user_id / to_user_id FK 의 ON DELETE 동작 변경 (실제 덕담 메시지의 삭제 정책은 제품 결정)
--   * time_room_exclusions.created_by / revoked_by FK (관리자 감사 기록은 계정 삭제 후에도 남아야 함 → 인덱스만)
--   * UNIQUE 키 삭제 (중복 인덱스 제거는 "다른 인덱스가 왼쪽 접두로 완전히 덮는 비유니크 인덱스"만)
-- 주의: 엔티티의 @Index 선언이 아래 삭제 대상과 같은 이름이면 dev(ddl-auto=update)가 재기동 시 다시 만든다.

-- ============================================================================
-- PREFLIGHT (조회만)
-- ============================================================================
-- P1. 대상 테이블 FK 현황 (신규 FK 이름: fk_tre_*, fk_trqc_*, fk_time_room_wishes_event)
SELECT table_name, constraint_name, column_name, referenced_table_name
  FROM information_schema.key_column_usage
 WHERE table_schema = DATABASE() AND referenced_table_name IS NOT NULL
   AND table_name IN ('time_room_exclusions','time_room_quest_confirmations','time_room_wishes')
 ORDER BY table_name, constraint_name;

-- P2. 대상 테이블 인덱스 현황
SELECT table_name, index_name, non_unique, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS cols
  FROM information_schema.statistics
 WHERE table_schema = DATABASE()
   AND table_name IN ('time_room_exclusions','time_room_quest_confirmations','time_room_wishes','time_room_attempts',
                      'time_room_rank_views','time_room_bests','time_room_cells','time_room_entries','users')
 GROUP BY table_name, index_name, non_unique
 ORDER BY table_name, index_name;

-- P3. outbound_events.created_at 현재 정의 (datetime(3) 기대, default/extra 없어야 변경)
SELECT column_type, is_nullable, column_default, extra, datetime_precision
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'outbound_events' AND column_name = 'created_at';

-- P4. users.total_drops 음수 행 (0건이어야 CHECK 추가)
SELECT id, total_drops FROM users WHERE total_drops < 0 LIMIT 50;

-- ============================================================================
-- 헬퍼 프로시저 (스크립트 끝에서 삭제)
-- ============================================================================
DROP PROCEDURE IF EXISTS gf_add_index;
DROP PROCEDURE IF EXISTS gf_add_fk;
DROP PROCEDURE IF EXISTS gf_drop_redundant_index;
DROP PROCEDURE IF EXISTS gf_make_idempotency_unique;

DELIMITER $$

-- 이름이 같은 인덱스가 없을 때만 일반 인덱스 추가
CREATE PROCEDURE gf_add_index(IN p_tbl VARCHAR(64), IN p_idx VARCHAR(64), IN p_cols VARCHAR(200))
BEGIN
    DECLARE v_cnt INT DEFAULT 0;
    SELECT COUNT(*) INTO v_cnt FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = p_tbl AND index_name = p_idx;
    IF v_cnt = 0 THEN
        SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` ADD INDEX `', p_idx, '` (', p_cols, ')');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        SELECT CONCAT('ADDED INDEX ', p_tbl, '.', p_idx) AS result;
    ELSE
        SELECT CONCAT('exists, skip INDEX ', p_tbl, '.', p_idx) AS result;
    END IF;
END$$

-- FK 추가. 같은 컬럼→같은 부모 FK 가 이미 있으면 건너뜀. 고아 행(부모 없음)이 있으면 건너뛰고 id 출력.
CREATE PROCEDURE gf_add_fk(IN p_tbl VARCHAR(64), IN p_fk VARCHAR(64), IN p_col VARCHAR(64),
                           IN p_ref VARCHAR(64), IN p_on_delete VARCHAR(20))
BEGIN
    DECLARE v_cnt INT DEFAULT 0;
    DECLARE v_orphans INT DEFAULT 0;
    SELECT COUNT(*) INTO v_cnt FROM information_schema.key_column_usage
     WHERE table_schema = DATABASE() AND table_name = p_tbl AND column_name = p_col
       AND referenced_table_name = p_ref;
    IF v_cnt > 0 THEN
        SELECT CONCAT('exists, skip FK ', p_tbl, '.', p_col, ' -> ', p_ref) AS result;
    ELSE
        SET @gf_sql = CONCAT('SELECT COUNT(*) INTO @gf_orphans FROM `', p_tbl, '` t LEFT JOIN `', p_ref,
                             '` r ON r.id = t.`', p_col, '` WHERE t.`', p_col, '` IS NOT NULL AND r.id IS NULL');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        SET v_orphans = @gf_orphans;
        IF v_orphans > 0 THEN
            SELECT CONCAT('SKIP FK ', p_tbl, '.', p_col, ': orphan rows=', v_orphans, ' (아래 id 확인)') AS result;
            SET @gf_sql = CONCAT('SELECT t.id AS orphan_row_id FROM `', p_tbl, '` t LEFT JOIN `', p_ref,
                                 '` r ON r.id = t.`', p_col, '` WHERE t.`', p_col, '` IS NOT NULL AND r.id IS NULL LIMIT 50');
            PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        ELSE
            SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` ADD CONSTRAINT `', p_fk, '` FOREIGN KEY (`', p_col,
                                 '`) REFERENCES `', p_ref, '` (`id`) ON DELETE ', p_on_delete);
            PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
            SELECT CONCAT('ADDED FK ', p_tbl, '.', p_fk) AS result;
        END IF;
    END IF;
END$$

-- 중복 인덱스 삭제: (1) 존재 (2) 비유니크 (3) 다른 인덱스가 이 인덱스의 컬럼열을 왼쪽 접두로 완전히 포함할 때만.
-- (3) 이면 이 인덱스가 서비스하던 FK 도 덮는 인덱스가 서비스한다 → FK 안전. UNIQUE 는 절대 삭제하지 않는다.
CREATE PROCEDURE gf_drop_redundant_index(IN p_tbl VARCHAR(64), IN p_idx VARCHAR(64))
BEGIN
    DECLARE v_exists INT DEFAULT 0;
    DECLARE v_nonuniq INT DEFAULT 0;
    DECLARE v_n INT DEFAULT 0;
    DECLARE v_cols TEXT;
    DECLARE v_cover INT DEFAULT 0;
    SELECT COUNT(*), COALESCE(MAX(non_unique), 0), COUNT(*), GROUP_CONCAT(column_name ORDER BY seq_in_index)
      INTO v_exists, v_nonuniq, v_n, v_cols
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = p_tbl AND index_name = p_idx;
    IF v_exists = 0 THEN
        SELECT CONCAT('absent, skip DROP ', p_tbl, '.', p_idx) AS result;
    ELSEIF v_nonuniq = 0 THEN
        SELECT CONCAT('SKIP DROP ', p_tbl, '.', p_idx, ': UNIQUE 인덱스는 삭제하지 않는다') AS result;
    ELSE
        SELECT COUNT(*) INTO v_cover FROM (
            SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS cols
              FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = p_tbl AND index_name <> p_idx AND seq_in_index <= v_n
             GROUP BY index_name HAVING COUNT(*) = v_n
        ) x WHERE x.cols = v_cols;
        IF v_cover = 0 THEN
            SELECT CONCAT('SKIP DROP ', p_tbl, '.', p_idx, ': 이 컬럼열(', v_cols, ')을 접두로 덮는 다른 인덱스 없음') AS result;
        ELSE
            SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` DROP INDEX `', p_idx, '`');
            PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
            SELECT CONCAT('DROPPED redundant INDEX ', p_tbl, '.', p_idx, ' (covered by ', v_cover, ' other index)') AS result;
        END IF;
    END IF;
END$$

-- idempotency_key: 비유니크 인덱스 → UNIQUE (NULL 다중 허용). 비-NULL 중복이 있으면 건너뛰고 행 id 만 출력(키 값은 출력하지 않음).
CREATE PROCEDURE gf_make_idempotency_unique(IN p_tbl VARCHAR(64), IN p_old VARCHAR(64), IN p_new VARCHAR(64))
BEGIN
    DECLARE v_has_unique INT DEFAULT 0;
    DECLARE v_dups INT DEFAULT 0;
    DECLARE v_old INT DEFAULT 0;
    SELECT COUNT(*) INTO v_has_unique FROM (
        SELECT index_name FROM information_schema.statistics
         WHERE table_schema = DATABASE() AND table_name = p_tbl AND non_unique = 0
         GROUP BY index_name
        HAVING COUNT(*) = 1 AND MAX(column_name) = 'idempotency_key'
    ) u;
    IF v_has_unique > 0 THEN
        SELECT CONCAT('exists, skip UNIQUE ', p_tbl, '.idempotency_key') AS result;
    ELSE
        SET @gf_sql = CONCAT('SELECT COUNT(*) INTO @gf_dups FROM (SELECT idempotency_key FROM `', p_tbl,
                             '` WHERE idempotency_key IS NOT NULL GROUP BY idempotency_key HAVING COUNT(*) > 1) d');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        SET v_dups = @gf_dups;
        IF v_dups > 0 THEN
            SELECT CONCAT('SKIP UNIQUE ', p_tbl, '.idempotency_key: 중복 키 그룹=', v_dups, ' (아래 행 id 확인)') AS result;
            SET @gf_sql = CONCAT('SELECT GROUP_CONCAT(id ORDER BY id) AS duplicate_row_ids FROM `', p_tbl,
                                 '` WHERE idempotency_key IS NOT NULL GROUP BY idempotency_key HAVING COUNT(*) > 1 LIMIT 50');
            PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        ELSE
            SELECT COUNT(*) INTO v_old FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = p_tbl AND index_name = p_old;
            IF v_old > 0 THEN
                -- 한 문장으로 교체: 기존 비유니크 삭제 + UNIQUE 추가 (중간에 인덱스 없는 구간 없음)
                SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` DROP INDEX `', p_old, '`, ADD UNIQUE INDEX `', p_new, '` (idempotency_key)');
            ELSE
                SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` ADD UNIQUE INDEX `', p_new, '` (idempotency_key)');
            END IF;
            PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
            SELECT CONCAT('ADDED UNIQUE ', p_tbl, '.', p_new) AS result;
        END IF;
    END IF;
END$$

DELIMITER ;

-- ============================================================================
-- 1. time_room_exclusions: FK + 인덱스 (created_by / revoked_by 는 인덱스만, FK 없음)
-- ============================================================================
CALL gf_add_index('time_room_exclusions', 'idx_tre_event_user', '`event_id`, `user_id`');
CALL gf_add_index('time_room_exclusions', 'idx_tre_user', '`user_id`');
CALL gf_add_index('time_room_exclusions', 'idx_tre_attempt', '`attempt_id`');
CALL gf_add_index('time_room_exclusions', 'idx_tre_created_by', '`created_by`');
CALL gf_add_index('time_room_exclusions', 'idx_tre_revoked_by', '`revoked_by`');
CALL gf_add_fk('time_room_exclusions', 'fk_tre_event', 'event_id', 'events', 'CASCADE');
CALL gf_add_fk('time_room_exclusions', 'fk_tre_user', 'user_id', 'users', 'CASCADE');
CALL gf_add_fk('time_room_exclusions', 'fk_tre_attempt', 'attempt_id', 'time_room_attempts', 'SET NULL');

-- ============================================================================
-- 2. time_room_quest_confirmations: FK (event_id 는 uk_trqc_event_quest 가 인덱스 역할)
-- ============================================================================
CALL gf_add_index('time_room_quest_confirmations', 'idx_trqc_first_user', '`first_user_id`');
CALL gf_add_index('time_room_quest_confirmations', 'idx_trqc_confirmed_by', '`confirmed_by`');
CALL gf_add_fk('time_room_quest_confirmations', 'fk_trqc_event', 'event_id', 'events', 'CASCADE');
CALL gf_add_fk('time_room_quest_confirmations', 'fk_trqc_first_user', 'first_user_id', 'users', 'SET NULL');

-- ============================================================================
-- 3. time_room_wishes: event_id FK (uk_time_room_wishes_event_from_to 가 event_id 선두라 인덱스 충족)
--    from/to_user_id FK 의 ON DELETE 는 건드리지 않는다.
-- ============================================================================
CALL gf_add_fk('time_room_wishes', 'fk_time_room_wishes_event', 'event_id', 'events', 'CASCADE');

-- ============================================================================
-- 4. idempotency_key UNIQUE
-- ============================================================================
CALL gf_make_idempotency_unique('time_room_attempts', 'idx_time_room_attempts_idempotency', 'uk_time_room_attempts_idempotency');
CALL gf_make_idempotency_unique('time_room_rank_views', 'idx_time_room_rank_views_idempotency', 'uk_time_room_rank_views_idempotency');

-- ============================================================================
-- 5. 중복 인덱스 제거 (각각 UNIQUE/다른 인덱스가 왼쪽 접두로 덮는 경우만 삭제됨)
-- ============================================================================
CALL gf_drop_redundant_index('time_room_bests', 'idx_time_room_bests_event_user');         -- uk (event_id,user_id,quest_key) 접두
CALL gf_drop_redundant_index('time_room_bests', 'idx_time_room_bests_event_user_quest');   -- uk 와 동일
CALL gf_drop_redundant_index('time_room_cells', 'idx_time_room_cells_event_idx');          -- uk (event_id,idx) 와 동일
CALL gf_drop_redundant_index('time_room_entries', 'idx_time_room_entries_event_user');     -- uk (event_id,user_id) 와 동일
CALL gf_drop_redundant_index('time_room_wishes', 'idx_time_room_wishes_event_from');       -- uk (event_id,from_user_id,to_user_id) 접두
CALL gf_drop_redundant_index('users', 'idx_users_nickname');                               -- UK_2ty1xmrrgtn89xt7kyxx6ta7h(nickname) 와 동일

-- ============================================================================
-- 6. outbound_events.created_at datetime(3) → datetime(6)
--    엔티티(OutboundEvent.createdAt)는 columnDefinition 없는 LocalDateTime → Hibernate 6 은 datetime(6) 기대. 정밀도 확장만(값 보존).
--    default/extra 가 있으면 건너뜀(보존 불가). ==> default 포함 변환은 prod_2026_12_01_schema_enum_check.sql 의 C 단계가 처리한다(이 단계는 SKIP 되어도 정상).
-- ============================================================================
SET @oe_prec = (SELECT datetime_precision FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'outbound_events' AND column_name = 'created_at');
SET @oe_null = (SELECT is_nullable FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'outbound_events' AND column_name = 'created_at');
SET @oe_special = (SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_schema = DATABASE() AND table_name = 'outbound_events' AND column_name = 'created_at'
                      AND (column_default IS NOT NULL OR extra <> ''));
SET @ddl = IF(@oe_prec = 3 AND @oe_special = 0,
              CONCAT('ALTER TABLE outbound_events MODIFY COLUMN created_at DATETIME(6) ', IF(@oe_null = 'NO', 'NOT NULL', 'NULL')),
              IF(@oe_prec = 3, "SELECT 'SKIP outbound_events.created_at: default/extra 존재 — 수동 확인' AS result",
                               "SELECT 'outbound_events.created_at already datetime(6) or absent, skip' AS result"));
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- 7. [보류] users.total_drops CHECK (>= 0). 음수 행이 있으면 건너뜀(P4 결과 확인)
-- ============================================================================
-- ==> 2026-12-01 해제됨: 코드 수정(GM 차감 400 거부, 회수 0 클램프) 후 CHECK 는 prod_2026_12_01_schema_enum_check.sql 의 D 단계에서 적용한다.
--     아래 주석 블록은 이력용이며 이 파일에서는 실행하지 않는다.
-- 보류(2026-12-01): GM_DEDUCT / 관리자 회수·조정 / 태그 보너스 회수는 잔액을 음수로 만들 수 있다.
-- CHECK 를 걸면 그 경로가 DB 오류(500)로 바뀌므로, 음수 허용 여부를 정책으로 정한 뒤 아래 주석을 해제한다.
-- SET @chk_exists = (SELECT COUNT(*) FROM information_schema.table_constraints
--                     WHERE table_schema = DATABASE() AND table_name = 'users'
--                       AND constraint_name = 'chk_users_total_drops_nonneg' AND constraint_type = 'CHECK');
-- SET @neg_rows = (SELECT COUNT(*) FROM users WHERE total_drops < 0);
-- SET @ddl = IF(@chk_exists > 0, "SELECT 'chk_users_total_drops_nonneg exists, skip' AS result",
--               IF(@neg_rows > 0, CONCAT("SELECT 'SKIP chk_users_total_drops_nonneg: negative rows=", @neg_rows, "' AS result"),
--                  'ALTER TABLE users ADD CONSTRAINT chk_users_total_drops_nonneg CHECK (total_drops >= 0)'));
-- PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- 헬퍼 삭제
-- ============================================================================
DROP PROCEDURE IF EXISTS gf_add_index;
DROP PROCEDURE IF EXISTS gf_add_fk;
DROP PROCEDURE IF EXISTS gf_drop_redundant_index;
DROP PROCEDURE IF EXISTS gf_make_idempotency_unique;

-- ============================================================================
-- POSTCHECK (조회만) — 기대값
-- ============================================================================
-- C1. FK: fk_tre_event/user(CASCADE), fk_tre_attempt(SET NULL), fk_trqc_event(CASCADE), fk_trqc_first_user(SET NULL), fk_time_room_wishes_event(CASCADE)
SELECT rc.table_name, rc.constraint_name, rc.delete_rule
  FROM information_schema.referential_constraints rc
 WHERE rc.constraint_schema = DATABASE()
   AND rc.table_name IN ('time_room_exclusions','time_room_quest_confirmations','time_room_wishes')
 ORDER BY rc.table_name, rc.constraint_name;

-- C2. idempotency 인덱스 2개 모두 non_unique = 0
SELECT table_name, index_name, non_unique FROM information_schema.statistics
 WHERE table_schema = DATABASE() AND column_name = 'idempotency_key'
   AND table_name IN ('time_room_attempts','time_room_rank_views');

-- C3. 삭제 대상 인덱스가 남아 있지 않아야 함 (0행). UNIQUE 키는 그대로.
SELECT table_name, index_name FROM information_schema.statistics
 WHERE table_schema = DATABASE()
   AND (table_name, index_name) IN (('time_room_bests','idx_time_room_bests_event_user'),
                                    ('time_room_bests','idx_time_room_bests_event_user_quest'),
                                    ('time_room_cells','idx_time_room_cells_event_idx'),
                                    ('time_room_entries','idx_time_room_entries_event_user'),
                                    ('time_room_wishes','idx_time_room_wishes_event_from'),
                                    ('users','idx_users_nickname'))
 GROUP BY table_name, index_name;

-- C4. outbound_events.created_at = datetime(6)
SELECT column_type FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'outbound_events' AND column_name = 'created_at';

-- C5. CHECK 존재 + 강제 여부 (enforced = YES)
SELECT tc.constraint_name, cc.check_clause, tc.enforced
  FROM information_schema.table_constraints tc
  JOIN information_schema.check_constraints cc
    ON cc.constraint_schema = tc.constraint_schema AND cc.constraint_name = tc.constraint_name
 WHERE tc.table_schema = DATABASE() AND tc.table_name = 'users' AND tc.constraint_type = 'CHECK';
