-- 2026-12-01 레거시 퀘스트 기능 + event_participations 제거
-- 대상 테이블: votes, quest_completions, quests, event_participations (전부 0행 확인 후 실행)
-- 대상 컬럼:   posts.quest_id, drop_transactions.related_quest_id, notifications.related_quest_id (전부 NULL 확인)
-- 대상 인덱스: idx_posts_quest, idx_drop_tx_related_quest (컬럼 삭제 전에 먼저 제거)
-- 건드리지 않는 것: quest_completion_log (일일/주간 퀘스트, 라이브), survey_votes, photo_exhibition_votes,
--                   drop_transactions.reason_type ENUM 의 QUEST_COMPLETION 값 (이력 보존; 행 0건이어도 ENUM 변경은 하지 않음),
--                   notifications.type 의 QUEST_CREATED 값
-- 멱등: 모든 단계는 information_schema 가드. 두 번째 실행은 no-op. 순서: 사전확인 -> FK -> 인덱스 -> 컬럼 -> 테이블.
-- 실행: mysql --table vgc_db < 이 파일  (DELIMITER 사용 → mysql 클라이언트로 실행)
-- 주의: 백엔드 엔티티(Post.questId 등)가 제거된 이미지가 먼저 배포되어야 한다. dev(ddl-auto=update)는 필드가 남아 있으면 컬럼을 다시 만든다.
-- prod 는 ddl-auto=validate: 이 스크립트 적용 후 스키마 == 엔티티.

-- ============================================================================
-- PREFLIGHT (조회만) — 모두 0 이어야 한다. 0 이 아니면 중단하고 보고.
-- ============================================================================
SELECT 'quests' AS t, (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'quests') AS exist_tbl;
SELECT IF(COUNT(*) = 0, 'no quest_id column', CONCAT('posts.quest_id column present')) AS posts_quest_col
  FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'posts' AND column_name = 'quest_id';

DROP PROCEDURE IF EXISTS gf_lq_drop_fks;
DROP PROCEDURE IF EXISTS gf_lq_drop_index;
DROP PROCEDURE IF EXISTS gf_lq_drop_column;
DROP PROCEDURE IF EXISTS gf_lq_drop_table;
DROP PROCEDURE IF EXISTS gf_lq_preflight;

DELIMITER $$

-- 테이블이 존재하고 행이 0건이 아니면 오류로 중단 (데이터 손실 방지)
CREATE PROCEDURE gf_lq_preflight(IN p_tbl VARCHAR(64))
BEGIN
    DECLARE v_exists INT DEFAULT 0;
    DECLARE v_rows BIGINT DEFAULT 0;
    SELECT COUNT(*) INTO v_exists FROM information_schema.tables
     WHERE table_schema = DATABASE() AND table_name = p_tbl;
    IF v_exists > 0 THEN
        SET @gf_sql = CONCAT('SELECT COUNT(*) INTO @gf_rows FROM `', p_tbl, '`');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        SET v_rows = @gf_rows;
        IF v_rows > 0 THEN
            SET @gf_msg = CONCAT('ABORT: ', p_tbl, ' has ', v_rows, ' rows');
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = @gf_msg;
        END IF;
    END IF;
END$$

-- 컬럼이 존재하고 NULL 아닌 값이 있으면 오류로 중단
CREATE PROCEDURE gf_lq_drop_column(IN p_tbl VARCHAR(64), IN p_col VARCHAR(64))
BEGIN
    DECLARE v_exists INT DEFAULT 0;
    SELECT COUNT(*) INTO v_exists FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = p_tbl AND column_name = p_col;
    IF v_exists > 0 THEN
        SET @gf_sql = CONCAT('SELECT COUNT(*) INTO @gf_rows FROM `', p_tbl, '` WHERE `', p_col, '` IS NOT NULL');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
        IF @gf_rows > 0 THEN
            SET @gf_msg = CONCAT('ABORT: ', p_tbl, '.', p_col, ' has ', @gf_rows, ' non-null rows');
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = @gf_msg;
        END IF;
        SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` DROP COLUMN `', p_col, '`');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
    END IF;
END$$

-- 인덱스가 있을 때만 삭제
CREATE PROCEDURE gf_lq_drop_index(IN p_tbl VARCHAR(64), IN p_idx VARCHAR(64))
BEGIN
    DECLARE v_cnt INT DEFAULT 0;
    SELECT COUNT(*) INTO v_cnt FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = p_tbl AND index_name = p_idx;
    IF v_cnt > 0 THEN
        SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` DROP INDEX `', p_idx, '`');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
    END IF;
