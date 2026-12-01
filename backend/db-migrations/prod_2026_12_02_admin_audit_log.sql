-- =====================================================================================
-- 관리자 감사 로그 테이블 생성 — admin_audit_log
-- 2026-12-02 작성 (관리자 쓰기 요청 + AI 에이전트 요청 기록)
--
-- 새 backend 이미지와 함께 실행한다. 새 엔티티(AdminAuditLog)가 ddl-auto=validate 로 이 테이블을 요구한다.
-- 재실행 가능: CREATE TABLE IF NOT EXISTS.
-- 시각 컬럼은 UTC 벽시계 (DATETIME(6), 정책: DB=UTC, 화면=KST).
--
-- 실행 예시:
--   docker exec -i greenforest-mysql-prod sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" $MYSQL_DATABASE' < backend/db-migrations/prod_2026_12_02_admin_audit_log.sql
--
-- 되돌리기: prod_2026_12_02_admin_audit_log_ROLLBACK.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS admin_audit_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    created_at DATETIME(6) NOT NULL,
    actor_email VARCHAR(255) NULL,
    actor_type VARCHAR(10) NOT NULL,
    agent_key_id BIGINT NULL,
    agent_key_name VARCHAR(100) NULL,
    method VARCHAR(10) NOT NULL,
    path VARCHAR(500) NOT NULL,
    query VARCHAR(1000) NULL,
    status INT NOT NULL,
    duration_ms INT NOT NULL,
    ip VARCHAR(64) NULL,
    INDEX idx_admin_audit_created (created_at),
    INDEX idx_admin_audit_actor_type_created (actor_type, created_at)
) CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
