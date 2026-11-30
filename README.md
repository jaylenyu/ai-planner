# ai-planner

자연어 일정 요청을 받아 실제 장소 후보, 이동 동선, 시간표를 생성하는 풀스택 AI 일정 플래너입니다. 백엔드는 Java 21 / Spring Boot 3, 프론트엔드는 Next.js입니다.

- 서비스: `https://date-planner.us`
- 테스트: `https://test.date-planner.us`

## 목차

- [프로젝트 개요](#프로젝트-개요)
- [브랜치 전략](#브랜치-전략)
- [기술 스택](#기술-스택)
- [저장소 구조](#저장소-구조)
- [백엔드 아키텍처](#백엔드-아키텍처)
- [프론트엔드 아키텍처](#프론트엔드-아키텍처)
- [환경 변수](#환경-변수)
- [로컬 개발](#로컬-개발)
- [품질 검증 명령](#품질-검증-명령)
- [Docker 및 배포 구조](#docker-및-배포-구조)
- [GitHub Actions](#github-actions)
- [권장 개발 흐름](#권장-개발-흐름)
- [운영 메모](#운영-메모)
- [트러블슈팅](#트러블슈팅)
- [관련 문서](#관련-문서)
- [라이선스](#라이선스)

## 프로젝트 개요

주요 기능은 다음과 같습니다.

- 자연어 입력 기반 일정 생성 (미리보기 → 저장)
- Naver/Kakao 장소 검색 통합과 동선 최적화
- 플랜 편집, 일정 항목/메모, 카테고리, 공유
- 워크스페이스(커플 플랜) 초대와 공유 플랜
- 인앱 알림, Toss 구독 결제
- 관리자 콘솔: 사용자/플랜/청구, 운영 로그·비용·Sentry·GA4·API 사용량

요청 흐름은 다음과 같습니다.

```text
브라우저
  │ HTTPS
  ▼
Nginx (TLS 종료, 도메인/경로 라우팅)
  ├─ /api/admin/*  ─▶ frontend (Next.js route handler)
  ├─ /api/*        ─▶ backend  (Spring Boot) ─▶ PostgreSQL
  │                                           ─▶ OpenRouter(LLM), Naver/Kakao 검색
  └─ /*            ─▶ frontend (Next.js)
```

일정 생성 흐름:

1. 프론트엔드가 `POST /api/plan/preview`로 자연어 요청을 보냅니다.
2. 백엔드 AI 파이프라인이 입력 해석 → 의도 추출 → 장소 검색 → 후보 선택 → 동선 정렬 → 시간표 생성을 수행하고, 결과를 draft로 반환합니다. draft는 서버 메모리에 20분간 보관됩니다.
3. 사용자가 저장하면 `POST /api/plan/save`가 draft를 개인 또는 워크스페이스 플랜으로 DB에 저장합니다.

## 브랜치 전략

```text
develop ──PR──▶ canary ──PR──▶ main
                  │               │
                  ▼               ▼
        test.date-planner.us   date-planner.us
        (프론트엔드 자동)       (프론트엔드 자동)
                              + SemVer 태그 / GitHub Release
```

- `develop`: 일상 작업 브랜치. 여기서 `canary`로 PR을 엽니다.
- `canary`: 통합/검증 브랜치. 머지되면 프론트엔드 변경분이 test 환경에 자동 배포됩니다. 백엔드는 자동 배포되지 않고 [GitHub Actions](#github-actions)의 `deploy-spring.yml`로 수동 배포합니다.
- `main`: 운영 릴리스 브랜치. test에서 검증된 변경만 `canary → main` PR로 올립니다. 머지되면 프론트엔드 변경분이 운영에 자동 배포되고 SemVer 태그/Release가 만들어집니다. 백엔드는 마찬가지로 수동 배포입니다.
- `canary`, `main`은 직접 push하지 않고 PR로만 머지합니다. 정책 전문은 [docs/release-versioning.md](./docs/release-versioning.md)를 참고하세요.

## 기술 스택

| 영역 | 기술 |
| --- | --- |
| Frontend | Next.js 16 (App Router), React 19, TypeScript, Tailwind CSS 4, TanStack Query/Table, Zustand |
| Backend | Java 21, Spring Boot 3.5 (Web, Security, OAuth2 Client, Data JPA, Validation, Mail), Gradle (Kotlin DSL), Lombok |
| Database | PostgreSQL 16, Hibernate(JPA), Flyway |
| Cache | Redis (선택, Spring Data Redis), Caffeine (인메모리) |
| 인증 | JWT(HS256, jjwt), 이메일/비밀번호(이메일 인증), Google·Kakao·Naver OAuth |
| AI | OpenRouter (`openai/gpt-4o-mini`) |
| 지도/검색 | NAVER Maps JS SDK, NAVER Local Search API, Kakao Local API |
| 결제 | Toss Payments 구독 |
| 분석/모니터링 | GA4(Analytics Data API), Sentry, AWS CloudWatch Logs/Cost Explorer |
| 보안 | Cloudflare Turnstile |
| 테스트 | JUnit 5, Spring Boot Test, Testcontainers(PostgreSQL) |
| Infra | Docker Compose, GHCR, Nginx, AWS EC2 |
| CI/CD | GitHub Actions |

## 저장소 구조

```text
ai-planner/
├── .github/
│   ├── workflows/            # CI, 배포, 릴리스 자동화
│   └── scripts/              # 스모크 테스트, prod 배포 서버 측 단계 스크립트
├── backend-spring/
│   ├── build.gradle.kts
│   ├── Dockerfile
│   ├── memtest/              # 메모리 한도별 부하/안정성 측정 도구
│   ├── MEMORY.md             # JVM/컨테이너 메모리 실측과 권고
│   ├── DEPLOY.md             # 배포 절차와 서버 확인 항목
│   └── src/
│       ├── main/java/us/dateplanner/
│       │   ├── auth/ security/        # 인증, JWT 필터, 소셜 로그인
│       │   ├── plan/ category/ workspace/ notification/
│       │   ├── payment/ apibudget/ admin/ health/
│       │   ├── ai/                    # 일정 생성 파이프라인
│       │   ├── places/                # Naver/Kakao 검색, 지오코딩
│       │   ├── shared/                # region, redis, captcha, util
│       │   ├── entity/ repository/    # JPA 엔티티, Spring Data 리포지토리
│       │   ├── user/ email/ sentry/ config/ common/
│       └── main/resources/
│           ├── application.yml
│           └── db/migration/          # Flyway SQL
├── frontend/
│   └── src/
│       ├── app/              # App Router 페이지, admin API route
│       ├── components/       # custom(공통), ui, plan, payment, notification 등
│       ├── hooks/
│       ├── lib/              # API client, 세션, 타입, 서버 유틸
│       ├── stores/           # Zustand (authStore)
│       └── proxy.ts          # 보호 경로 인증 리다이렉트
├── infra/                    # Compose 파일, Nginx 설정, 테스트 서버 초기화 스크립트
├── scripts/                  # 서버 유틸 (CloudWatch agent 설치)
├── docs/                     # 릴리스/버저닝 정책
├── .env.production.template
└── .env.test.template
```

## 백엔드 아키텍처

패키지 루트는 `us.dateplanner`이고, 도메인별 `Controller → Service → Repository` 계층으로 구성됩니다.

### 패키지

| 패키지 | 역할 |
| --- | --- |
| `auth`, `security` | 이메일 가입/인증, 로그인, refresh/logout, 소셜 로그인, 비밀번호 설정·재설정, 닉네임·계정 설정, 탈퇴. JWT 필터와 보안 설정 |
| `places` | Naver/Kakao 장소 검색, 지오코딩 |
| `ai` | 일정 생성 파이프라인 (`step/`), OpenRouter 클라이언트 (`llm/`) |
| `plan` | draft 미리보기/저장, 플랜 CRUD, 일정 항목, 메모, 공유 |
| `category` | 사용자별 카테고리 |
| `workspace` | 워크스페이스, 초대 링크, 참여 |
| `notification` | 인앱 알림 |
| `payment` | Toss 결제 준비/승인/웹훅, 구독 상태/해지/재구독 |
| `apibudget` | 일정 생성 API 일/월 사용량 제한 |
| `admin` | 관리자 API (사용자/플랜/청구/운영 지표), CloudWatch·Cost Explorer·Sentry·GA4·OpenRouter 조회 |
| `user` | 관리자 계정 seed, 만료 토큰 정리와 탈퇴 사용자 삭제 스케줄러 |
| `shared` | `region`(지역 사전, alias 학습), `redis`, `captcha`(Turnstile), `util` |
| `sentry`, `email`, `health`, `config`, `common` | Sentry 연동, 메일 발송, `/health`·`/api/version`, 설정, 공통 예외 처리 |

### 요청 처리 공통 규칙

- 모든 컨트롤러에 전역 prefix `/api`가 붙습니다. `GET /health`만 prefix가 없습니다.
- 요청 JSON에 알 수 없는 필드가 있으면 400입니다. 문자열/숫자/불리언 필드는 타입이 맞지 않으면 변환하지 않고 거부합니다.
- 에러 응답은 `{message, ...}` 형태이고, 일시(Instant)는 밀리초 정밀도의 ISO-8601(`...Z`)로 직렬화됩니다.
- 토큰 응답 필드는 snake_case(`access_token`, `refresh_token`), 나머지 JSON은 camelCase입니다.
- Hibernate는 시각을 UTC로 읽고 씁니다(DB 시각 컬럼은 시간대 없는 `TIMESTAMP`).

### 인증

- 보호 경로는 `Authorization: Bearer <access token>` 헤더의 JWT(HS256)로 인증합니다. 세션은 쓰지 않고(stateless) CSRF는 비활성입니다.
- access token 기본 만료는 `15m`(`JWT_EXPIRES_IN`)이고, 클레임은 `sub`(사용자 ID), `nickname`, `role`, `adminReadOnly`, `email`입니다. `JWT_SECRET`이 비어 있으면 기동에 실패합니다.
- refresh token은 서버가 만든 난수(40바이트 hex)이며, DB에는 SHA-256 해시만 저장합니다. 유효기간은 30일이고 한 번 쓰면 행이 삭제되며 새 access/refresh 쌍이 발급됩니다(rotation). 동시에 두 번 요청해도 삭제 건수로 한쪽만 성공합니다.
- 소셜 로그인(Google/Kakao/Naver)은 Spring OAuth2 Client가 전용 보안 필터 체인으로 처리합니다. 시작은 `GET /api/auth/{provider}`, 콜백은 `GET /api/auth/{provider}/callback`입니다.
  1. 기존 계정이면 콜백이 1회용 코드(60초 유효, 해시로 저장)를 만들어 `FRONTEND_URL/auth/callback?code=...`로 리다이렉트하고, 프론트엔드가 `POST /api/auth/oauth/exchange`로 토큰 쌍을 교환합니다.
  2. 신규 계정이면 `FRONTEND_URL/auth/oauth/complete?token=...&provider=...`로 보내 `POST /api/auth/oauth/complete`에서 가입을 마칩니다.
  3. 이미 이메일/비밀번호 계정이 있는 이메일이면 `/login?error=oauth_local_conflict`로 돌려보냅니다.
  4. 로그인 사용자의 계정 연결은 `POST /api/auth/oauth/{provider}/link-token`으로 발급한 연결 토큰(`LINK_TOKEN_SECRET`, 없으면 `JWT_SECRET`)과 `oauth_link_token` 쿠키를 사용합니다.
- 비밀번호는 bcrypt(cost 10)로 저장합니다. 정지/탈퇴 계정은 로그인과 refresh가 403입니다.
- Redis가 있으면 로그인 실패 5회 시 10분간 잠그고, Turnstile 토큰 재사용을 막습니다. 이메일 인증 코드(5분 유효, 재전송 60초 제한, 시도 5회 제한)는 Redis가 없으면 프로세스 메모리로 대체합니다.
- 관리자 API(`/api/admin/**`)는 `ADMIN` 역할만 접근할 수 있고, `adminReadOnly` 계정은 조회만 가능합니다(사용자 역할/정지 변경은 403).

### 엔드포인트

`@RestController`의 매핑 73개와 소셜 로그인 필터가 처리하는 6개(시작 3, 콜백 3)를 합쳐 총 79개입니다. 아래 경로는 모두 `/api` prefix를 포함합니다(`/health` 제외). 인증 열은 JWT 필요 여부입니다.

| 영역 | 엔드포인트 | 인증 |
| --- | --- | --- |
| Health (2) | `GET /health`, `GET /api/version` | 불필요 |
| Auth 공개 (12) | `POST /api/auth/email/{request-code,verify-code,check}`, `POST /api/auth/{register,login,refresh,logout,forgot-password,reset-password}`, `POST /api/auth/admin/login`, `POST /api/auth/oauth/{complete,exchange}` | 불필요 |
| OAuth 시작/콜백 (6) | `GET /api/auth/{google,kakao,naver}`, `GET /api/auth/{google,kakao,naver}/callback` | 불필요 |
| Auth 사용자 (11) | `GET·DELETE /api/auth/me`, `PATCH /api/auth/{password,email,nickname,settings}`, `POST /api/auth/password/{setup-request,setup-verify}`, `POST /api/auth/logout-all`, `POST /api/auth/oauth/{provider}/link-token`, `DELETE /api/auth/oauth/{provider}` | 필요 |
| Plan (14) | `POST /api/plan/{preview,save,generate}`, `GET /api/plan/list`, `GET·PATCH·DELETE /api/plan/{id}`, `POST /api/plan/{id}/share`, `POST /api/plan/{id}/items`, `PATCH·DELETE /api/plan/{id}/items/{itemId}`, `GET·POST /api/plan/{id}/memos`, `DELETE /api/plan/{id}/memos/{memoId}` | 필요 |
| Category (4) | `GET /api/category/list`, `POST /api/category`, `PATCH·DELETE /api/category/{id}` | 필요 |
| Workspace (5) | `POST /api/workspace`, `GET /api/workspace/mine`, `POST /api/workspace/{id}/invite`, `POST /api/workspace/join/{token}`, `DELETE /api/workspace/{id}` | 필요 |
| Notification (3) | `GET /api/notification/unread`, `PATCH /api/notification/read-all`, `PATCH /api/notification/{id}/read` | 필요 |
| Payment (3) | `POST /api/payment/{prepare,confirm}` (필요), `POST /api/payment/webhook` (불필요) | 혼합 |
| Subscription (3) | `GET /api/subscription/status`, `DELETE /api/subscription/cancel`, `POST /api/subscription/resubscribe` | 필요 |
| Budget (2) | `GET /api/budget/usage` (필요), `GET /api/budget/limits` (불필요) | 혼합 |
| Admin (14) | `GET /api/admin/summary`, `GET /api/admin/users[/{id}]`, `PATCH /api/admin/users/{id}/{role,suspend}`, `GET /api/admin/billing`, `GET /api/admin/plans[/list,/workspaces]`, `GET /api/admin/ops/{logs,cost,sentry,ga4,api-usage}` | ADMIN |

Auth는 공개 12 + 사용자 11 = 23개입니다. 인증 없이 열려 있는 경로는 `/health`, `/api/version`, `/api/budget/limits`, `/api/payment/webhook`, 위 Auth 공개 12개, OAuth 6개(총 22개)이고 나머지는 모두 JWT가 필요합니다.

### 데이터 모델

엔티티 15개(`entity/`)와 역할 enum `Role`입니다. 테이블/컬럼명은 대소문자를 유지하며 따옴표로 식별합니다(`"User"`, `"Plan"` 등).

- `User`: 로컬/OAuth 계정, 역할(`Role`), 알림 설정, 정지·소프트 삭제
- `RefreshToken`, `PasswordResetToken`, `OAuthLoginCode`: 세션 재발급, 비밀번호 재설정, 소셜 로그인 1회용 코드(모두 값은 해시로 저장)
- `Plan`, `PlanItem`, `PlanMemo`: 일정, 일정 항목, 메모
- `Category`: 사용자별 분류
- `Workspace`, `WorkspaceMember`, `WorkspaceInvite`: 공유 워크스페이스
- `Subscription`, `Payment`: Toss 구독 결제
- `Notification`: 인앱 알림
- `ApiUsage`: API 호출량/비용 기록

스키마는 Flyway가 관리합니다. 마이그레이션 SQL은 `backend-spring/src/main/resources/db/migration/`에 두고(`V1__baseline.sql`), Hibernate는 `ddl-auto: validate`로 엔티티와 스키마가 맞는지만 검사합니다. 앱 기동 시 Flyway가 자동으로 실행되며 별도 마이그레이션 단계는 없습니다. 이미 스키마가 있는 비어 있지 않은 DB는 `V1`로 baseline 처리하고 `V1__baseline.sql`을 건너뛰며, 빈 DB에서는 `V1`부터 적용합니다. 스키마를 바꾸려면 `V2__*.sql`처럼 버전을 올린 새 파일을 추가하세요.

### AI 일정 생성 파이프라인

`backend-spring/src/main/java/us/dateplanner/ai/step/`

```text
ParseInputStep → ExtractIntentStep → SearchPlacesStep
  → SelectCandidatesStep → OptimizeRouteStep → GenerateScheduleStep
```

| 단계 | 역할 |
| --- | --- |
| `ParseInputStep` | 입력 정제 후 LLM(OpenRouter)으로 활동, 시간대, 선호를 구조화. 지역은 지역 사전 기반 결정적 스캔을 먼저 쓰고, 실패하면 LLM이 낸 지역을 입력 문장에 실제로 있는지와 사전으로 재검증하며, 그래도 없으면 `서울`로 둡니다 |
| `ExtractIntentStep` | 지역명 정규화, 좌표 해석, 활동별 검색 intent 생성 (규칙 기반) |
| `SearchPlacesStep` | Naver/Kakao 검색 결과 병합, 이름 기준 중복 제거 |
| `SelectCandidatesStep` | 거리, 활동 적합도, 체인 패널티 등으로 후보 압축 |
| `OptimizeRouteStep` | 이동 거리(Haversine)를 줄이는 순서로 동선 정렬 |
| `GenerateScheduleStep` | 시간표, 요약, 지도 표시용 데이터 생성 |

- LLM 호출은 `ParseInputStep` 한 곳뿐입니다. 나머지 단계는 결정적 로직이라 같은 입력과 같은 검색 결과면 같은 결과를 냅니다(다양성 이력과 난수 함수는 옵션으로 주입).
- `OPENROUTER_API_KEY`가 없으면 기동은 되지만 일정 생성 첫 호출에서 오류가 납니다. 호출당 토큰 사용량으로 비용을 계산해 ApiBudget에 기록합니다.
- Naver/Kakao 키가 없으면 mock 데이터 대신 경고 로그를 남기고 빈 결과를 반환합니다. 결과가 비면 일정 생성은 400(`일정을 생성할 수 없습니다...`)으로 끝납니다.
- 외부 호출은 모두 timeout이 있습니다: OpenRouter 연결 5초/읽기 30초, Naver/Kakao 검색 3초/8초, Toss 3초/10초, Turnstile 5초/10초, Sentry·OpenRouter 사용량 조회 5초, AWS SDK 호출 10초.
- 장소 검색 캐시는 2단계입니다. L1 Caffeine(5분, 최대 500건)과 L2 Redis(장소 1시간, 지오코딩 7일)이며, 429를 받은 키는 5분간 캐시 결과를 우선 사용합니다.

### 지역 데이터와 alias 학습

- `regions/regions.json`: 법정동 기반 지역 사전입니다. 빌드 시 클래스패스 리소스로 패키징되고(`build.gradle.kts`의 `processResources`, Docker 빌드에서는 `Dockerfile`의 `COPY`), 기동 시 스트리밍으로 읽어 메모리에 올립니다(약 2.1만 레코드).
- 지역 스캔은 사전의 이름/alias를 최장 일치(trie) 방식으로 찾습니다.
- 사전에 없는 지역 토큰은 Redis에 기록하고(30일 보관), 5회 이상 나오면 alias로 승격해 Redis에 저장합니다. 기동 시 승격된 alias를 다시 읽어옵니다. Redis가 없으면 이 학습 기능은 꺼집니다.

### ApiBudget

- `POST /api/plan/generate`, `POST /api/plan/preview`에만 인터셉터가 적용됩니다.
- 일 한도(`DAILY_API_LIMIT`, 기본 500)를 넘으면 429 `{message, limit, used, resetTime}`, 월 예산(`MONTHLY_API_BUDGET`, 기본 1.5달러)을 넘으면 503 `{message, budget, used, remaining}`입니다. 통과한 응답에는 `X-API-Daily-*`, `X-API-Monthly-*` 헤더가 붙습니다.
- 집계 서비스 자체가 실패하면 요청을 막지 않습니다(fail-open). 현재 일 한도는 사용자 ID 없이 클라이언트 IP 기준으로 셉니다.
- 카운터는 인스턴스 메모리에 두고 `ApiUsage` 테이블에 기록합니다. 기동 시 이번 달 사용액을 DB에서 다시 읽고 오래된 기록을 정리합니다.

### 관리자 (admin)

- 통계: 요약 KPI, 사용자 목록/상세, 플랜·워크스페이스 목록, 구독/결제 현황
- 운영 지표(`/api/admin/ops/*`): CloudWatch Logs 조회(`logs`), Cost Explorer 비용(`cost`, 15분 캐시), Sentry 이슈(`sentry`, 5분 캐시), GA4 지표(`ga4`, 요약 5분/상세 15분 캐시), OpenRouter 기반 API 사용량(`api-usage`)
- 연동 설정(`AWS_*`, `SENTRY_*`, `GA4_*`)이 없거나 호출이 실패하면 해당 응답이 폴백 상태로 내려갑니다.
- 관리자 계정은 `SEED_ADMIN_*`, `SEED_PUBLIC_ADMIN_*` 네 값이 모두 있을 때 기동 시 `AdminSeedRunner`가 만들어 줍니다(이미 있으면 건드리지 않음). `SEED_PUBLIC_ADMIN_*` 계정은 읽기 전용 관리자입니다.

### 스케줄러

| 작업 | 시각 | 내용 |
| --- | --- | --- |
| 만료 토큰 정리 | 매일 03:30 KST (18:30 UTC) | 만료된 refresh token, 만료/사용된 비밀번호 재설정 토큰, 만료된 OAuth 로그인 코드 삭제 |
| 탈퇴 사용자 삭제 | 매일 03:00 KST (18:00 UTC) | 탈퇴 후 30일이 지난 사용자와 그 플랜·토큰을 최대 200명씩 hard delete |

- 위 두 작업은 `SCHEDULER_ENABLED=false`면 실행하지 않습니다. 같은 DB를 보는 환경이 여러 개일 때 중복 실행을 막는 용도입니다.
- ApiBudget은 별도로 자정(서버 로컬 시간)에 일 카운터를 비우고, 1분마다 월이 바뀌었는지 확인해 월 사용액을 초기화합니다. 이 두 작업은 `SCHEDULER_ENABLED`와 무관합니다.

### Sentry

- `SENTRY_DSN`이 비어 있으면 비활성입니다. 켜지면 컨트롤러 예외를 `path`, `method`와 함께 보고하고, 전송 전에 `SentryEventSanitizer`가 이벤트를 정리합니다.
- `ChunkLoadError`, `ResizeObserver` 오류는 무시합니다. 환경 이름은 `SENTRY_ENVIRONMENT`입니다.

## 프론트엔드 아키텍처

### 라우팅

| 경로 | 설명 |
| --- | --- |
| `/` | 서비스 소개 |
| `/plan` | 일정 생성 |
| `/plans/[id]`, `/library`, `/library/plans/[id]` | 저장된 일정 |
| `/workspace`, `/workspace/plans/[id]`, `/workspace/settings`, `/workspace/join/[token]` | 워크스페이스, 공유 플랜, 초대 수락 |
| `/dashboard`, `/mypage`, `/settings` | 사용자 홈, 계정 설정 |
| `/subscribe`, `/subscribe/{success,fail}` | 구독 결제 |
| `/login`, `/register`, `/forgot-password`, `/reset-password`, `/auth/callback`, `/auth/oauth/complete` | 인증 |
| `/admin`, `/admin/{users,users/[id],plans,billing,board}`, `/admin/ops/{logs,cost,sentry,ga4,api-usage}`, `/admin/login` | 관리자 콘솔 |
| `/privacy`, `/terms` | 정책 |

- 존재하지 않는 경로는 `app/not-found.tsx`에서 `/`로 리다이렉트합니다.
- `src/proxy.ts`가 보호 경로(`/plan`, `/library`, `/workspace`, `/admin` 등)의 인증 여부를 확인해 로그인 화면으로 보냅니다.

### 클라이언트 구조

- `lib/api.ts`: API client. 브라우저에서는 같은 origin의 `/api`로 호출하고(Nginx가 백엔드로 라우팅), 서버 사이드에서는 `NEXT_PUBLIC_API_URL` 기준 절대 경로를 씁니다. access token을 첨부하고 `401`이면 `refresh_token`으로 갱신해 한 번 재시도합니다.
- `stores/authStore.ts`, `hooks/useAuth.ts`: 클라이언트 인증 상태
- `components/providers/QueryProvider.tsx`: TanStack Query client
- `app/api/admin/*`: 관리자 세션 쿠키와 백엔드 프록시를 처리하는 Next.js route handler. Nginx가 `/api/admin/*`를 프론트엔드로 보냅니다.
- 서버 사이드 요청은 Nginx를 거치지 않고 `BACKEND_URL`로 백엔드를 직접 호출합니다.

## 환경 변수

배포 기준 예시는 `.env.production.template`, 테스트 기준 예시는 `.env.test.template`에 있습니다. 백엔드는 `backend-spring/src/main/resources/application.yml`의 `${KEY:기본값}` 형태로 환경변수를 읽으며, 기본값이 있는 항목은 선택입니다.

### Backend

| 변수 | 필수 | 설명 |
| --- | --- | --- |
| `DATABASE_URL` | 필수 | PostgreSQL 연결 문자열. `postgresql://user:pass@host:port/db` 형식이면 기동 시 JDBC로 변환하고, `jdbc:`로 시작하면 그대로 씁니다 |
| `JWT_SECRET` | 필수 | JWT 서명 키. 비어 있으면 기동 실패 |
| `PORT` | 선택 | API 포트. 기본 `4000` |
| `DB_POOL_SIZE` | 선택 | DB 커넥션 풀 크기. 기본 `5` |
| `JWT_EXPIRES_IN` | 선택 | access token 만료. 기본 `15m` (`ms`/`s`/`m`/`h`/`d` 단위) |
| `REFRESH_TOKEN_EXPIRES_DAYS` | 선택 | 설정값으로 읽지만 현재 코드에서 사용하지 않습니다. refresh token 만료는 30일로 고정 |
| `LINK_TOKEN_SECRET` | 선택 | OAuth 계정 연결 토큰 키. 없으면 `JWT_SECRET` 사용 |
| `APP_URL` | 선택 | 서비스 기준 URL. 기본 `http://localhost:3000` |
| `FRONTEND_URL` | 선택 | 프론트엔드 URL. OAuth 리다이렉트 기준. 기본 `http://localhost:3000` |
| `CORS_ORIGIN` | 선택 | 허용 origin. 쉼표로 여러 개 지정. 기본 `http://localhost:3000` |
| `OPENROUTER_API_KEY` | 일정 생성 시 필수 | LLM 호출 키. 없으면 일정 생성이 실패 |
| `DAILY_API_LIMIT`, `MONTHLY_API_BUDGET` | 선택 | 일정 생성 API 일 한도(기본 `500`), 월 예산(달러, 기본 `1.5`) |
| `NAVER_SEARCH_CLIENT_ID`, `NAVER_SEARCH_CLIENT_SECRET` | 장소 검색 시 필요 | Naver 지역 검색. 없으면 빈 결과 |
| `KAKAO_REST_API_KEY` | 장소 검색 시 필요 | Kakao 장소 검색. 없으면 빈 결과 |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`, `REDIS_TLS` | 선택 | Redis. `REDIS_HOST`가 비어 있으면 Redis 기능 전체 비활성화(포트 기본 `6379`, TLS 기본 `false`) |
| `TURNSTILE_SECRET_KEY` | 선택 | Cloudflare Turnstile. 없으면 검증을 건너뜀 |
| `EMAIL_HOST`, `EMAIL_PORT`, `EMAIL_USER`, `EMAIL_PASS`, `EMAIL_SECURE`, `EMAIL_FROM`, `SUPPORT_EMAIL` | 선택 | 메일 발송(SMTP, 포트 기본 `587`). 인증 코드·비밀번호 재설정·초대·영수증 메일에 사용 |
| `TOSS_SECRET_KEY` | 결제 시 필요 | Toss 결제 승인 |
| `SUBSCRIPTION_MONTHLY_AMOUNT` | 선택 | 월 구독 금액(원). 기본 `3900`. 잘못된 값이면 기본값 |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_CALLBACK_URL` | 소셜 로그인 시 필요 | Google OAuth |
| `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`, `KAKAO_CALLBACK_URL` | 소셜 로그인 시 필요 | Kakao OAuth |
| `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET`, `NAVER_CALLBACK_URL` | 소셜 로그인 시 필요 | Naver OAuth |
| `SENTRY_DSN`, `SENTRY_ENVIRONMENT` | 선택 | Sentry 수집. DSN이 비어 있으면 비활성. 환경 기본값은 `development`(`NODE_ENV`가 있으면 그 값) |
| `SENTRY_ORG`, `SENTRY_PROJECT`, `SENTRY_AUTH_TOKEN` | 선택 | 관리자 Sentry 조회 |
| `AWS_REGION`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | 선택 | 관리자 운영 조회(CloudWatch, Cost Explorer). `AWS_REGION`이 없으면 비활성 |
| `CLOUDWATCH_LOG_GROUP_BACKEND`, `CLOUDWATCH_LOG_GROUP_FRONTEND` | 선택 | CloudWatch 로그 그룹. 기본 `/ai-planner/backend`, `/ai-planner/frontend` |
| `GA4_PROPERTY_ID`, `GOOGLE_APPLICATION_CREDENTIALS` | 선택 | 관리자 GA4 조회. 서비스 계정 JSON 경로 (`GA4_CLIENT_EMAIL`/`GA4_PRIVATE_KEY`로 대체 가능) |
| `SCHEDULER_ENABLED` | 선택 | `false`면 정리 스케줄러 비활성화. 기본 `true` |
| `SEED_ADMIN_EMAIL`, `SEED_ADMIN_PASSWORD`, `SEED_PUBLIC_ADMIN_EMAIL`, `SEED_PUBLIC_ADMIN_PASSWORD` | 선택 | 기동 시 관리자 계정 seed. 네 값이 모두 있어야 동작(`SEED_ADMIN_EMAIL`이 없으면 `EMAIL_USER` 사용) |
| `JAVA_OPTS` | 선택 | JVM 옵션. 컨테이너 이미지의 기본값을 통째로 덮어씀 |

### Frontend

| 변수 | 설명 |
| --- | --- |
| `NEXT_PUBLIC_API_URL` | 백엔드 API 루트. 끝의 `/api` 유무 무관 |
| `BACKEND_URL` | 서버 사이드에서 직접 호출할 백엔드 URL |
| `NEXT_PUBLIC_SITE_URL` | canonical/sitemap/robots 기준 URL |
| `NEXT_PUBLIC_NAVER_MAP_CLIENT_ID` | Naver Maps JS SDK |
| `NEXT_PUBLIC_GA_MEASUREMENT_ID` | GA4 Measurement ID |
| `NEXT_PUBLIC_TURNSTILE_SITE_KEY` | Turnstile 사이트 키 |
| `NEXT_PUBLIC_SENTRY_DSN` | Sentry DSN |
| `NEXT_PUBLIC_TOSS_CLIENT_KEY` | Toss client key |
| `NEXT_PUBLIC_ADMIN_PUBLIC_LOGIN_ENABLED` | 관리자 공개 로그인 UI 노출 |
| `ADMIN_PUBLIC_LOGIN_ENABLED`, `SEED_PUBLIC_ADMIN_EMAIL`, `SEED_PUBLIC_ADMIN_PASSWORD` | 관리자 공개 로그인 route 설정 |
| `JWT_SECRET`, `FRONTEND_URL`, `APP_URL` | 관리자 세션/서버 route |

주의:

- `NAVER_SEARCH_*`(검색 API)와 `NAVER_CLIENT_*`(OAuth)는 서로 다른 키입니다.
- OAuth callback URL은 `{백엔드 도메인}/api/auth/{provider}/callback`입니다.
- `NEXT_PUBLIC_*`는 프론트엔드 이미지 빌드 시점에 고정됩니다. 값을 바꾸면 이미지를 다시 빌드해야 합니다.
- 배포 서버에서는 `.env`에 추가하는 것만으로는 부족합니다. Compose 파일의 `environment`(또는 `env_file`)로 컨테이너에 전달되는지 확인하세요.
- 백엔드는 `.env` 파일을 직접 읽지 않습니다. 로컬에서는 셸 환경변수나 IDE 실행 설정으로 주입하세요.

## 로컬 개발

### 요구사항

- JDK 21 (Gradle toolchain이 21을 요구합니다)
- Docker (로컬 PostgreSQL, 통합 테스트용 Testcontainers)
- Node.js 22.x, npm 10+ (프론트엔드)

### 설치와 실행

```bash
# database (로컬 예시)
docker run -d --name ai-planner-db -p 5432:5432 \
  -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=aiplanner postgres:16-alpine

# backend
cd backend-spring
export DATABASE_URL=postgresql://postgres:postgres@localhost:5432/aiplanner
export JWT_SECRET=<32자 이상 임의 문자열>
export OPENROUTER_API_KEY=<키>   # 일정 생성 시 필요
./gradlew bootRun                # http://localhost:4000

# frontend
cd frontend
npm ci
npm run dev                      # http://localhost:3000
```

- 첫 기동 시 Flyway가 빈 DB에 스키마를 만듭니다.
- Redis 없이도 실행됩니다(`REDIS_HOST` 미설정). 이때 로그인 실패 잠금, 캡차 재사용 방지, 장소 검색 L2 캐시, alias 학습은 꺼집니다.
- 장소 검색을 확인하려면 `NAVER_SEARCH_*`, `KAKAO_REST_API_KEY`가 필요합니다. 프론트엔드는 `frontend/.env.local`을 사용합니다. 항목은 [환경 변수](#환경-변수)를 참고하세요.

### 데이터베이스 변경

1. 엔티티를 수정하고, `backend-spring/src/main/resources/db/migration/`에 다음 버전의 SQL(`V2__설명.sql`)을 추가합니다.
2. `./gradlew bootRun` 또는 테스트를 실행하면 Flyway가 적용하고 Hibernate가 스키마를 검증합니다.
3. 이미 적용된 마이그레이션 파일은 수정하지 않습니다.

## 품질 검증 명령

```bash
# backend
cd backend-spring
./gradlew test       # 단위/웹 계층/통합 테스트
./gradlew build      # 컴파일 + 테스트 + 실행 JAR 생성 (CI와 동일)

# frontend
cd frontend
npm run lint:check
npx tsc --noEmit
npm run build
```

- 통합 테스트(`*IT`)는 Testcontainers의 PostgreSQL을 사용하므로 Docker가 필요합니다. `TEST_DATABASE_URL`(필요 시 `TEST_DATABASE_USER`, `TEST_DATABASE_PASSWORD`)을 지정하면 외부 DB를 쓰고, Docker도 DB도 없으면 해당 테스트는 건너뜁니다.
- 외부 서비스(OpenRouter, Naver/Kakao, Toss, Turnstile, AWS, GA4, Sentry)는 테스트에서 가짜 구현이나 mock으로 대체하므로 실제 키가 필요 없습니다.
- 백엔드에 별도 포매터/린터 태스크는 설정돼 있지 않습니다. 프론트엔드의 `npm run lint`는 `eslint`를, `lint:check`는 `eslint .`를 실행합니다.

## Docker 및 배포 구조

### 이미지

- 백엔드: `backend-spring/Dockerfile`. JDK 21 이미지에서 `bootJar`로 빌드하고(테스트는 CI에서 수행하므로 `-x test`), JRE 21 alpine 런타임에서 비루트 사용자(uid 1001)로 실행합니다. 포트 4000, `HEALTHCHECK`는 `GET /health`입니다.
- 풀어낸(app.jar + lib/) 레이아웃과 AppCDS 아카이브를 사용합니다. 아카이브가 없거나 맞지 않으면 JVM이 일반 클래스 로딩으로 폴백합니다.
- 기본 `JAVA_OPTS`는 소형 인스턴스 기준입니다: `SerialGC`, `MaxRAMPercentage=45`, `-Xms32m -Xmn24m -Xss512k`, 메타스페이스/코드캐시/다이렉트 메모리 상한, `TieredStopAtLevel=1`, `ExitOnOutOfMemoryError`. 환경변수 `JAVA_OPTS`로 통째로 덮어쓸 수 있습니다.
- 프론트엔드: `frontend/Dockerfile`(Node 22 alpine). `NEXT_PUBLIC_*`를 build arg로 받습니다.
- 이미지는 GHCR(`ghcr.io/<owner>/ai-planner-{backend,frontend}`)에 올립니다.

### 런타임

단일 EC2 인스턴스에서 Docker로 운영합니다.

| 구성 | 경로/컨테이너 |
| --- | --- |
| 운영 스택 | `/srv/apps/ai-planner` (`ai-planner-backend`, `ai-planner-frontend`) |
| 테스트 스택 | `/srv/apps/ai-planner-test` (`ai-planner-backend-test`, `ai-planner-frontend-test`) |
| DB | `ai-planner-postgres` 하나를 공유하고 DB만 분리 (`aiplanner`, `aiplanner_test`) |
| Reverse proxy | `infra-nginx`. 설정 원본은 `infra/nginx-test-server-block.conf`, 서버 경로는 `/srv/infra/nginx/conf.d/` |
| TLS | Let's Encrypt (certbot) |

- 백엔드 Compose는 `infra/docker-compose.ai-planner.prod-spring.yml`(운영), `infra/docker-compose.ai-planner.test-spring.yml`(테스트)이며 `deploy-spring.yml`이 서버에 `compose.spring.yml`로 올립니다. 이미지는 `SPRING_BACKEND_IMAGE` 환경변수로 지정합니다.
- 운영 백엔드 Compose는 `mem_limit: 320m`, `mem_reservation: 256m`, healthcheck `start_period: 30s`입니다. 한도 256MB 이하에서는 부하 시험 중 OOMKilled가 발생했습니다. 근거와 실측 수치는 `backend-spring/MEMORY.md`에 있습니다.
- `infra/`의 Compose 파일에는 Redis 서비스와 `REDIS_*` 환경변수가 없습니다. 이 구성에서는 Redis 의존 기능(로그인 실패 잠금, 캡차 재사용 방지, 장소 검색 L2 캐시, alias 학습)이 꺼집니다.
- 테스트 스택은 서버 메모리 때문에 평소 정지해 두고, 필요할 때만 `deploy-spring.yml`(`target=test`) 등으로 올립니다.

## GitHub Actions

| 워크플로 | 트리거 | 역할 |
| --- | --- | --- |
| `ci-spring.yml` | PR (`backend-spring/**` 변경) | 백엔드 CI. JDK 21로 `./gradlew build`(Docker가 있는 러너에서 Testcontainers 실행) 후 Docker dry-run build. job 이름 `Spring Build & Test`, `Spring Docker Build` |
| `ci.yml` | PR (`frontend/**`, `backend-spring/**` 등 변경) | 프론트엔드 CI(`Frontend CI`): typecheck, lint, Docker dry-run build |
| `deploy-spring.yml` | 수동(`workflow_dispatch`) | 백엔드 배포(test/prod). 아래 설명 참고 |
| `auto-tag.yml` | `main`으로 PR 머지 | 라벨 기반 SemVer 태그와 GitHub Release 생성 |
| `release.yml` | `v*` 태그 push | GitHub Release 생성 (수동 태그용) |
| `auto-assign.yml` | PR 생성 | assignee가 없으면 기본 지정 |

백엔드 배포 (`deploy-spring.yml`)

- 자동 트리거가 없는 수동 워크플로입니다. 입력은 `target`(`test`|`prod`), `deploy`, `rollback`, `confirm`, `allow_compose_drift`입니다.
- `deploy=false`(기본)면 `ghcr.io/<owner>/ai-planner-backend:spring-<sha>` 이미지를 빌드/푸시까지만 합니다.
- `target=test`, `deploy=true`: test 서버의 백엔드 컨테이너를 `infra/docker-compose.ai-planner.test-spring.yml`로 교체하고 스모크 테스트(`.github/scripts/smoke-plan-generate.sh`)를 실행합니다. 중간에 실패하면 자동 복구합니다.
- `target=prod`, `deploy=true`: 운영 백엔드를 `infra/docker-compose.ai-planner.prod-spring.yml`로 교체합니다. 사전 점검, DB 백업, 롤백용 이전 이미지 보존, 읽기 전용 스모크, 실패 시 자동 롤백 단계가 있으며(서버 측 단계는 `.github/scripts/prod-cutover.sh`), `deploy=true`/`rollback=true`이면 `confirm`에 워크플로가 요구하는 확인 문구를 정확히 입력해야 합니다.
- `rollback=true`는 빌드/배포 없이 롤백만 수행합니다.
- 절차와 서버 확인 항목은 `backend-spring/DEPLOY.md`를 참고하세요.

CI와 프론트엔드 배포

- 백엔드 테스트는 `ci-spring.yml`의 `./gradlew build`에서 실행됩니다. 프론트엔드 CI(`ci.yml`)는 단위 테스트 없이 typecheck/lint/빌드만 합니다.
- `ci.yml`은 `backend-spring/**` 변경에도 실행되지만 `Frontend CI`는 `frontend/**` 변경이 없으면 검사 없이 통과합니다. `main` 보호 규칙의 필수 체크 이름은 `ci.yml`의 job 이름(`Backend CI`, `Frontend CI`)이라고 `ci-spring.yml`의 주석에 적혀 있습니다. 보호 규칙 설정 자체는 저장소 파일로 확인할 수 없습니다.
- 프론트엔드 운영 배포(`deploy.yml`): `main`에 `frontend/**` 변경이 push되면 `ghcr.io/<owner>/ai-planner-frontend`의 `:latest`/`:<sha>` 이미지를 `NEXT_PUBLIC_*` build arg와 함께 빌드/푸시하고, EC2에서 해당 이미지를 pull 해 `frontend` 서비스를 재시작한 뒤 헬스체크를 합니다.
- 프론트엔드 test 배포(`canary.yml` + `deploy-test.yml`): `canary`에 `frontend/**` 변경이 push되면 `:canary`/`:canary-<sha>` 이미지를 빌드해 test 스택에 배포합니다.
- `backend-spring/**` 변경은 `deploy.yml`/`canary.yml`의 트리거 경로에 없으므로 push로 백엔드가 자동 배포되지 않습니다.
- 배포 서버의 `.env`와 compose는 저장소 밖(서버)에 있으므로, 배포 후 env가 비었다면 서버 파일부터 확인하세요.

## 권장 개발 흐름

1. `develop`에서 작업 브랜치를 만들고 커밋은 `feat:`, `fix:`, `docs:`, `chore:` 접두사를 사용합니다.
2. 로컬에서 `./gradlew test`(백엔드), `npm run lint:check`와 `npx tsc --noEmit`(프론트엔드)을 통과시킵니다.
3. DB 스키마를 바꿨다면 Flyway `V*__*.sql`을 함께 커밋하고, PR 본문에 환경변수/스키마 영향을 적습니다.
4. `develop → canary` PR을 열고 CI가 통과하면 머지합니다. 백엔드 변경은 `deploy-spring.yml`(`target=test`)로 test 서버에 배포해 확인합니다(test 스택이 정지 상태면 먼저 올려야 합니다).
5. 안정적이면 `canary → main` PR을 열고, 머지 전에 `release:patch|minor|major` 라벨을 하나 붙입니다.
6. 머지 후 `Auto Tag Release`가 만든 태그와 GitHub Release를 확인하고, 백엔드 변경이 있으면 `deploy-spring.yml`(`target=prod`)로 운영에 배포합니다.

PR 제목/본문/코멘트는 한국어로 작성합니다.

## 운영 메모

- 컨테이너 메모리: JVM은 힙뿐 아니라 코드캐시/메타스페이스/스레드 스택이 추가로 필요합니다. 한도를 바꾸면 힙이 `MaxRAMPercentage=45`로 비례해 따라갑니다. 로컬 측정 기준 cgroup 사용량 최대는 약 271MB였고, 실제 인스턴스(t3.micro, x86_64)에서의 재측정이 필요합니다(`backend-spring/memtest/`).
- 기동 시간: 로컬에서 약 3초였지만 소형 인스턴스에서는 더 길 수 있어 healthcheck `start_period`를 30초로 둡니다.
- draft 저장소(20분)와 ApiBudget 카운터, Places L1 캐시는 인스턴스 메모리에 있습니다. 컨테이너를 재시작하면 draft는 사라지고, 백엔드를 여러 대로 늘리면 인스턴스끼리 공유되지 않습니다.
- `POST /api/payment/webhook`은 인증과 서명 검증 없이 열려 있습니다. 웹훅 본문만 믿고 상태를 바꾸는 로직을 추가할 때는 서명 검증을 먼저 넣어야 합니다.
- alias 복원은 Redis `KEYS alias:*`를 사용합니다. alias 키가 많이 늘어나면 `SCAN` 방식으로 바꿔야 합니다.
- 테스트 서버의 `.env`는 `SCHEDULER_ENABLED=false`로 정리 스케줄러를 끕니다.

## 트러블슈팅

| 증상 | 점검 포인트 |
| --- | --- |
| 백엔드가 기동하지 않음 | `JWT_SECRET` 설정 여부, `DATABASE_URL` 형식과 DB 접속, Flyway/Hibernate 스키마 검증 오류(`ddl-auto: validate`) 로그 |
| 일정 생성이 500 | `OPENROUTER_API_KEY` 설정 여부, OpenRouter 응답 지연(읽기 timeout 30초) |
| 장소 검색 결과가 비거나 부정확함 | `NAVER_SEARCH_*`, `KAKAO_REST_API_KEY`(없으면 빈 결과), 지역 사전 매칭 |
| 일정 생성이 429/503 | `DAILY_API_LIMIT`(IP 기준), `MONTHLY_API_BUDGET`, `/api/budget/usage` 응답 |
| OAuth 후 프론트로 돌아오지 않음 | `FRONTEND_URL`, `*_CALLBACK_URL`, provider 콘솔에 등록한 callback URL |
| 401 후 계속 로그인 화면으로 이동 | 토큰 저장 상태, `/api/auth/refresh` 응답(refresh token은 1회용) |
| 지도 대신 텍스트가 보임 | `NEXT_PUBLIC_NAVER_MAP_CLIENT_ID` |
| 결제 위젯이 뜨지 않음 | `NEXT_PUBLIC_TOSS_CLIENT_KEY`, `TOSS_SECRET_KEY`, `SUBSCRIPTION_MONTHLY_AMOUNT` |
| 관리자 운영 로그/비용이 비어 있음 | AWS 자격 증명, CloudWatch 로그 그룹, Cost Explorer 권한 |
| 관리자 Sentry/GA4가 비어 있음 | `SENTRY_AUTH_TOKEN`/`ORG`/`PROJECT`, `GA4_PROPERTY_ID`와 서비스 계정 파일 |
| 로그인 실패 잠금/인증 코드 동작이 이상함 | `REDIS_HOST` 설정 여부(없으면 잠금 기능 없음, 인증 코드는 메모리 저장) |
| 스케줄러가 중복 실행됨 | 테스트 환경의 `SCHEDULER_ENABLED=false` |
| 컨테이너가 OOMKilled로 재시작됨 | `mem_limit`(권고 320m), `JAVA_OPTS`, `backend-spring/MEMORY.md` |
| 배포 후 env가 반영되지 않음 | 서버 `.env`, Compose `environment`/`env_file`, 빌드 시점 `NEXT_PUBLIC_*` |

## 관련 문서

- [docs/release-versioning.md](./docs/release-versioning.md): 브랜치 역할, 릴리스 흐름, SemVer 정책
- `backend-spring/MEMORY.md`: JVM/컨테이너 메모리 실측과 `JAVA_OPTS` 권고
- `backend-spring/DEPLOY.md`: 이미지 빌드, test 서버 배포 절차, 서버 확인 항목
- `backend-spring/memtest/README.md`: 메모리 측정 도구 사용법
- `AGENTS.md`: 저장소 작업 가이드라인

## 라이선스

별도 오픈소스 라이선스를 부여하지 않은 개인 프로젝트입니다.
