---
title: L2 Containers — Compose 토폴로지
last_updated: 2026-12-01
---

# env/20-containers — Docker Compose · 포트 · 볼륨

> 볼륨 `name:` 은 compose에 고정. 바꾸면 기존 데이터가 끊긴다.
> 계획서의 `vgc_data_dev` / backend `:9090` 노출은 **코드와 불일치**. 아래가 정본.

---

## §1. 구성

<!-- last-verified: 2026-08-31 -->
<!-- code-ref: docker-compose.dev.yml, docker-compose.prod.yml, nginx/nginx.dev.conf, nginx/nginx.prod.conf -->

```mermaid
flowchart TB
  subgraph dev["project green-forest-dev"]
    nginxd[greenforest-nginx-dev :8080]
    fed[greenforest-frontend-dev]
    bed[greenforest-backend-dev :8080 internal]
    mysqld[greenforest-mysql-dev host 3308]
    nginxd --> fed
    nginxd --> bed
    bed --> mysqld
  end
  subgraph prod["project green-forest-prod"]
    nginxp[greenforest-nginx-prod :80]
    fep[greenforest-frontend-prod]
    bep[greenforest-backend-prod :9090 internal]
    mysqlp[greenforest-mysql-prod 3306 internal]
    nginxp --> fep
    nginxp --> bep
    bep --> mysqlp
  end
```

| 서비스 | 컨테이너 (dev) | 컨테이너 (prod) |
|---|---|---|
| mysql | `greenforest-mysql-dev` | `greenforest-mysql-prod` |
| backend | `greenforest-backend-dev` | `greenforest-backend-prod` |
| frontend | `greenforest-frontend-dev` | `greenforest-frontend-prod` |
| nginx | `greenforest-nginx-dev` | `greenforest-nginx-prod` |

nginx 프록시: dev `http://backend:8080`, prod `http://backend:9090` (`nginx/nginx.dev.conf`, `nginx/nginx.prod.conf`).

backend/frontend는 **호스트에 포트를 열지 않는다.** 외부는 nginx만.

시간대: backend 컨테이너는 `TZ=UTC` (dev 는 `JAVA_TOOL_OPTIONS=-Duser.timezone=UTC` 도), 이미지 ENTRYPOINT 가 `-Duser.timezone=UTC` 를 준다. 값을 바꾸면 DB 시각 해석이 어긋난다. `docs/backend/40-data.md` §9.

---

## §2. 네트워크 · DNS

| 항목 | 값 |
|---|---|
| 컨테이너 DNS | hostname `mysql` |
| 공개 dev | `https://dev.green-office.uk` |
| 공개 prod | `https://green-office.uk`, `https://www.green-office.uk` |
| 로컬 nginx (dev) | `http://localhost:8080` |
| 공용 LLM 네트워크 | backend 서비스만 external 네트워크 `againspring` 에 합류 (`networks: [default, againspring]`). 다른 서비스는 implicit default 만 사용. |

`againspring` 네트워크와 `againspring-llm` 컨테이너(`:8090`, 시간 속 덕담 AI 채점 게이트웨이)는 **다른 프로젝트 소유 공용 자원**이다. 이 레포에서 만들거나 지우지 않으며, **재시작 금지** (read-only 사용). 네트워크가 없으면 backend 기동이 실패하므로 compose 실행 전 `againspring` 존재를 확인한다.

Cloudflare Tunnel 설정 파일은 호스트 `/etc/cloudflared/` (레포 밖).

---

## §3. 볼륨 (변경 금지)

| compose 키 | docker volume name | 용도 |
|---|---|---|
| `mysql_dev_data` | `green-forest_mysql_dev_data` | dev DB |
| `uploads_dev` | `green-forest_uploads_dev` | dev 업로드 |
| `gradle_cache` | `green-forest_gradle_cache_dev` | Gradle 캐시 |
| `mysql_prod_data` | `green-forest-prod_mysql_prod_data` | prod DB |
| `uploads_prod` | `green-forest-prod_uploads_prod` | prod 업로드 |
| `logs_prod` | `green-forest-prod_logs_prod` | prod `/app/logs` |

---

## §4. 환경 파일 주입

```bash
docker compose -p green-forest-dev -f docker-compose.dev.yml --env-file .env.dev up -d
docker compose -p green-forest-prod -f docker-compose.prod.yml --env-file .env.prod up -d
```

compose가 넘기는 변수 예: `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_PASSWORD`, `CORS_ORIGINS`, `NOTIFY_API_TOKEN`, `BOT_TOKEN`(봇 API 토큰. compose `BOT_TOKEN: ${BOT_TOKEN:-}`, `.env.dev`/`.env.prod` 에 값 설정. Spring relaxed binding 으로 `bot.token` 에 매핑. 비어 있으면 `/api/bot/**` 거부 — prod 는 실제 값 필수, 값은 문서·저장소에 쓰지 않는다). dev 백엔드 전용 `TIME_ROOM_OPEN_ALL=true`(시간의 방 퀘스트 오픈 시각 제한 해제, 모든 퀘스트 즉시 오픈 — prod 미설정). 덕담 AI 채점 (dev·prod 백엔드 공통): `WISH_AI_ENABLED`(기본 `true`, `false` 면 채점 큐·스케줄러 no-op, 덕담은 PENDING 150점 유지), `LLM_GATEWAY_URL`(기본 `http://againspring-llm:8090`, 게이트웨이 `/v1/invoke`). 프론트는 `frontend/.env.dev` / prod build args `NEXT_PUBLIC_API_BASE_URL`, `NEXT_PUBLIC_IMAGE_BASE_URL`.

---

## §5. 컨테이너 로그 로테이션 (2026-12-01)

모든 서비스에 `logging: driver json-file` + `max-size`/`max-file` 지정 (`docker-compose.dev.yml`, `docker-compose.prod.yml`): nginx 50m × 10, mysql/backend/frontend 20m × 5. 로그 옵션은 **컨테이너를 재생성해야** 적용되며, 재생성하면 기존 컨테이너 로그(특히 `greenforest-nginx-prod` 접근 로그)가 사라진다 → 재생성 전에 `docker logs greenforest-nginx-prod > 보관파일` 로 덤프한다. 로그 파일은 호스트 `/var/lib/docker/containers/` 아래에 있다. nginx 접근 로그를 컨테이너 수명과 분리하려면 bind-mount 필요(제안만, 미적용).

## §6. prod DB 백업 위치 (2026-12-01)

- 스크립트: `scripts/backup-prod.sh` (호스트 crontab `0 3 * * *`, env 없이 실행 → 기본값이 실제 경로).
- 기본 `BACKUP_BASE_DIR` = `/home/justant/Data/gf-db-backups/prod` (저장소 밖, 컨테이너 볼륨 아님). 일자별 `YYYY-MM-DD/db_*.sql.gz` + `logs/`. 14일 초과 일자 폴더는 `find -mtime` 로 삭제.
- 같은 부모 `/home/justant/Data/gf-db-backups/` 에는 수작업 덤프(dev/prod 교체 전 백업 등)가 있다. 스크립트는 `prod/` 하위만 건드린다.
- 구 경로 `/home/justant/backups/green-forest` 는 이력 복사 후 미사용(삭제 대기).
