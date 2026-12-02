# 보류한 하드닝 제안

서버의 실제 `.env` 구조를 확인할 수 없어 코드에 적용하지 않은 항목이다.

## 1. 프론트 컨테이너 환경변수 최소화

현재 prod compose 의 `frontend` 는 `env_file: .env` 로 **모든 서버 비밀**(DB 비밀번호, AWS, Toss, 이메일, OAuth, seed 등)을 받는다. 프론트 코드(`process.env` 사용 목록, 2026-12-02 기준)가 실제로 읽는 값만 `environment` 로 주입하는 안:

```yaml
frontend:
  # env_file 제거
  environment:
    NODE_ENV: production
    NODE_OPTIONS: --max-old-space-size=96
    BACKEND_URL: ${BACKEND_URL}                 # 서버측 API 호출 대상
    APP_URL: ${APP_URL}
    FRONTEND_URL: ${FRONTEND_URL}
    JWT_SECRET: ${JWT_SECRET}                   # admin BFF 쿠키 검증에 사용(아래 3번처럼 백엔드 호출로 대체 가능)
    ADMIN_PUBLIC_LOGIN_ENABLED: ${ADMIN_PUBLIC_LOGIN_ENABLED:-false}
    SEED_PUBLIC_ADMIN_EMAIL: ${SEED_PUBLIC_ADMIN_EMAIL:-}       # 공개 admin 로그인이 켜졌을 때만 필요
    SEED_PUBLIC_ADMIN_PASSWORD: ${SEED_PUBLIC_ADMIN_PASSWORD:-}
    SENTRY_DSN: ${SENTRY_DSN:-}
```

- `NEXT_PUBLIC_*` 는 빌드 때 이미지에 구워지므로 런타임 주입이 필요 없다(서버 .env 의 `NEXT_PUBLIC_*` 는 불필요).
- 제거되는 값(프론트가 읽지 않음): `DATABASE_URL`, `POSTGRES_*`, `AWS_*`, `TOSS_SECRET_KEY`, `TOSS_WEBHOOK_SECRET`, `SEED_ADMIN_*`, `EMAIL_*`, OAuth 시크릿, `OPENROUTER_API_KEY`, `TURNSTILE_SECRET_KEY`, `GA4_*`, `REDIS_*`, `NAVER_SEARCH_*`, `KAKAO_*`.
- `docker compose --env-file .env` 의 `${VAR}` 보간은 그대로 동작한다(변수 치환은 env_file 과 별개).
- 적용 전 확인: 프론트 코드에 새 `process.env.*` 가 늘었는지(`grep -rhoE 'process\.env\.[A-Z0-9_]+' frontend/src`), Sentry 설정 파일(`sentry.*.config.ts`)이 읽는 값. test compose 에서 먼저 적용해 로그인/admin/결제 화면을 확인한다.

## 2. DB 네트워크를 backend 전용으로

`postgres` 는 `app-net` 에만 있고 frontend 도 `app-net` 에 붙어 있어 프론트에서 DB 에 도달할 수 있다. `db-net`(internal) 을 만들어 postgres + backend 만 연결하고, frontend 는 `proxy-net` 과 `app-net`(backend 호출용)만 두는 안. 네트워크 이름 변경은 기존 컨테이너 재생성을 수반하므로 서버 작업 창에서 한다.

## 3. admin BFF 의 JWT_SECRET 의존 제거

프론트가 `JWT_SECRET` 으로 admin 쿠키를 검증하는 대신 백엔드의 검증 엔드포인트를 호출하게 하면 프론트 컨테이너에서 서명 키를 뺄 수 있다(프론트/백엔드 코드 변경, S1/S2/S4 범위).

## 4. 이미지 digest 고정

현재 sha 태그(`<git sha>`)로 고정한다. 더 강하게 하려면 `image: repo@sha256:...` 로 digest 를 기록하는 배포 스크립트 개선이 필요하다. postgres 베이스는 `postgres:16-alpine` 이며 Dependabot(docker-compose)이 갱신 PR 을 올린다.

## 5. prod 컨테이너 `read_only`/`cap_drop`

`test-isolation.md` 의 검증을 통과하면 prod compose 에 동일하게 적용한다(적용 전 `docker stats` 로 tmpfs 메모리 영향 확인).

## 6. 이미지 스캔

Trivy 를 CI 에 추가(`aquasecurity/trivy-action` SHA 고정)해 `HIGH,CRITICAL` 을 보고한다. 현재는 CodeQL + Dependabot 만 켜져 있다.
