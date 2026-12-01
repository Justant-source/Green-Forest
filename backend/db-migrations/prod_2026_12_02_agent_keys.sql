-- =====================================================================================
-- AI 에이전트 관리자 접근: agent_api_keys 테이블 + 에이전트 계정(pickle-agent) 생성
-- 2026-12-02 작성
--
-- 실행 전 조건: backend 정지 후 실행 → 새 이미지 기동 (ddl-auto=validate 가 agent_api_keys 를 요구).
-- 키 자체는 DB 에 해시만 저장된다(평문 미저장). 에이전트 계정은 로그인 불가 비밀번호로 생성된다.
--
-- 실행 예시:
--   docker exec -i greenforest-mysql-prod sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" $MYSQL_DATABASE' < backend/db-migrations/prod_2026_12_02_agent_keys.sql
--
-- 롤백: prod_2026_12_02_agent_keys_ROLLBACK.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS agent_api_keys (
  id BIGINT NOT NULL AUTO_INCREMENT,
  name VARCHAR(100) NOT NULL,
  key_prefix VARCHAR(12) NOT NULL,
  key_hash CHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  created_at DATETIME(6) NOT NULL,
  last_used_at DATETIME(6) NULL,
  expires_at DATETIME(6) NULL,
  revoked_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_agent_keys_hash (key_hash),
  KEY idx_agent_keys_user (user_id),
  CONSTRAINT fk_agent_keys_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 에이전트 계정: role=ADMIN, 비밀번호는 bcrypt 형식이지만 어떤 입력과도 일치하지 않는 더미 값.
-- 이미 있으면 건너뛴다 (email / nickname 은 unique).
INSERT INTO users (email, password, nickname, name, role, plant_locked, total_drops, earned_drops, exp_multiplier, created_at)
SELECT 'pickle-agent',
       CONCAT('$2a$10$', REPEAT('x', 53)),
       'pickle-agent',
       'pickle-agent',
       'ADMIN',
       0,
       0,
       0,
       1.00,
       UTC_TIMESTAMP(6)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM users WHERE email = 'pickle-agent' OR nickname = 'pickle-agent');

-- 확인
SELECT id, email, nickname, role FROM users WHERE email = 'pickle-agent';
SELECT COUNT(*) AS agent_api_keys_rows FROM agent_api_keys;
