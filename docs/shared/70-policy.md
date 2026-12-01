---
title: L7 Policy — 전역 규칙 · 사고 이력
last_updated: 2026-12-01
---

# shared/70-policy — 배포 · 환경 구분 · 보안 사고

> **이 파일이 배포 순서의 전역 권위본이다.** backend/70-policy · frontend/70-policy는 세부만 적는다.
> 산문 규칙에 대응하는 **코드 게이트는 0개.** pre-commit은 문서 린트만 돌린다.

---

## §1. 배포 순서 (README 규칙 0–5)

| 규칙 | 내용 |
|---|---|
| 0 | 기본 스코프는 **dev**. "바꿔줘"만 있으면 prod를 건드리지 않는다. prod는 "prod / 운영 / 실서버" 명시 시에만. |
| 1 | 사용자 트래픽에 영향 있는 배포는 **dev → 검증 → prod**. |
| 2 | dev와 prod를 **동시에** `up --build` 하지 않는다. |
| 3 | prod 직전 "dev 테스트 끝났습니까?" 확답. |
| 4 | dev 실패·미완료면 동일 변경을 prod에 넣지 않는다. |
| 5 | 예외(긴급 롤백, prod DB 긴급)는 **명시 지시**만. |

```bash
docker compose -p green-forest-dev -f docker-compose.dev.yml --env-file .env.dev up -d --build <svc>
# 수동 검증 https://dev.green-office.uk
# 사용자 확답 후
docker compose -p green-forest-prod -f docker-compose.prod.yml --env-file .env.prod up -d --build <svc>
```

**코드 게이트 없음.**

---

## §2. Docker 조작 (사고 2026-04-21)

- `xargs docker stop` / 광범위 `docker ps | xargs` **금지.** 컨테이너 이름을 명시한다. 예: `docker stop greenforest-backend-dev`.
- 프로젝트명 분리: `-p green-forest-dev` / `-p green-forest-prod`. 공통 `latest` 태그 공유 금지.
- `stop/rm/restart` 전 `docker ps --filter name=...` 로 대상만 나열하고 사용자 확인. prod가 섞이면 중단.
- prod 에러는 파일 로그. `docker logs`에 배너만 있으면 `green-forest-prod_logs_prod` 볼륨을 본다.

**코드 게이트 없음.**

---

## §3. Prod DB 마이그레이션 (사고 2026-04-27)

- `ENUM(...)` / `DATETIME(6)` — `docs/backend/40-data.md` §5.
- Flyway 런타임 없음. 수작업 SQL.
- **코드 게이트 없음.** Hibernate validate 실패 = 재시작 루프.

---

## §4. 실 사용자 계정 (사고 2026-04-22)

- prod 실사용자 비밀번호를 테스트로 바꾸지 않는다. BCrypt는 원복 불가.
- 인증 테스트는 `gm` / `admin`만.
- 바꿨다면 변경 전 해시를 메모하고 즉시 원복. 못 하면 즉시 보고.

**코드 게이트 없음.**

---

## §5. 환경 이름

`dev` / `prod`만. `local` 금지. `application-prd.properties`는 2026-12-01 삭제됨.

볼륨 `name:` 변경 금지 (`docs/env/20-containers.md` §3).

---

## §6. Frontend URL (사고 2026-04-21)

`NEXT_PUBLIC_API_BASE_URL`은 Cloudflare 도메인만. IP·내부 포트 금지. 세부: `docs/frontend/70-policy.md`.

---

## §7. 사고·교훈 2026-11-30 시간의 방 이벤트

