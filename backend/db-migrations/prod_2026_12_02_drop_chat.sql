-- =====================================================================================
-- 대화방(쪽지) 기능 제거 — conversations / messages 테이블 DROP
-- 2026-12-01 작성 (사용자 지시: 아무도 쓰지 않는 기능, 코드·DB 완전 삭제)
--
-- 대화방 기능 제거 코드가 배포되는 backend 이미지와 함께 실행
-- (이전 이미지는 ddl validate 로 conversations 를 요구하므로 먼저 실행 금지). 백업 필수.
--
-- 순서 주의:
--   - prod_2026_12_01_tz_utc_backfill.sql (및 ROLLBACK) 은 conversations/messages 를 UPDATE 한다.
--     그 스크립트를 실행할 계획이면 반드시 그 다음에 이 파일을 실행한다 (먼저 DROP 하면 backfill 이 실패·롤백).
--   - 새 backend(대화방 코드 없음) 기동 확인 → 이 파일 실행. 새 코드는 두 테이블을 참조하지 않는다.
--
-- 실행 전 백업 예시 (prod, 호스트에서):
--   docker exec greenforest-mysql-prod sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction $MYSQL_DATABASE conversations messages' > ~/backup/prod-chat-tables-before-drop-$(date +%Y%m%d-%H%M).sql
--   (컨테이너명은 docker ps 로 확인. 백업 파일 크기·CREATE TABLE 포함 여부 확인 후 진행)
--
-- 실행 예시:
--   docker exec -i greenforest-mysql-prod sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" $MYSQL_DATABASE' < backend/db-migrations/prod_2026_12_02_drop_chat.sql
--
-- 복구: 위 백업 파일을 그대로 mysql 에 적재하면 두 테이블이 재생성된다 (단, 대화방 코드는 이미 삭제됨).
-- =====================================================================================

-- messages 가 conversations 를 FK 로 참조하므로 messages 먼저
DROP TABLE IF EXISTS messages;
DROP TABLE IF EXISTS conversations;
