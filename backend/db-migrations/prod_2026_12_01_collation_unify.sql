-- 2026-12-01 [OPTIONAL — 점검 시간(maintenance window) 필요] 콜레이션 통일: utf8mb4_unicode_ci → utf8mb4_0900_ai_ci
-- 이 파일은 prod_2026_12_01_schema_hardening.sql 과 독립이다. 필수 아님.
-- 실행 순서: schema_hardening -> prod_2026_12_01_schema_enum_check.sql -> 이 파일(마지막). ENUM 변환 뒤에 돌리면 새 ENUM 컬럼도 함께 0900_ai_ci 가 된다.
-- 대상: 전체 테이블 중 utf8mb4_0900_ai_ci 가 아닌 것을 자동 탐지(하드코딩 목록 없음, 삭제된 레거시 테이블이 있어도 무관) + 데이터베이스 기본 콜레이션.
--
-- 왜: prod 는 78개 컬럼이 utf8mb4_0900_ai_ci, 50개가 utf8mb4_unicode_ci 로 섞여 있다.
--     두 콜레이션 컬럼을 직접 JOIN/비교하는 raw SQL 은 "Illegal mix of collations" 오류 또는 인덱스 미사용을 만든다.
-- dev(prod 복제본) 기준 24개 테이블(events, photo_*, snack_*, supply_requests, system_settings, time_room_* 등). 나머지는 이미 0900_ai_ci.
--   FK 로 묶인 컬럼은 전부 BIGINT 라 FK 콜레이션 불일치 문제 없음(문자열 FK 없음, dev 에서 확인).
--
-- 위험 / 의미 차이 (UCA 4.0 unicode_ci vs UCA 9.0 0900_ai_ci):
--   1. PAD 속성: unicode_ci = PAD SPACE (끝 공백 무시: 'a' = 'a '), 0900_ai_ci = NO PAD ('a' <> 'a ').
--      → 끝 공백이 있는 문자열 키가 있으면 변환 후 조회/UNIQUE 의 동작이 달라진다. (둘 다 대소문자·악센트 무시)
--   2. 일부 문자(희귀 기호, 결합문자 등)의 동치 관계가 다르다 → 변환 후 새로 충돌(UNIQUE 위반)하거나 갈라질 수 있다.
--   3. ENUM 컬럼도 함께 변환된다 (값 목록은 유지, 비교 규칙만 변경). 정렬 순서는 ENUM 인덱스 순이라 영향 없음.
--   4. ALTER TABLE ... CONVERT TO 는 테이블 전체 재구성(ALGORITHM=COPY, 쓰기 차단). 이 DB 의 테이블은 모두 소규모(최대 수백 행)라
--      수 초 이내지만, 변환 중에는 해당 테이블 쓰기가 막히고 FK 가 걸린 부모/자식 테이블과 메타데이터 락을 다툰다.
--      → 이벤트 없는 시간대(새벽), 백업 직후 실행. 백엔드는 켜져 있어도 되지만 쓰기 요청이 잠깐 대기/실패할 수 있다.
--   5. Hibernate validate 는 콜레이션을 검사하지 않는다. 컬럼 타입(varchar/enum/text)은 변하지 않는다.
--   6. 변환 후에도 ddl-auto=update 가 도는 dev 는 기존 컬럼을 건드리지 않는다.
-- 롤백: 변환 전 백업 복원, 또는 같은 문장에 COLLATE utf8mb4_unicode_ci 로 역변환 (끝 공백 의미가 다시 바뀜).
--
-- 재실행 안전: 테이블/컬럼 중 target 이 아닌 콜레이션이 하나라도 있을 때만 ALTER 한다. 모두 변환돼 있으면 no-op.
-- PREFLIGHT 는 조회만 한다(자동 중단 없음). 위반(끝 공백 키 또는 새 충돌)이 보이면 CALL 단계를 실행하지 말고 중단한다.

