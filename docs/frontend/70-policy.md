---
title: L7 Policy — frontend 환경변수 · HMR
last_updated: 2026-12-01
---

# frontend/70-policy

---

## §1. NEXT_PUBLIC_* 주입 시점

| 환경 | 주입 | 값 변경 시 |
|---|---|---|
| dev | 런타임 (`env_file: ./frontend/.env.dev`) | 컨테이너 `restart` |
| prod | 빌드 타임 (`docker-compose.prod.yml` `args`) | `up -d --build frontend` |

```bash
docker compose --env-file .env.dev -f docker-compose.dev.yml -p green-forest-dev restart frontend
docker compose -p green-forest-prod -f docker-compose.prod.yml --env-file .env.prod up -d --build frontend
```

`frontend/.env.production`은 git 추적한다. 지우면 prod 빌드가 깨진다.

---

## §2. Cloudflare URL 필수 (IP 금지)

`NEXT_PUBLIC_API_BASE_URL`은 도메인만.

| 환경 | 값 |
|---|---|
| dev | `https://dev.green-office.uk/api` |
| prod | `https://green-office.uk/api` |

사고 2026-04-21: 서버 IP 변경 후 `.env.dev` 미갱신 → 브라우저 API 전부 실패.

WebSocket도 동일하게 공개 도메인을 쓴다. `frontend/src/lib/websocket.ts` 는 `NEXT_PUBLIC_WS_URL` 이 있으면 그것을, 없으면 `NEXT_PUBLIC_API_BASE_URL` 에서 유도한다(`https://도메인/api` → `wss://도메인/ws`). 2026-12-01 이전에는 미설정 시 `ws://localhost:8080/ws` 로 떨어져 운영에서 연결되지 않았다. nginx 는 `location /ws` (슬래시 없음) 로 프록시한다.

---

## §3. Hot reload

`frontend/src/**` 저장 → `next dev` HMR. 의존성/`Dockerfile.dev`가 아니면 `--build` 하지 않는다.

Tailwind 유틸 클래스만 사용한다 (`frontend/src/app/globals.css`, `frontend/tailwind.config.ts`). 인라인 대형 CSS 시트를 새로 만들지 않는다.

---

## §4. ESLint (2026-12-01)

- `frontend/.eslintrc.json` = `next/core-web-vitals` (Next 14 → `eslint@8`, `eslint-config-next@14.2.35`). 실행: `npm run lint` (`next lint`).
- `react/no-unescaped-entities` 는 끔(JSX 텍스트의 따옴표, 동작 영향 없음). 오류 0, 경고 32(`react-hooks/exhaustive-deps` 12, `@next/next/no-img-element` 20). `next build` 는 lint 오류에서만 실패하므로 경고는 빌드를 막지 않는다.
- 경고 일괄 수정 금지: `exhaustive-deps` 는 의존성 추가 시 무한 루프 위험이 있어 개별 검토 필요. `<img>` 는 외부 이미지 서버(`NEXT_PUBLIC_IMAGE_BASE_URL`) + `toMediaUrl` 썸네일 구조라 의도적.

---

## §5. Content-Security-Policy (Report-Only, 2026-12-01)

`frontend/next.config.js` `buildCsp()` 가 `Content-Security-Policy-Report-Only` 헤더를 낸다(차단 없음, 브라우저 콘솔 확인용). 출처는 env 에서 유도: `NEXT_PUBLIC_API_BASE_URL`(connect), `NEXT_PUBLIC_IMAGE_BASE_URL`(img/media/connect), WS 는 `NEXT_PUBLIC_WS_URL` 또는 API origin(https→wss). `next dev` 에서만 `'unsafe-eval'` 및 `ws:`/`wss:`(HMR) 추가.

| 지시어 | 값 | 근거 |
|---|---|---|
| script-src | `'self' 'unsafe-inline'` + `*.daumcdn.net` `*.daum.net` | Next 인라인 부트스트랩, 다음 우편번호 스크립트(`AddressSearchButton.tsx`) |
| style-src | `'self' 'unsafe-inline'` | 인라인 style 속성 다수 |
| img-src | `'self' data: blob:` + 이미지 origin | 업로드 이미지, 압축/미리보기 `URL.createObjectURL`, data: SVG |
| connect-src | `'self'` + API/이미지/WS origin | fetch, STOMP WebSocket |
| frame-src | youtube.com, youtube-nocookie.com, `*.daum.net`, `*.daumcdn.net` | `PostContent.tsx` 임베드, 우편번호 레이어 |
| font-src | `'self' data:` | `next/font/google` 은 빌드 시 self-host |
| 기타 | `object-src 'none'`, `base-uri/form-action 'self'`, `frame-ancestors 'self'` | |

**강제(enforce)·nonce 전환 차단 요인**
1. `script-src 'unsafe-inline'`: Next 인라인 스크립트. nonce 는 `middleware` 로 요청마다 생성하고 모든 페이지를 동적 렌더링해야 한다(정적 최적화 상실).
2. `style-src 'unsafe-inline'`: `style={{}}` 인라인 스타일 전반 → nonce/해시로 못 바꿈. 사실상 유지.
3. 다음 우편번호가 추가로 부르는 호스트 미확정 → Report-Only 로 위반을 모은 뒤 허용 목록 확정.
4. `NEXT_PUBLIC_*` 는 빌드 시 고정 → origin 이 바뀌면 재빌드 필요(prod 이미지는 build ARG).
5. 토큰이 localStorage 에 있어 XSS 시 탈취 가능 — CSP 강제로도 완전 방어 아님(범위 외, 변경 안 함).

검증: `docker exec greenforest-frontend-dev wget -qSO /dev/null http://localhost:3000/login` 응답 헤더 확인. dev nginx(`:8080`, Host `dev.green-office.uk`)도 헤더를 통과시킨다.

---

## §6. 일시(datetime) 규칙 (2026-12-01)

DB·API는 UTC, 화면은 KST. 구현은 전부 `frontend/src/lib/datetime.ts` 한 곳.

- API 응답의 모든 타임스탬프는 끝에 `Z` 가 붙은 ISO instant. 전환 기간 동안 offset 없는 문자열은 UTC 로 본다. 파싱은 `parseServerInstant` 만 쓴다. 서버 문자열에 `new Date(str)` 직접 호출 금지.
- 표시는 `formatKstDateTime` / `formatKstDate` / `formatKstTime` / `formatKstMonthDay` / `formatKstMonthDayTime` / `formatKstRelative` (모두 `Intl` + `timeZone: "Asia/Seoul"`). `toLocaleString` 등 브라우저 로컬 존 의존 표시 금지.
- 날짜 키(`checkinDate`, 주 시작/끝, 기간 키)는 KST `YYYY-MM-DD` 그대로. "오늘/이번 달"은 `todayKstDateString` / `currentKstYearMonth`.
- epoch ms 필드는 그대로. KST 시(hour)가 필요하면 `kstHourOfEpoch`.
- 요청 본문의 일시는 반드시 offset 포함. `datetime-local` 값(관리자가 입력한 KST 벽시계)은 `kstLocalInputToIso` → `YYYY-MM-DDTHH:mm:ss+09:00`. 폼 미리채움은 `isoToKstLocalInput`. naive 일시 전송 금지.
- 종료 여부 비교는 instant(`getTime()`) 끼리. 제거된 헬퍼: `parseKstWall`, `formatNaiveDateTime`, `datetimeLocalToNaive`, `naiveToDatetimeLocal`, `toDatetimeLocalKst`.
