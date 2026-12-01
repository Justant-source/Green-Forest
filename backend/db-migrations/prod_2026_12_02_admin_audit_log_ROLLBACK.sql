-- =====================================================================================
-- 관리자 감사 로그 테이블 제거 (ROLLBACK) — admin_audit_log
-- 2026-12-02
--
-- 주의: 감사 로그 데이터가 모두 삭제된다. 이 스크립트 전에 mysqldump 백업을 받는다.
-- 순서: 감사 인터셉터가 들어간 새 backend 를 먼저 중지하거나 이전 이미지로 되돌린 뒤 실행한다.
--       (이전 이미지는 이 테이블을 요구하지 않는다.)
--
-- 백업 예시 (prod, 호스트에서):
--   docker exec greenforest-mysql-prod sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction $MYSQL_DATABASE admin_audit_log' > ~/backup/prod-admin-audit-log-$(date +%Y%m%d-%H%M).sql
--
-- 실행 예시:
--   docker exec -i greenforest-mysql-prod sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" $MYSQL_DATABASE' < backend/db-migrations/prod_2026_12_02_admin_audit_log_ROLLBACK.sql
-- =====================================================================================

DROP TABLE IF EXISTS admin_audit_log;