-- ============================================================================
-- PREFLIGHT 1: 현재 콜레이션 분포 (unicode_ci 컬럼이 변환 대상)
-- ============================================================================
SELECT table_name, COALESCE(collation_name, 'n/a') AS collation_name, COUNT(*) AS cols
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND collation_name IS NOT NULL
 GROUP BY table_name, collation_name
 ORDER BY collation_name, table_name;

-- ============================================================================
-- PREFLIGHT 2: 문자열 UNIQUE/PK 키의 의미 변화 점검 (전부 0행이어야 안전)
--   대상 키: system_settings.setting_key(PK), snack_catalog_items(ssg_item_id, category),
--            photo_exhibition_reward_grants(event_id,user_id,grant_kind), time_room_awards(..., quest_key),
--            time_room_bests(..., quest_key), time_room_quest_confirmations(event_id, quest_key),
--            time_room_attempts.idempotency_key / time_room_rank_views.idempotency_key (하드닝 후 UNIQUE)
--   (a) 끝 공백이 있는 키 값 — NO PAD 로 바뀌면 다른 값이 됨
--   (b) 0900_ai_ci 기준으로 새로 충돌하는 그룹
-- ============================================================================
-- (a) 끝 공백
-- UNION 은 컬럼 콜레이션이 섞여 있으면 1271 오류이므로 값마다 COLLATE 를 명시한다.
SELECT 'system_settings' AS t, (setting_key COLLATE utf8mb4_0900_ai_ci) AS v FROM system_settings WHERE setting_key <> TRIM(TRAILING ' ' FROM setting_key)
UNION ALL SELECT 'snack_catalog_items', (ssg_item_id COLLATE utf8mb4_0900_ai_ci) FROM snack_catalog_items WHERE ssg_item_id <> TRIM(TRAILING ' ' FROM ssg_item_id)
UNION ALL SELECT 'photo_exhibition_reward_grants', (CAST(grant_kind AS CHAR) COLLATE utf8mb4_0900_ai_ci) FROM photo_exhibition_reward_grants WHERE CAST(grant_kind AS CHAR) <> TRIM(TRAILING ' ' FROM CAST(grant_kind AS CHAR))
UNION ALL SELECT 'time_room_awards', (quest_key COLLATE utf8mb4_0900_ai_ci) FROM time_room_awards WHERE quest_key IS NOT NULL AND quest_key <> TRIM(TRAILING ' ' FROM quest_key)
UNION ALL SELECT 'time_room_bests', (quest_key COLLATE utf8mb4_0900_ai_ci) FROM time_room_bests WHERE quest_key <> TRIM(TRAILING ' ' FROM quest_key)
UNION ALL SELECT 'time_room_quest_confirmations', (quest_key COLLATE utf8mb4_0900_ai_ci) FROM time_room_quest_confirmations WHERE quest_key <> TRIM(TRAILING ' ' FROM quest_key)
UNION ALL SELECT 'time_room_attempts.idempotency_key (id)', (CAST(id AS CHAR) COLLATE utf8mb4_0900_ai_ci) FROM time_room_attempts WHERE idempotency_key IS NOT NULL AND idempotency_key <> TRIM(TRAILING ' ' FROM idempotency_key)
UNION ALL SELECT 'time_room_rank_views.idempotency_key (id)', (CAST(id AS CHAR) COLLATE utf8mb4_0900_ai_ci) FROM time_room_rank_views WHERE idempotency_key IS NOT NULL AND idempotency_key <> TRIM(TRAILING ' ' FROM idempotency_key);

-- (b) 0900_ai_ci 기준 충돌 그룹 (각 쿼리 0행이어야 함. 컬럼을 명시 콜레이션으로 비교해 변환 후 결과를 미리 본다)
SELECT 'system_settings' AS t, COUNT(*) AS rows_in_group FROM system_settings
 GROUP BY (setting_key COLLATE utf8mb4_0900_ai_ci) HAVING COUNT(*) > 1;
