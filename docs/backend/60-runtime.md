---
title: L6 Runtime — 스케줄 · WebSocket · 배포 루프
last_updated: 2026-12-01
---

# backend/60-runtime — 자동화 작업 · WebSocket · 운영

> `@Scheduled`는 **5개** (zone=`Asia/Seoul`). 계획서의 7개는 코드와 불일치.
> `/api/health` 엔드포인트는 **없다.**

---

## §1. @Scheduled 작업

`@EnableScheduling`: `backend/src/main/java/com/vgc/VgcApplication.java`  
전용 풀: `backend/src/main/java/com/vgc/config/SchedulingConfig.java` (`taskScheduler`, pool=1)

| 클래스 | cron | 목적 |
|---|---|---|
| `AttendanceScheduler` | `0 0 11 * * MON-FRI` | 평일 11:00 출석 추첨 (법정 공휴일은 건너뜀, `util/KoreanHolidays`) |
| `EventScheduler` | `0 * * * * *` | 매 분 이벤트 시작/종료 |
| `BirthdayAnnouncementScheduler` | `0 0 9 * * *` | 매일 09:00 생일 공지 |
| `WeeklyReportScheduler` | `0 5 0 * * MON` | 월요일 00:05 주간 리포트 |
| `OutboundEventCleanupScheduler` | `0 0 3 * * *` | 매일 03:00, 90일 지난 `outbound_events` 삭제 |
| `TimeRoomTerritoryScheduler` | fixedDelay 15초 | 진행 중(또는 종료 후 10분 이내) TIME_ROOM 이벤트의 점령전 보드 보장 + `TERRITORY` 점수 재계산(참여자 700~1000: 세제곱근 곡선(700+300×∛(1위 대비 점령 비율)), 1위의 12.5% 이상 점령 시 850+, 종료 전 1위 999·종료 후 확정 1000, 미점령 0). 시상 미리보기/확정 직전에도 한 번 더 호출 |

코드:

- `backend/src/main/java/com/vgc/service/AttendanceScheduler.java`
- `backend/src/main/java/com/vgc/service/EventScheduler.java`
- `backend/src/main/java/com/vgc/service/BirthdayAnnouncementScheduler.java`
- `backend/src/main/java/com/vgc/service/WeeklyReportScheduler.java`
- `backend/src/main/java/com/vgc/service/OutboundEventCleanupScheduler.java`
- `backend/src/main/java/com/vgc/service/timeroom/TimeRoomTerritoryScheduler.java`

---

## §2. WebSocket / STOMP

| 항목 | 값 |
|---|---|
| 엔드포인트 | `/ws` |
| 브로커 | `/topic` (`enableSimpleBroker`) |
| 앱 prefix | `/app` |
| `@MessageMapping` 핸들러 | 없음 (2026-12-01 대화방(쪽지) 기능 삭제. `/app` prefix 설정만 남음) |
| 사용 토픽 | `/topic/time-room/{eventId}/territory` (점령전 브로드캐스트) |

코드:

- `backend/src/main/java/com/vgc/config/WebSocketConfig.java`
- `frontend/src/lib/websocket.ts`
- `frontend/src/components/timeroom/quests/Territory.tsx`

프론트 기본 URL: `NEXT_PUBLIC_WS_URL`, 없으면 `NEXT_PUBLIC_API_BASE_URL` 에서 유도(`…/api` → `ws(s)://…/ws`). CONNECT 는 유효한 JWT 필수, 구독은 인증 세션이면 허용(2026-12-01, 대화방 토픽 검사는 기능 삭제로 제거).

---

## §3. 배포 루프 (상세 규칙은 shared/70-policy)

1. 로컬 수정
2. **dev** compose 반영 · 수동 검증 (`https://dev.green-office.uk`)
3. 사용자에게 prod 확답
4. **prod** compose 반영

### Dev hot reload

`Dockerfile.dev` + 소스 bind-mount + `bootRun` / `next dev`.

백엔드 `Dockerfile.dev` CMD 순서: `compileJava` 완료 → `bootRun` 기동, `compileJava --continuous` 는 30초 뒤 백그라운드 시작. 첫 컴파일과 `bootRun` 이 겹치면 클래스 디렉터리 재작성 중 기동해 `NoClassDefFoundError` 재시작 루프가 난다 (2026-11-30 수정).

| 변경 | 반영 |
|---|---|
| `backend/src/**` | Gradle continuous + devtools (약 2–5초) |
| `frontend/src/**`, `public/**`, Tailwind/postcss | `next dev` HMR |
| `backend/build.gradle` / `frontend/package.json` 의존성 | 해당 서비스 `--build` |
| `Dockerfile.dev` | 해당 서비스 rebuild |
| compose 볼륨 추가 | recreate |

코드만 고칠 때 `--build` 금지.

stale `.next` 캐시:

```bash
docker compose --env-file .env.dev -f docker-compose.dev.yml -p green-forest-dev stop frontend
docker compose --env-file .env.dev -f docker-compose.dev.yml -p green-forest-dev rm -f frontend
docker compose --env-file .env.dev -f docker-compose.dev.yml -p green-forest-dev up -d --no-deps frontend
```

Prod는 `bootJar` + `next build`. 소스 마운트 없음.

---

## §4. 모니터링

헬스 URL은 없다. 확인은 컨테이너 로그와 nginx 프록시.

```bash
docker logs greenforest-backend-dev
docker logs greenforest-backend-prod
docker compose -p green-forest-dev -f docker-compose.dev.yml ps
```

prod 파일 로그 볼륨 `green-forest-prod_logs_prod` → `/app/logs/` (`app.log`, `error.log`, `activity.log`).

stdout에 배너만 보이면:

```bash
docker run --rm -v green-forest-prod_logs_prod:/app/logs --entrypoint="" green-forest-prod-backend:latest sh -c "tail -100 /app/logs/error.log"
```

백업 크론: `scripts/backup-prod.sh` (서버 crontab `0 3 * * *` KST). 기본 저장 위치 `/home/justant/Data/gf-db-backups/prod/<YYYY-MM-DD>/` (2026-12-01 변경, `BACKUP_BASE_DIR` 로 override). 이전 위치 `/home/justant/backups/green-forest` 는 이력을 복사한 뒤 더 이상 쓰지 않는다(수동 삭제 대기).
