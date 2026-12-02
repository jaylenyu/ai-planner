# 로컬 개발 환경 (Postgres + Spring + Next.js)

서버/외부 API 없이 로컬에서 UI를 확인하기 위한 절차다. 외부 연동 환경변수(OpenRouter, Naver, Toss, Turnstile, OAuth, AWS, Sentry, Redis, 메일)는
전부 비워 둔다. 아래 계정/비밀값은 로컬 전용 더미다.

요구사항: Docker, JDK 21, Node 20+, (스크린샷용) Playwright. 아래 명령은 저장소 루트에서 실행한다.

## 1. Postgres

```bash
docker run -d --name aip-local-pg -e POSTGRES_PASSWORD=local -e POSTGRES_DB=app \
  -p 127.0.0.1:54329:5432 postgres:16-alpine
```

## 2. 백엔드 (Spring, 포트 4000)

```bash
cd backend-spring
PORT=4000 \
DATABASE_URL=postgresql://postgres:local@localhost:54329/app \
JWT_SECRET=local-dev-jwt-secret-0123456789-abcdefghijklmnop \
LINK_TOKEN_SECRET=local-dev-link-secret-0123456789-abcdefghij \
TZ=UTC SCHEDULER_ENABLED=false REDIS_HOST= AWS_EC2_METADATA_DISABLED=true \
./gradlew bootRun
```

- 첫 기동에서 Flyway 가 스키마를 만든다(`Started AiPlannerApplication` 로그, `curl localhost:4000/health` 가 healthy).
- `TOSS_SECRET_KEY` 없이 결제 승인(mock)을 쓰려면 `SPRING_PROFILES_ACTIVE=dev`(또는 `test`)를 함께 준다. 프로파일이 없으면 키가 없을 때 승인을 거부한다.
- `TURNSTILE_SECRET_KEY` 미설정이면 CAPTCHA 검증이 우회된다(로그에 WARN).

## 3. 시드 데이터 (백엔드 첫 기동 후 1회)

스키마가 생긴 뒤 `contract-diff/seed.sql` 을 넣는다(사용자 12명, 일정, 구독/결제, 워크스페이스 등). `memtest/` 하네스도 같은 파일을 쓴다.

```bash
docker exec -i aip-local-pg psql -U postgres -d app -q \
  -v now="$(date -u '+%Y-%m-%d %H:%M:%S.123')" < backend-spring/contract-diff/seed.sql
```

| 용도 | 이메일 | 비밀번호 |
|---|---|---|
| 일반 사용자(일정/워크스페이스/구독 있음) | `alice@example.test` | `Passw0rd!x` |
| 일반 사용자 2 | `bob@example.test` | `Passw0rd!x` |
| 관리자 | `admin@example.test` | `Passw0rd!x` |
| 읽기 전용 관리자 | `viewer@example.test` | `Passw0rd!x` |

시드 일정 id 예: `00000000-0000-4000-8000-000000000101`(alice), `...105`(워크스페이스 공유).
직접 계정을 만들려면 bcrypt 해시를 `htpasswd -bnBC 10 "" '비밀번호' | tr -d ':\n' | sed 's/^\$2y/$2b/'` 로 만들어
`"User"`(`id, email, nickname, password` — `nickname` 은 NOT NULL)에 INSERT 한다.

## 4. 프론트엔드 (Next.js, 포트 3000)

`frontend/.env.local` 을 만든다(`.gitignore` 대상, 커밋 금지). 코드가 읽는 변수 중 필요한 것만 둔다.

```bash
cat > frontend/.env.local <<'EOF'
NEXT_PUBLIC_API_URL=http://localhost:4000
JWT_SECRET=local-dev-jwt-secret-0123456789-abcdefghijklmnop
NEXT_PUBLIC_SITE_URL=http://localhost:3000
EOF
cd frontend && npm ci && npm run dev
```

- `JWT_SECRET` 은 백엔드와 같아야 한다(`/admin` 이 admin 쿠키를 서버에서 검증).
- 비워 두는 값: `NEXT_PUBLIC_NAVER_MAP_CLIENT_ID`(지도 미표시), `NEXT_PUBLIC_TURNSTILE_SITE_KEY`, `NEXT_PUBLIC_TOSS_CLIENT_KEY`, `NEXT_PUBLIC_SENTRY_DSN`, `NEXT_PUBLIC_GA_MEASUREMENT_ID`.
- 확인: `/`, `/login`(alice 로그인), `/plan`, `/library`, `/admin/login`(admin 로그인 → `/admin/board`).

## 5. 정리

```bash
docker rm -f aip-local-pg     # Postgres(데이터 포함) 삭제
# bootRun / npm run dev 는 Ctrl-C
```

## 6. 스크린샷 캡처 (Before/After)

Playwright 는 저장소 의존성이 아니다. 저장소 밖에서 설치해 `PW_DIR` 로 가리킨다.

```bash
PW=/tmp/aip-pw; mkdir -p $PW && npm --prefix $PW init -y >/dev/null \
  && npm --prefix $PW i playwright && (cd $PW && npx playwright install chromium)
PW_DIR=$PW OUT_DIR=/tmp/aip-shots LABEL=before node frontend/scripts/capture-screens.mjs
```

- 위 1~4 가 떠 있어야 한다. 결과: `$OUT_DIR/$LABEL/<화면>-<375|768|1280>.png` 와 `report.json`(상태 코드, 최종 URL, 차단된 외부 호스트, 콘솔 에러).
- localhost 외 요청(Cloudflare Turnstile, Naver 지도, Toss, GA, Sentry)은 스크립트가 차단한다. 일부 화면만: `ONLY=plan,library`.
- 로그인은 API 로 토큰을 받아 쿠키/localStorage 에 심고, admin 은 `/admin/login` 폼으로 로그인한다.
- 기준선 이미지는 저장소에 커밋하지 않는다. dev 서버로 찍으면 좌하단에 Next dev 인디케이터가 보이므로, 전/후 비교 시 둘 다 같은 방식으로 찍는다.

## 7. 품질 점검

```bash
cd frontend && npm run lint:check && npm run typecheck && npx next build
```

Lighthouse: 설정은 `frontend/lighthouserc.json` 하나뿐이며 CI 워크플로에서는 실행하지 않는다(수동 실행용).
기본값은 모바일 에뮬레이션이고, 데스크톱은 `--collect.settings.preset=desktop` 으로 덮어쓴다.
`categories:accessibility` 임계값은 현재 0.9 이며, 리디자인 이후 단계에서 0.95 로 올릴 예정이다.

```bash
cd frontend && npx next build && npx @lhci/cli autorun
```
