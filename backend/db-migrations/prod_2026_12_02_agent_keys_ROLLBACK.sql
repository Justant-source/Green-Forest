-- =====================================================================================
-- prod_2026_12_02_agent_keys.sql 롤백: agent_api_keys 테이블 삭제 + pickle-agent 계정 삭제
-- 2026-12-02 작성
--
-- 주의:
--   - 에이전트 키 코드가 배포된 상태에서 롤백하면 키 인증이 전부 실패한다. 코드도 함께 되돌린다.
--   - pickle-agent 계정을 다른 테이블이 참조하면(예: catalog_sync_runs.started_by) DELETE 가 FK 로 실패한다.
--     그 경우 참조 행을 먼저 정리한 뒤 실행한다. 계정 삭제 전 참조 여부 확인 권장.
-- =====================================================================================

-- 키 테이블을 먼저 삭제해야 users 행의 FK 참조가 사라진다
DROP TABLE IF EXISTS agent_api_keys;

DELETE FROM users WHERE email = 'pickle-agent' AND nickname = 'pickle-agent' AND role = 'ADMIN';

-- 확인
SELECT COUNT(*) AS remaining_agent_users FROM users WHERE email = 'pickle-agent';
