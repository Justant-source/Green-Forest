---
title: L7 Policy — backend 운영 제약 (게이트 없음)
last_updated: 2026-12-01
---

# backend/70-policy — 배포·DB·환경 파일

> 전역 정본은 `docs/shared/70-policy.md`. 이 문서는 백엔드에 붙는 세부를 적는다.
> **코드/hook이 배포 순서를 강제하지 않는다.**

---

## §1. 배포 순서

shared/70-policy §1과 동일. Docker 이미지·컨테이너·`.env.prod`·nginx는 항상 dev 검증 후 prod.

---

## §2. Prod DB

- `spring.jpa.hibernate.ddl-auto=validate` — 스키마를 자동으로 바꾸지 않음.
- 새 컬럼/테이블은 수작업 SQL. 타입은 dev `SHOW CREATE TABLE` 복사.
- `@Enumerated(STRING)` → `ENUM(...)`, `LocalDateTime` → `DATETIME(6)`.
- 시각 컬럼은 UTC 벽시계. JDBC `connectionTimeZone=UTC`, JVM UTC 고정 (`40-data.md` §9). 새 코드는 `AppTime.nowUtc()` 만 사용하고 `LocalDateTime.now()` 를 쓰지 않는다. 수작업 SQL 로 시각을 넣을 때도 UTC.
- Flyway 스타터 없음. `V*.sql` 파일만 두고 자동 적용하지 않음. 상세: [40-data.md](40-data.md).

**코드 게이트 없음.** 잘못된 SQL은 prod 재시작 루프로만 드러난다 (사고 2026-04-27).

---

## §3. 환경 파일 명명

허용 이름: `dev` / `prod` 만. `local` 금지.

| 종류 | 파일 |
|---|---|
| Compose | `docker-compose.dev.yml`, `docker-compose.prod.yml` |
| Env | `.env.dev`, `.env.prod` |
| Spring | `application-dev.properties`, `application-prod.properties` |
| Profile | `SPRING_PROFILES_ACTIVE=dev` 또는 `prod` |

`application-prd.properties`는 2026-12-01 삭제됐다(미사용 + `ddl-auto=update` 위험). 프로필 이름 `prd`를 새로 쓰지 마라.

---

## §4. 물방울 잔액 하한 (2026-12-01)

`users.total_drops` 는 DB CHECK(`chk_users_total_drops_nonneg`, `>= 0`) 로 보호된다. 잔액 변경은 항상 원자적 UPDATE 이며 음수가 될 수 있는 경로는 아래 규칙을 따른다.

| 경로 | 규칙 |
|---|---|
| GM 차감 (`DropService.gmManualAward`, `POST /api/admin/drops/deduct`) | 차감량 > 현재 잔액이면 HTTP 400 `보유 물방울보다 많이 차감할 수 없어요.`, 잔액·원장 변화 없음 (`recordSpend` 조건부 UPDATE) |
| 태그 보너스 회수 (`DropService.revokeTagBonus`) | 사용자 행 잠금 후 `min(회수량, 잔액)` 만 회수, 원장에 실제 회수량(음수) 기록. 잔액 0 이면 원장 행 없음. 모자란 몫은 다음 회수 때 다시 시도된다(원장 순합이 양수로 남기 때문) |
| 관리자 거래 회수 (`AdminDropService.revoke`) | 잔액 0 이면 400. 일부만 회수 가능하면 원본 원장 행을 삭제하지 않고 금액을 `원래 - 회수량` 으로 줄여 남긴다(이미 사용한 몫). 전액 회수면 행 삭제. earned_drops 는 실제 회수량만큼 차감 |
| 관리자 거래 금액 조정 (`AdminDropService.adjust`) | 감액은 잔액 한도까지만 적용하고 원장 금액도 실제 적용량으로 저장 |
| `UserRepository.adjustDropsClamped` | total/earned 모두 0 미만 금지(최후 방어선). 원장 일치는 호출자가 잠금 + 잔액 조회로 보장 |

불변식: `SUM(drop_transactions.amount)` == `users.total_drops` 가 새 경로에서도 유지된다. 새 코드가 잔액을 줄일 때는 `deductDrops`(조건부) 또는 위 클램프 패턴을 쓰고 `addDrops` 에 음수를 넘기지 않는다.

---

## §5. 이 계층의 한계

pre-commit은 `python3 scripts/lint_docs.py`만 강제한다. 배포 순서·DB 타입·실사용자 비밀번호는 자동화하지 않는다.