SELECT 'snack_catalog_items' AS t, COUNT(*) AS rows_in_group FROM snack_catalog_items
 GROUP BY (ssg_item_id COLLATE utf8mb4_0900_ai_ci), category HAVING COUNT(*) > 1;
SELECT 'photo_exhibition_reward_grants' AS t, COUNT(*) AS rows_in_group FROM photo_exhibition_reward_grants
 GROUP BY event_id, user_id, (grant_kind COLLATE utf8mb4_0900_ai_ci) HAVING COUNT(*) > 1;
SELECT 'time_room_awards' AS t, COUNT(*) AS rows_in_group FROM time_room_awards
 GROUP BY event_id, user_id, tier, (quest_key COLLATE utf8mb4_0900_ai_ci) HAVING COUNT(*) > 1;
SELECT 'time_room_bests' AS t, COUNT(*) AS rows_in_group FROM time_room_bests
 GROUP BY event_id, user_id, (quest_key COLLATE utf8mb4_0900_ai_ci) HAVING COUNT(*) > 1;
SELECT 'time_room_quest_confirmations' AS t, COUNT(*) AS rows_in_group FROM time_room_quest_confirmations
 GROUP BY event_id, (quest_key COLLATE utf8mb4_0900_ai_ci) HAVING COUNT(*) > 1;
SELECT 'time_room_attempts.idempotency_key' AS t, GROUP_CONCAT(id ORDER BY id) AS row_ids FROM time_room_attempts
 WHERE idempotency_key IS NOT NULL GROUP BY (idempotency_key COLLATE utf8mb4_0900_ai_ci) HAVING COUNT(*) > 1;
SELECT 'time_room_rank_views.idempotency_key' AS t, GROUP_CONCAT(id ORDER BY id) AS row_ids FROM time_room_rank_views
 WHERE idempotency_key IS NOT NULL GROUP BY (idempotency_key COLLATE utf8mb4_0900_ai_ci) HAVING COUNT(*) > 1;

-- 참고: unicode_ci → 0900_ai_ci 는 "더 엄격(NO PAD)" 방향이라 위 (b) 새 충돌은 거의 없고, 실질 위험은 (a) 끝 공백이다.
-- (b) 가 0행이어도 UNIQUE 가 있는 문자열 컬럼이 위 목록에 없다면 알려 달라 — 엔티티 기준 목록이며 prod 에서
--   SHOW CREATE TABLE 로 문자열 포함 UNIQUE 를 한 번 더 확인할 것:
SELECT s.table_name, s.index_name, GROUP_CONCAT(s.column_name ORDER BY s.seq_in_index) AS cols
  FROM information_schema.statistics s
  JOIN information_schema.columns c
    ON c.table_schema = s.table_schema AND c.table_name = s.table_name AND c.column_name = s.column_name
 WHERE s.table_schema = DATABASE() AND s.non_unique = 0 AND c.collation_name = 'utf8mb4_unicode_ci'
 GROUP BY s.table_name, s.index_name
 ORDER BY s.table_name, s.index_name;

-- ============================================================================
-- 변환 (헬퍼 프로시저: 변환할 게 있을 때만 ALTER)
-- ============================================================================
DROP PROCEDURE IF EXISTS gf_convert_collation;

DELIMITER $$

CREATE PROCEDURE gf_convert_collation(IN p_tbl VARCHAR(64))
BEGIN
    DECLARE v_exists INT DEFAULT 0;
    DECLARE v_need INT DEFAULT 0;
    SELECT COUNT(*) INTO v_exists FROM information_schema.tables
     WHERE table_schema = DATABASE() AND table_name = p_tbl;
    IF v_exists = 0 THEN
        SELECT CONCAT('absent, skip ', p_tbl) AS result;
    ELSE
        -- 문자열 컬럼이 다른 콜레이션이거나, 문자열 컬럼이 없어도 테이블 기본 콜레이션이 다르면 변환 대상
        SELECT (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = p_tbl
                   AND collation_name IS NOT NULL AND collation_name <> 'utf8mb4_0900_ai_ci')
             + (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema = DATABASE() AND table_name = p_tbl
                   AND table_collation <> 'utf8mb4_0900_ai_ci')
          INTO v_need;
        IF v_need = 0 THEN
            SELECT CONCAT('already 0900_ai_ci, skip ', p_tbl) AS result;
        ELSE
            SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci');
            PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
            SELECT CONCAT('CONVERTED ', p_tbl, ' (', v_need, ' mismatches)') AS result;
        END IF;
    END IF;
