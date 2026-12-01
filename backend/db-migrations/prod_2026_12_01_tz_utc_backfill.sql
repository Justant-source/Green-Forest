-- =====================================================================================
-- tz UTC backfill (FORWARD)
-- 2026-12-01  DB 시각을 UTC 벽시계로 통일 (정책: DB=UTC, 화면=KST)
--
-- 규칙: zone-less now() 컬럼 -9h, KST 변형/관리자 입력 컬럼 -18h, 혼재 컬럼은 결정 규칙(아래 표기). date 컬럼 불변.
--
-- 실행 순서 (prod):
--   1. 백엔드(구 버전) 중지:  docker compose -p green-forest-prod -f docker-compose.prod.yml stop backend
--      !! 이 스크립트 실행 후 구(旧) 백엔드는 절대 다시 쓰기를 하면 안 된다 (구 JDBC 는 +9h/+18h 로 저장한다).
--   2. mysqldump 전체 백업 + 테이블별 MAX(id) 기록.
--   3. 이 스크립트 실행:  mysql -uroot -p vgc_db < prod_2026_12_01_tz_utc_backfill.sql   (단일 트랜잭션, 실패 시 전부 롤백)
--   4. 출력된 PRE/POST assert 결과 확인.
--   5. 새 백엔드(JVM UTC, connectionTimeZone=UTC) + 새 프론트 동시 배포.
--   롤백: prod_2026_12_01_tz_utc_backfill_ROLLBACK.sql
--
-- 1회성: system_settings 에 마커 'tz_utc_backfill_v1' 가 있으면 즉시 중단(이중 시프트 방지).
-- 새로운 시간 컬럼이 있으면 SIGNAL 로 실패한다 (information_schema 와 분류표 대조).
-- 이 스크립트는 저장 프로시저(tz_utc_backfill_v1)를 만들었다가 지운다. MySQL 8.0 / mysql 클라이언트 필요.
-- =====================================================================================