- **봇 사용은 사후에 nginx 로그로만 탐지.** 이벤트 중 실시간 탐지·기록 수단이 없었고, 유일한 포렌식 자료인 nginx prod 접근 로그는 컨테이너 stdout(json-file)뿐이라 컨테이너 재생성 시 사라진다. 조치: compose 로그 로테이션(nginx 50m×10, 그 외 20m×5) 추가. nginx 로그 bind-mount 는 제안 상태(미적용). Cloudflare Tunnel 뒤라 `$remote_addr` 는 터널 IP — 실제 클라이언트는 `CF-Connecting-IP`/`X-Forwarded-For` 헤더.
- **prod 에 WebSocket URL 이 설정된 적이 없어 점령전이 폴링으로 동작했다.** 배포 체크리스트에 실시간 경로 확인을 넣는다 (`docs/backend/60-runtime.md`, `docs/frontend/70-policy.md`).
- **봇 토큰 기본값이 prod 에서 통했다.** 코드는 2026-12-01 수정(`bot.token` 이 비어 있으면 `/api/bot/**` 거부). **prod 는 배포 전/동시에 실제 `BOT_TOKEN` 환경변수(`.env.prod`)를 설정해야 한다** — 미설정이면 봇 엔드포인트는 닫힌 채로 유지된다. 값은 문서·저장소에 쓰지 않는다.
- 같은 날 백업은 같은 호스트 14일 보관뿐이었다 → `scripts/backup-prod.sh` 에 gzip 무결성/최소 크기 검사와 선택적 오프호스트 복사(`BACKUP_REMOTE_TARGET`) 추가.

---

## §8. 타임존 UTC 컷오버 (2026-12-01, prod 는 명시 지시 후에만)

정책: DB=UTC, 화면=KST (`docs/backend/40-data.md` §9). **구 백엔드와 새 백엔드는 같은 DB 에 동시에 쓰면 안 된다** (시프트 규칙이 다르다). 백엔드·프론트·백필을 한 번에 전환한다.

순서:
1. prod backend 중지 (`docker compose -p green-forest-prod -f docker-compose.prod.yml stop backend`).
2. `mysqldump` 전체 백업 + 테이블별 `MAX(id)` 기록, `gzip -t` 검증.
3. `backend/db-migrations/prod_2026_12_01_tz_utc_backfill.sql` 실행. PRE/POST assert 출력 확인. 실패하면 전체 롤백된다. 두 번째 실행은 마커로 거부된다.
4. 새 백엔드(JVM UTC, `connectionTimeZone=UTC`, compose `TZ=UTC`)와 새 프론트 동시 배포.
5. 검증: 출석 1건의 `created_at`/`checkin_at` 이 `UTC_TIMESTAMP()` 와 같고 API 가 `...Z`, `/api/plant/me` 일일 상한 집계, 이벤트 종료 시각, 시간의 방 state.
6. 문제 시: 새 백엔드 중지 후 `..._ROLLBACK.sql` 실행, 구 이미지 복귀.

dev 에서 실행·검증 완료. prod 백필 전에 prod 에서 확인할 것 (dev 에는 없는 데이터):
- `attendance_checkins.checkin_at - created_at` 월별 분포와 시(hour) 히스토그램 (스크립트 PRE assert 가 `~0` 또는 `~+9h` 외 행이 있으면 중단).
- 2026-09-08 경계 임계값(스크립트 `2026-09-08 16:00`) 부근 `winner_drawn_at`·`delivered_at`·`gacha_draws.delivered_at` 분포, 2026-08-07 `delivered_at` 일괄 행.
- `announcements.expires_at`, 2026-09-10 이후 생성된 `surveys`, `events` id 3 초과 행, `photo_exhibition_configs` 가 -18h 규칙에 맞는지.
- `categories`/`gacha_prizes` 의 `MICROSECOND=0` raw 행 (스크립트가 건드리지 않음).
- `information_schema` 에 스크립트가 모르는 시간 컬럼이 없는지 (스크립트가 SIGNAL 로 막는다).

---

## §9. 결론

배포 순서·Docker 안전·DB 타입·실계정·URL 규칙은 **전부 수동.** 문서 린트 hook은 이 규칙을 집행하지 않는다.