END$$

DELIMITER ;

-- 대상 테이블 목록을 하드코딩하지 않는다: 현재 DB 에서 utf8mb4_0900_ai_ci 가 아닌 테이블/컬럼을 가진 BASE TABLE 을 전부 변환한다.
-- (레거시 퀘스트 테이블 등이 이미 삭제됐어도 무관 — 없는 테이블은 목록에 나오지 않는다.)
DROP PROCEDURE IF EXISTS gf_convert_all;

DELIMITER $$

CREATE PROCEDURE gf_convert_all()
BEGIN
    DECLARE v_done INT DEFAULT 0;
    DECLARE v_tbl VARCHAR(64);
    DECLARE cur CURSOR FOR
        SELECT t.table_name FROM information_schema.tables t
         WHERE t.table_schema = DATABASE() AND t.table_type = 'BASE TABLE'
           AND (t.table_collation <> 'utf8mb4_0900_ai_ci'
                OR EXISTS (SELECT 1 FROM information_schema.columns c
                            WHERE c.table_schema = t.table_schema AND c.table_name = t.table_name
                              AND c.collation_name IS NOT NULL AND c.collation_name <> 'utf8mb4_0900_ai_ci'))
         ORDER BY t.table_name;
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done = 1;
    OPEN cur;
    read_loop: LOOP
        FETCH cur INTO v_tbl;
        IF v_done = 1 THEN LEAVE read_loop; END IF;
        CALL gf_convert_collation(v_tbl);
    END LOOP;
    CLOSE cur;
    SELECT 'gf_convert_all finished' AS result;
END$$

DELIMITER ;

-- PREFLIGHT 2 의 (a)(b) 결과가 모두 0행임을 확인한 뒤에만 아래를 실행한다 (스크립트가 자동으로 막지는 않는다 —
-- 위반 행이 있으면 이 아래 CALL 들을 실행하지 말고 중단할 것).
CALL gf_convert_all();

-- 데이터베이스 기본 콜레이션도 통일한다 (새로 생기는 테이블/컬럼이 다시 unicode_ci 가 되지 않게. 기존 테이블은 건드리지 않음).
-- ALTER DATABASE 는 PREPARE 로 실행할 수 없어서 (DB 이름 생략 = 현재 DB) 프로시저 안에서 직접 쓴다.
DROP PROCEDURE IF EXISTS gf_db_default_collation;
DELIMITER $$
CREATE PROCEDURE gf_db_default_collation()
BEGIN
    IF (SELECT default_collation_name FROM information_schema.schemata WHERE schema_name = DATABASE()) = 'utf8mb4_0900_ai_ci' THEN
        SELECT 'database default already 0900_ai_ci, skip' AS result;
    ELSE
        ALTER DATABASE CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
        SELECT 'database default -> utf8mb4_0900_ai_ci' AS result;
    END IF;
END$$
DELIMITER ;
CALL gf_db_default_collation();
DROP PROCEDURE IF EXISTS gf_db_default_collation;

DROP PROCEDURE IF EXISTS gf_convert_all;
DROP PROCEDURE IF EXISTS gf_convert_collation;

-- ============================================================================
-- POSTCHECK: unicode_ci 컬럼이 0개여야 한다 (0행)
-- ============================================================================
SELECT table_name, column_name, collation_name FROM information_schema.columns
 WHERE table_schema = DATABASE() AND collation_name = 'utf8mb4_unicode_ci';
SELECT table_name, table_collation FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_collation <> 'utf8mb4_0900_ai_ci';