END$$

-- 테이블이 가진 FK 전부 삭제 (이름 무관: 해시 이름 FK 포함)
CREATE PROCEDURE gf_lq_drop_fks(IN p_tbl VARCHAR(64))
BEGIN
    DECLARE v_done INT DEFAULT 0;
    DECLARE v_fk VARCHAR(64);
    DECLARE cur CURSOR FOR
        SELECT constraint_name FROM information_schema.table_constraints
         WHERE table_schema = DATABASE() AND table_name = p_tbl AND constraint_type = 'FOREIGN KEY';
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done = 1;
    OPEN cur;
    fk_loop: LOOP
        FETCH cur INTO v_fk;
        IF v_done = 1 THEN LEAVE fk_loop; END IF;
        SET @gf_sql = CONCAT('ALTER TABLE `', p_tbl, '` DROP FOREIGN KEY `', v_fk, '`');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
    END LOOP;
    CLOSE cur;
END$$

CREATE PROCEDURE gf_lq_drop_table(IN p_tbl VARCHAR(64))
BEGIN
    DECLARE v_cnt INT DEFAULT 0;
    SELECT COUNT(*) INTO v_cnt FROM information_schema.tables
     WHERE table_schema = DATABASE() AND table_name = p_tbl;
    IF v_cnt > 0 THEN
        SET @gf_sql = CONCAT('DROP TABLE `', p_tbl, '`');
        PREPARE gf_stmt FROM @gf_sql; EXECUTE gf_stmt; DEALLOCATE PREPARE gf_stmt;
    END IF;
END$$

DELIMITER ;

-- 0. 데이터 보호 (행이 있으면 여기서 중단)
CALL gf_lq_preflight('votes');
CALL gf_lq_preflight('quest_completions');
CALL gf_lq_preflight('quests');
CALL gf_lq_preflight('event_participations');

-- 1. FK 삭제 (자식 -> 부모 순). 테이블 존재할 때만.
CALL gf_lq_drop_fks('votes');
CALL gf_lq_drop_fks('quest_completions');
CALL gf_lq_drop_fks('quests');
CALL gf_lq_drop_fks('event_participations');

-- 2. 인덱스 삭제 (컬럼 삭제 전)
CALL gf_lq_drop_index('posts', 'idx_posts_quest');
CALL gf_lq_drop_index('drop_transactions', 'idx_drop_tx_related_quest');

-- 3. 컬럼 삭제 (NULL 아닌 값이 있으면 중단)
CALL gf_lq_drop_column('posts', 'quest_id');
CALL gf_lq_drop_column('drop_transactions', 'related_quest_id');
CALL gf_lq_drop_column('notifications', 'related_quest_id');

-- 4. 테이블 삭제 (자식 -> 부모). quests.target_party_id 는 테이블과 함께 삭제됨.
CALL gf_lq_drop_table('votes');
CALL gf_lq_drop_table('quest_completions');
CALL gf_lq_drop_table('quests');
CALL gf_lq_drop_table('event_participations');

DROP PROCEDURE IF EXISTS gf_lq_drop_fks;
DROP PROCEDURE IF EXISTS gf_lq_drop_index;
DROP PROCEDURE IF EXISTS gf_lq_drop_column;
DROP PROCEDURE IF EXISTS gf_lq_drop_table;
DROP PROCEDURE IF EXISTS gf_lq_preflight;

-- ============================================================================
-- POSTCHECK (조회만) — 전부 0행이어야 함
-- ============================================================================
SELECT table_name FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name IN ('votes','quest_completions','quests','event_participations');
SELECT table_name, column_name FROM information_schema.columns
 WHERE table_schema = DATABASE() AND column_name IN ('quest_id','related_quest_id');
-- 남아 있어야 하는 것: quest_completion_log
SELECT COUNT(*) AS quest_completion_log_rows FROM quest_completion_log;