DROP PROCEDURE IF EXISTS tz_utc_backfill_v1;
DELIMITER //
CREATE PROCEDURE tz_utc_backfill_v1()
BEGIN
  DECLARE v_n INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    RESIGNAL;
  END;

  START TRANSACTION;

  -- 0) 마커 확인 (두 번째 실행 거부)
  SELECT COUNT(*) INTO v_n FROM system_settings WHERE setting_key = 'tz_utc_backfill_v1';
  IF v_n > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tz backfill already applied (marker tz_utc_backfill_v1 exists) - refusing to shift twice';
  END IF;

  -- 분류되지 않은 시간 컬럼이 있으면 즉시 실패 (prod 스키마 드리프트 방지)
  CREATE TEMPORARY TABLE tz_expected (t VARCHAR(64) NOT NULL, c VARCHAR(64) NOT NULL, PRIMARY KEY (t, c));
  INSERT INTO tz_expected (t, c) VALUES
    ('announcements','created_at'),
    ('announcements','expires_at'),
    ('attendance_checkins','checkin_at'),
    ('attendance_checkins','created_at'),
    ('attendance_checkins','delivered_at'),
    ('attendance_checkins','winner_drawn_at'),
    ('attendance_phrases','created_at'),
    ('birthday_acknowledgement','confirmed_at'),
    ('bookmarks','created_at'),
    ('catalog_sync_runs','finished_at'),
    ('catalog_sync_runs','started_at'),
    ('categories','created_at'),
    ('category_requests','created_at'),
    ('comments','created_at'),
    ('comments','updated_at'),
    ('conversations','created_at'),
    ('conversations','updated_at'),
    ('drop_transactions','created_at'),
    ('events','created_at'),
    ('events','end_at'),
    ('events','start_at'),
    ('events','updated_at'),
    ('gacha_draws','created_at'),
    ('gacha_draws','delivered_at'),
    ('gacha_pity_stacks','created_at'),
    ('gacha_pity_stacks','updated_at'),
    ('gacha_prizes','created_at'),
    ('gacha_prizes','updated_at'),
    ('growth_score_log','created_at'),
    ('messages','created_at'),
    ('notifications','created_at'),
    ('outbound_events','created_at'),
    ('parties','created_at'),
    ('parties','updated_at'),
    ('photo_bingo_cells','scored_at'),
    ('photo_bingo_cells','uploaded_at'),
    ('photo_bingo_submissions','created_at'),
    ('photo_bingo_submissions','updated_at'),
    ('photo_exhibition_configs','review_end'),
    ('photo_exhibition_configs','submission_end'),
    ('photo_exhibition_configs','submission_start'),
    ('photo_exhibition_configs','voting_end'),
    ('photo_exhibition_configs','voting_started_at'),
    ('photo_exhibition_reward_grants','created_at'),
    ('photo_exhibition_submissions','created_at'),
    ('photo_exhibition_votes','created_at'),
    ('plant_growth','last_grown_at'),
    ('plant_growth','updated_at'),
    ('post_likes','created_at'),
    ('post_tags','created_at'),
    ('posts','created_at'),
    ('quest_completion_log','created_at'),
    ('snack_catalog_items','created_at'),
    ('snack_catalog_items','last_seen_at'),
    ('snack_catalog_items','updated_at'),
    ('snack_requests','created_at'),
    ('snack_requests','purchased_at'),
    ('snack_requests','rejected_at'),
    ('snack_requests','updated_at'),
    ('supply_requests','created_at'),
    ('supply_requests','purchased_at'),
    ('supply_requests','rejected_at'),
    ('supply_requests','updated_at'),
    ('survey_deliveries','created_at'),
    ('survey_deliveries','delivered_at'),
    ('survey_options','created_at'),
    ('survey_votes','created_at'),
    ('surveys','closes_at'),
    ('surveys','created_at'),
    ('time_room_attempts','started_at'),
    ('time_room_attempts','submitted_at'),
    ('time_room_awards','delivered_at'),
    ('time_room_bests','achieved_at'),
    ('time_room_cell_holds','held_from'),
    ('time_room_cell_holds','held_to'),
    ('time_room_cells','locked_until'),
    ('time_room_cells','owned_since'),
    ('time_room_entries','entered_at'),
    ('time_room_exclusions','created_at'),
    ('time_room_exclusions','revoked_at'),
    ('time_room_quest_confirmations','confirmed_at'),
    ('time_room_rank_views','viewed_at'),
    ('time_room_wishes','ai_claimed_at'),
    ('time_room_wishes','ai_graded_at'),
    ('time_room_wishes','created_at'),
    ('time_room_wishes','read_at'),
    ('users','created_at'),
    ('users','password_changed_at'),
    ('weekly_reports','created_at');
  SELECT COUNT(*) INTO v_n FROM information_schema.columns k
    WHERE k.table_schema = DATABASE() AND (k.data_type IN ('datetime','timestamp','time') OR k.column_type LIKE '%year%')
      AND NOT EXISTS (SELECT 1 FROM tz_expected e WHERE e.t = k.table_name AND e.c = k.column_name);
  IF v_n > 0 THEN
    SELECT k.table_name AS unclassified_table, k.column_name AS unclassified_column, k.data_type
      FROM information_schema.columns k
     WHERE k.table_schema = DATABASE() AND (k.data_type IN ('datetime','timestamp','time') OR k.column_type LIKE '%year%')
       AND NOT EXISTS (SELECT 1 FROM tz_expected e WHERE e.t = k.table_name AND e.c = k.column_name);
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tz backfill forward: schema has datetime columns this script does not classify (see result set above)';
  END IF;
  SELECT COUNT(*) INTO v_n FROM tz_expected e
    WHERE NOT EXISTS (SELECT 1 FROM information_schema.columns k WHERE k.table_schema = DATABASE() AND k.table_name = e.t AND k.column_name = e.c);
  IF v_n > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tz backfill forward: a classified column does not exist in this schema (drift)';
  END IF;
  -- date 컬럼은 KST 달력일로 유지 (이 스크립트는 건드리지 않는다): checkin_date, week_start, week_end
  SELECT COUNT(*) INTO v_n FROM information_schema.columns k
    WHERE k.table_schema = DATABASE() AND k.data_type = 'date'
      AND CONCAT(k.table_name,'.',k.column_name) NOT IN ('attendance_checkins.checkin_date','weekly_reports.week_start','weekly_reports.week_end');
  IF v_n > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tz backfill forward: unexpected DATE column (decide KST-date vs UTC and extend the script)';
  END IF;

  -- 1) PRE assert: 혼재 컬럼 분류 건수 (출력 확인용)
  SELECT 'PRE attendance_checkins.checkin_at - created_at' AS what,
         SUM(ABS(TIMESTAMPDIFF(MINUTE, created_at, checkin_at)) < 60) AS same_regime_rows,
         SUM(ABS(TIMESTAMPDIFF(MINUTE, created_at, checkin_at)) BETWEEN 530 AND 550) AS plus9h_rows,
         SUM(NOT (ABS(TIMESTAMPDIFF(MINUTE, created_at, checkin_at)) < 60 OR ABS(TIMESTAMPDIFF(MINUTE, created_at, checkin_at)) BETWEEN 530 AND 550)) AS unclassifiable_rows,
         COUNT(*) AS total
    FROM attendance_checkins;
  SELECT COUNT(*) INTO v_n FROM attendance_checkins
   WHERE NOT (ABS(TIMESTAMPDIFF(MINUTE, created_at, checkin_at)) < 60 OR ABS(TIMESTAMPDIFF(MINUTE, created_at, checkin_at)) BETWEEN 530 AND 550);
  IF v_n > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'PRE assert failed: attendance_checkins rows whose checkin_at-created_at is neither ~0 nor ~+9h';
  END IF;
  SELECT 'PRE cutover threshold 2026-09-08 16:00 (stored space)' AS what,
         (SELECT COUNT(*) FROM attendance_checkins WHERE winner_drawn_at < '2026-09-08 16:00:00') AS att_winner_pre,
         (SELECT COUNT(*) FROM attendance_checkins WHERE winner_drawn_at >= '2026-09-08 16:00:00') AS att_winner_post,
         (SELECT COUNT(*) FROM attendance_checkins WHERE delivered_at < '2026-09-08 16:00:00') AS att_deliv_pre,
         (SELECT COUNT(*) FROM attendance_checkins WHERE delivered_at >= '2026-09-08 16:00:00') AS att_deliv_post,
         (SELECT COUNT(*) FROM gacha_draws WHERE delivered_at < '2026-09-08 16:00:00') AS gacha_deliv_pre,
         (SELECT COUNT(*) FROM gacha_draws WHERE delivered_at >= '2026-09-08 16:00:00') AS gacha_deliv_post,
         (SELECT COUNT(*) FROM users WHERE password_changed_at < '2026-09-08 16:00:00') AS pwchg_pre,
         (SELECT COUNT(*) FROM users WHERE password_changed_at >= '2026-09-08 16:00:00') AS pwchg_post;
  SELECT 'PRE surveys.closes_at (created_at < 2026-09-10 10:00 => -9h else -18h)' AS what,
         SUM(created_at < '2026-09-10 10:00:00') AS minus9_rows, SUM(created_at >= '2026-09-10 10:00:00') AS minus18_rows FROM surveys;
  SELECT 'PRE admin-typed (all -18h)' AS what,
         (SELECT COUNT(*) FROM events) AS events_rows, (SELECT COUNT(*) FROM photo_exhibition_configs) AS photo_cfg_rows,
         (SELECT COUNT(*) FROM announcements WHERE expires_at IS NOT NULL) AS ann_expires_rows;
  SELECT 'PRE raw-SQL rows left untouched (microsecond=0)' AS what,
         (SELECT COUNT(*) FROM categories WHERE created_at IS NOT NULL AND MICROSECOND(created_at) = 0) AS categories_rows,
         (SELECT COUNT(*) FROM gacha_prizes WHERE created_at IS NOT NULL AND MICROSECOND(created_at) = 0) AS gacha_prizes_rows;
  SELECT 'PRE events' AS what, id, status, start_at, end_at FROM events ORDER BY id;
  SELECT 'PRE now' AS what, UTC_TIMESTAMP() AS utc_now;

  -- 2) 마커 먼저 (중복 실행 시 PK 충돌로도 막힌다)
  INSERT INTO system_settings (setting_key, setting_value) VALUES ('tz_utc_backfill_v1', CONCAT('applied ', DATE_FORMAT(UTC_TIMESTAMP(), '%Y-%m-%dT%H:%i:%sZ')));

  -- 3) 시프트. 의존 컬럼(checkin_at/closes_at 은 created_at 을 읽는다)을 같은 테이블의 created_at 보다 먼저 처리한다.
  UPDATE `announcements` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `expires_at` = `expires_at` - INTERVAL 18 HOUR;
  UPDATE `attendance_checkins` SET `checkin_at` = CASE WHEN ABS(TIMESTAMPDIFF(MINUTE, created_at, checkin_at)) < 60 THEN `checkin_at` - INTERVAL 9 HOUR ELSE `checkin_at` - INTERVAL 18 HOUR END WHERE `checkin_at` IS NOT NULL;
  UPDATE `attendance_checkins` SET `delivered_at` = CASE WHEN `delivered_at` < '2026-09-08 16:00:00' THEN `delivered_at` - INTERVAL 9 HOUR ELSE `delivered_at` - INTERVAL 18 HOUR END WHERE `delivered_at` IS NOT NULL;
  UPDATE `attendance_checkins` SET `winner_drawn_at` = CASE WHEN `winner_drawn_at` < '2026-09-08 16:00:00' THEN `winner_drawn_at` - INTERVAL 9 HOUR ELSE `winner_drawn_at` - INTERVAL 18 HOUR END WHERE `winner_drawn_at` IS NOT NULL;
  UPDATE `attendance_checkins` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `attendance_phrases` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `birthday_acknowledgement` SET `confirmed_at` = `confirmed_at` - INTERVAL 9 HOUR;
  UPDATE `bookmarks` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `catalog_sync_runs` SET `finished_at` = `finished_at` - INTERVAL 18 HOUR, `started_at` = `started_at` - INTERVAL 18 HOUR;
  UPDATE `categories` SET `created_at` = `created_at` - INTERVAL 9 HOUR WHERE `created_at` IS NOT NULL AND MICROSECOND(`created_at`) <> 0;
  UPDATE `category_requests` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `comments` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `conversations` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `drop_transactions` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `events` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `end_at` = `end_at` - INTERVAL 18 HOUR, `start_at` = `start_at` - INTERVAL 18 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `gacha_draws` SET `delivered_at` = CASE WHEN `delivered_at` < '2026-09-08 16:00:00' THEN `delivered_at` - INTERVAL 9 HOUR ELSE `delivered_at` - INTERVAL 18 HOUR END WHERE `delivered_at` IS NOT NULL;
  UPDATE `gacha_draws` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `gacha_pity_stacks` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `gacha_prizes` SET `created_at` = IF(MICROSECOND(`created_at`) <> 0, `created_at` - INTERVAL 9 HOUR, `created_at`), `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `growth_score_log` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `messages` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `notifications` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `outbound_events` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `parties` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `photo_bingo_cells` SET `scored_at` = `scored_at` - INTERVAL 9 HOUR, `uploaded_at` = `uploaded_at` - INTERVAL 9 HOUR;
  UPDATE `photo_bingo_submissions` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `photo_exhibition_configs` SET `review_end` = `review_end` - INTERVAL 18 HOUR, `submission_end` = `submission_end` - INTERVAL 18 HOUR, `submission_start` = `submission_start` - INTERVAL 18 HOUR, `voting_end` = `voting_end` - INTERVAL 18 HOUR, `voting_started_at` = `voting_started_at` - INTERVAL 18 HOUR;
  UPDATE `photo_exhibition_reward_grants` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `photo_exhibition_submissions` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `photo_exhibition_votes` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `plant_growth` SET `last_grown_at` = `last_grown_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `post_likes` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `post_tags` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `posts` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `quest_completion_log` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `snack_catalog_items` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `last_seen_at` = `last_seen_at` - INTERVAL 18 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `snack_requests` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `purchased_at` = `purchased_at` - INTERVAL 9 HOUR, `rejected_at` = `rejected_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `supply_requests` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `purchased_at` = `purchased_at` - INTERVAL 9 HOUR, `rejected_at` = `rejected_at` - INTERVAL 9 HOUR, `updated_at` = `updated_at` - INTERVAL 9 HOUR;
  UPDATE `survey_deliveries` SET `created_at` = `created_at` - INTERVAL 9 HOUR, `delivered_at` = `delivered_at` - INTERVAL 9 HOUR;
  UPDATE `survey_options` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `survey_votes` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `surveys` SET `closes_at` = CASE WHEN created_at < '2026-09-10 10:00:00' THEN `closes_at` - INTERVAL 9 HOUR ELSE `closes_at` - INTERVAL 18 HOUR END WHERE `closes_at` IS NOT NULL;
  UPDATE `surveys` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `time_room_attempts` SET `started_at` = `started_at` - INTERVAL 18 HOUR, `submitted_at` = `submitted_at` - INTERVAL 18 HOUR;
  UPDATE `time_room_awards` SET `delivered_at` = `delivered_at` - INTERVAL 18 HOUR;
  UPDATE `time_room_bests` SET `achieved_at` = `achieved_at` - INTERVAL 18 HOUR;
  UPDATE `time_room_cell_holds` SET `held_from` = `held_from` - INTERVAL 18 HOUR, `held_to` = `held_to` - INTERVAL 18 HOUR;
  UPDATE `time_room_cells` SET `locked_until` = `locked_until` - INTERVAL 18 HOUR, `owned_since` = `owned_since` - INTERVAL 18 HOUR;
  UPDATE `time_room_entries` SET `entered_at` = `entered_at` - INTERVAL 18 HOUR;
  UPDATE `time_room_exclusions` SET `created_at` = `created_at` - INTERVAL 18 HOUR, `revoked_at` = `revoked_at` - INTERVAL 18 HOUR;
  UPDATE `time_room_quest_confirmations` SET `confirmed_at` = `confirmed_at` - INTERVAL 18 HOUR;
  UPDATE `time_room_rank_views` SET `viewed_at` = `viewed_at` - INTERVAL 18 HOUR;
  UPDATE `time_room_wishes` SET `ai_claimed_at` = `ai_claimed_at` - INTERVAL 18 HOUR, `ai_graded_at` = `ai_graded_at` - INTERVAL 18 HOUR, `created_at` = `created_at` - INTERVAL 18 HOUR, `read_at` = `read_at` - INTERVAL 18 HOUR;
  UPDATE `users` SET `password_changed_at` = CASE WHEN `password_changed_at` < '2026-09-08 16:00:00' THEN `password_changed_at` - INTERVAL 9 HOUR ELSE `password_changed_at` - INTERVAL 18 HOUR END WHERE `password_changed_at` IS NOT NULL;
  UPDATE `users` SET `created_at` = `created_at` - INTERVAL 9 HOUR;
  UPDATE `weekly_reports` SET `created_at` = `created_at` - INTERVAL 9 HOUR;

  -- 4) POST assert
  SELECT 'POST attendance_checkins max |checkin_at - created_at| (sec)' AS what,
         MAX(ABS(TIMESTAMPDIFF(SECOND, created_at, checkin_at))) AS max_diff_sec FROM attendance_checkins;
  SELECT COUNT(*) INTO v_n FROM attendance_checkins WHERE ABS(TIMESTAMPDIFF(SECOND, created_at, checkin_at)) > 2;
  IF v_n > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'POST assert failed: checkin_at and created_at differ by more than 2s after shift';
  END IF;
  SELECT 'POST events' AS what, id, status, start_at, end_at FROM events ORDER BY id;
  -- 마감(deadline) 계열을 제외한 모든 컬럼: MAX(col) <= UTC_TIMESTAMP() + 1일 이어야 한다 (+9h/+18h 잔재 검출)
  CREATE TEMPORARY TABLE tz_future (t VARCHAR(64), c VARCHAR(64), mx DATETIME(6));
  INSERT INTO tz_future
    SELECT 'announcements' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `announcements` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'attendance_checkins' AS t, 'checkin_at' AS c, MAX(`checkin_at`) AS mx FROM `attendance_checkins` WHERE `checkin_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'attendance_checkins' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `attendance_checkins` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'attendance_checkins' AS t, 'delivered_at' AS c, MAX(`delivered_at`) AS mx FROM `attendance_checkins` WHERE `delivered_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'attendance_checkins' AS t, 'winner_drawn_at' AS c, MAX(`winner_drawn_at`) AS mx FROM `attendance_checkins` WHERE `winner_drawn_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'attendance_phrases' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `attendance_phrases` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'birthday_acknowledgement' AS t, 'confirmed_at' AS c, MAX(`confirmed_at`) AS mx FROM `birthday_acknowledgement` WHERE `confirmed_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'bookmarks' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `bookmarks` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'catalog_sync_runs' AS t, 'finished_at' AS c, MAX(`finished_at`) AS mx FROM `catalog_sync_runs` WHERE `finished_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'catalog_sync_runs' AS t, 'started_at' AS c, MAX(`started_at`) AS mx FROM `catalog_sync_runs` WHERE `started_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'categories' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `categories` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'category_requests' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `category_requests` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'comments' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `comments` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'comments' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `comments` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'conversations' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `conversations` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'conversations' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `conversations` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'drop_transactions' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `drop_transactions` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'events' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `events` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'events' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `events` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'gacha_draws' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `gacha_draws` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'gacha_draws' AS t, 'delivered_at' AS c, MAX(`delivered_at`) AS mx FROM `gacha_draws` WHERE `delivered_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'gacha_pity_stacks' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `gacha_pity_stacks` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'gacha_pity_stacks' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `gacha_pity_stacks` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'gacha_prizes' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `gacha_prizes` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'gacha_prizes' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `gacha_prizes` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'growth_score_log' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `growth_score_log` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'messages' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `messages` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'notifications' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `notifications` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'outbound_events' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `outbound_events` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'parties' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `parties` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'parties' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `parties` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_bingo_cells' AS t, 'scored_at' AS c, MAX(`scored_at`) AS mx FROM `photo_bingo_cells` WHERE `scored_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_bingo_cells' AS t, 'uploaded_at' AS c, MAX(`uploaded_at`) AS mx FROM `photo_bingo_cells` WHERE `uploaded_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_bingo_submissions' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `photo_bingo_submissions` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_bingo_submissions' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `photo_bingo_submissions` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_exhibition_configs' AS t, 'voting_started_at' AS c, MAX(`voting_started_at`) AS mx FROM `photo_exhibition_configs` WHERE `voting_started_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_exhibition_reward_grants' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `photo_exhibition_reward_grants` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_exhibition_submissions' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `photo_exhibition_submissions` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'photo_exhibition_votes' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `photo_exhibition_votes` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'plant_growth' AS t, 'last_grown_at' AS c, MAX(`last_grown_at`) AS mx FROM `plant_growth` WHERE `last_grown_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'plant_growth' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `plant_growth` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'post_likes' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `post_likes` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'post_tags' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `post_tags` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'posts' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `posts` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'quest_completion_log' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `quest_completion_log` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'snack_catalog_items' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `snack_catalog_items` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'snack_catalog_items' AS t, 'last_seen_at' AS c, MAX(`last_seen_at`) AS mx FROM `snack_catalog_items` WHERE `last_seen_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'snack_catalog_items' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `snack_catalog_items` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'snack_requests' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `snack_requests` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'snack_requests' AS t, 'purchased_at' AS c, MAX(`purchased_at`) AS mx FROM `snack_requests` WHERE `purchased_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'snack_requests' AS t, 'rejected_at' AS c, MAX(`rejected_at`) AS mx FROM `snack_requests` WHERE `rejected_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'snack_requests' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `snack_requests` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'supply_requests' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `supply_requests` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'supply_requests' AS t, 'purchased_at' AS c, MAX(`purchased_at`) AS mx FROM `supply_requests` WHERE `purchased_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'supply_requests' AS t, 'rejected_at' AS c, MAX(`rejected_at`) AS mx FROM `supply_requests` WHERE `rejected_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'supply_requests' AS t, 'updated_at' AS c, MAX(`updated_at`) AS mx FROM `supply_requests` WHERE `updated_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'survey_deliveries' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `survey_deliveries` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'survey_deliveries' AS t, 'delivered_at' AS c, MAX(`delivered_at`) AS mx FROM `survey_deliveries` WHERE `delivered_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'survey_options' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `survey_options` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'survey_votes' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `survey_votes` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'surveys' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `surveys` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_attempts' AS t, 'started_at' AS c, MAX(`started_at`) AS mx FROM `time_room_attempts` WHERE `started_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_attempts' AS t, 'submitted_at' AS c, MAX(`submitted_at`) AS mx FROM `time_room_attempts` WHERE `submitted_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_awards' AS t, 'delivered_at' AS c, MAX(`delivered_at`) AS mx FROM `time_room_awards` WHERE `delivered_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_bests' AS t, 'achieved_at' AS c, MAX(`achieved_at`) AS mx FROM `time_room_bests` WHERE `achieved_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_cell_holds' AS t, 'held_from' AS c, MAX(`held_from`) AS mx FROM `time_room_cell_holds` WHERE `held_from` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_cell_holds' AS t, 'held_to' AS c, MAX(`held_to`) AS mx FROM `time_room_cell_holds` WHERE `held_to` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_cells' AS t, 'owned_since' AS c, MAX(`owned_since`) AS mx FROM `time_room_cells` WHERE `owned_since` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_entries' AS t, 'entered_at' AS c, MAX(`entered_at`) AS mx FROM `time_room_entries` WHERE `entered_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_exclusions' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `time_room_exclusions` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_exclusions' AS t, 'revoked_at' AS c, MAX(`revoked_at`) AS mx FROM `time_room_exclusions` WHERE `revoked_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_quest_confirmations' AS t, 'confirmed_at' AS c, MAX(`confirmed_at`) AS mx FROM `time_room_quest_confirmations` WHERE `confirmed_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_rank_views' AS t, 'viewed_at' AS c, MAX(`viewed_at`) AS mx FROM `time_room_rank_views` WHERE `viewed_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_wishes' AS t, 'ai_claimed_at' AS c, MAX(`ai_claimed_at`) AS mx FROM `time_room_wishes` WHERE `ai_claimed_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_wishes' AS t, 'ai_graded_at' AS c, MAX(`ai_graded_at`) AS mx FROM `time_room_wishes` WHERE `ai_graded_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_wishes' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `time_room_wishes` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'time_room_wishes' AS t, 'read_at' AS c, MAX(`read_at`) AS mx FROM `time_room_wishes` WHERE `read_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'users' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `users` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'users' AS t, 'password_changed_at' AS c, MAX(`password_changed_at`) AS mx FROM `users` WHERE `password_changed_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0
    UNION ALL SELECT 'weekly_reports' AS t, 'created_at' AS c, MAX(`created_at`) AS mx FROM `weekly_reports` WHERE `created_at` > UTC_TIMESTAMP() + INTERVAL 1 DAY HAVING COUNT(*) > 0;
  SELECT COUNT(*) INTO v_n FROM tz_future;
  IF v_n > 0 THEN
    SELECT 'POST FAIL: column(s) in the future' AS what, t, c, mx FROM tz_future;
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'POST assert failed: non-deadline column holds a value more than 1 day in the future';
  END IF;
  DROP TEMPORARY TABLE tz_future;
  DROP TEMPORARY TABLE tz_expected;
  COMMIT;
  SELECT 'tz backfill committed' AS result, (SELECT setting_value FROM system_settings WHERE setting_key = 'tz_utc_backfill_v1') AS marker;
END//
DELIMITER ;
CALL tz_utc_backfill_v1();
DROP PROCEDURE tz_utc_backfill_v1;
