# backend 배포 / 롤백 메모

## 0. 현재 운영 상태

- prod 백엔드는 2026-11-30 부터 Spring(Java 21)으로 운영 중이다. 이 저장소에는 Spring 구현(`backend/`)만 남아 있고 NestJS 구현은 제거됐다.
- 현재 서버에 떠 있는 prod 컨테이너는 정리 PR 이전에 수동으로 올린 `ai-planner-backend:spring-<sha>` 이미지이고, 서버의 `compose.spring.yml`(백엔드 단독)로 관리돼 왔다. 이 구조로 전환한 뒤의 첫 배포 전에 2.1절 서버 준비가 필요하다.
- 이후 배포는 `main` push 시 `deploy.yml` 이 자동 수행한다(2절). 롤백은 `rollback-prod.yml`(수동, 4.2절)이다.
- 롤백에 쓰는 NestJS 이미지는 GHCR `ai-planner-backend:nestjs-rollback` 으로 보존돼 있다(4.3절). 삭제하지 않는다.
- test 스택은 서버 메모리 때문에 평소 정지해 둔다. 필요할 때만 `deploy-test.yml` 로 올리고 확인 후 내린다(5절).

저장소에 있는 파일(Dockerfile, 워크플로, `infra/*.yml`, `.github/scripts/*`)을 근거로 작성했다.
서버(`/srv/apps/ai-planner/compose.yml`, nginx, `.env`)는 저장소에 없으므로 서버에서 직접 확인한 사실만 "확인됨"으로 적는다.

## 1. 파일 구성

| 파일 | 역할 |
|---|---|
| `backend/Dockerfile` | JDK21 빌드 -> JRE21 alpine 런타임, non-root(uid 1001), 포트 4000, `HEALTHCHECK GET /health`. **빌드 컨텍스트는 저장소 루트** |
| `backend/Dockerfile.dockerignore` | 루트 컨텍스트 빌드용 ignore (BuildKit) |
| `.github/workflows/ci.yml` | PR: `Backend CI`(`./gradlew build` + Docker dry-run), `Frontend CI` |
| `.github/workflows/canary.yml` | `canary` push: `:canary`/`:canary-<sha>` 이미지 build/push만. **test 자동 배포 없음** |
| `.github/workflows/deploy-test.yml` | **수동 전용** test 스택 배포(5절) |
| `.github/workflows/deploy.yml` | `main` push: 이미지 build/push + prod 자동 배포(2절) |
| `.github/workflows/rollback-prod.yml` | **수동 전용** prod 백엔드 롤백(4절) |
| `.github/scripts/prod-deploy.sh` | prod 배포/롤백 서버 측 단계(precheck/backup/pull/free-memory/replace/verify-env/smoke/frontend/record/rollback) |
| `.github/scripts/smoke-plan-generate.sh` | 스모크. `SMOKE_MODE=readonly`(prod) / 기본 generate(test) |
| `infra/docker-compose.ai-planner.prod.yml` | prod compose(postgres + backend + frontend). 서버 `/srv/apps/ai-planner/compose.yml` 로 동기화 |
| `infra/docker-compose.ai-planner.test.yml` | test compose(backend + frontend). 서버 `/srv/apps/ai-planner-test/compose.yml` 로 동기화 |

### 이미지 빌드

```bash
docker build -f backend/Dockerfile -t ai-planner-backend .
```

- 마이그레이션은 앱 기동 시 Flyway가 수행한다. `regions.json`은 `src/main/resources/regions/`에 있어 이미지에 포함되므로 서버에서 볼륨 마운트하지 않는다.
- JVM 옵션 기본값(AppCDS, SerialGC, `MaxRAMPercentage=45` 등)은 Dockerfile 의 `JAVA_OPTS` 와 `backend/MEMORY.md` 참고. 컨테이너 환경변수 `JAVA_OPTS`로 통째로 덮어쓴다.
- 권고 compose 값: `mem_limit: 320m`, `mem_reservation: 256m`, healthcheck `start_period: 30s`.

## 2. prod 배포 (deploy.yml)

`main` 에 `backend/**`, `frontend/**`, prod compose, 이 워크플로/스크립트가 push 되면 자동 실행된다. 시크릿은 `EC2_HOST`/`EC2_USERNAME`/`EC2_SSH_KEY` 등 기존과 같다.

순서(백엔드가 바뀐 경우). 서버 측 로직은 `.github/scripts/prod-deploy.sh`, 실패 시 `[prod][<stage>] FAILED` 로 단계가 출력된다.

| 단계 | 내용 |
|---|---|
| build | `ghcr.io/<owner>/ai-planner-backend:latest` 와 `:<sha>` push. push 전에 `:nestjs-rollback` 가드(아래 4.3) |
| precheck | postgres healthy 필수(backend/frontend 상태는 기록만), 루트 여유 >= 1GB, `.env`·네트워크(`ai-planner_app-net`, `proxy-net`)·`curl`·`openssl` 확인, `free -m`/`docker stats` 기록 |
| backup | `/srv/backups/aiplanner-<UTC>.sql.gz` 로 `pg_dump aiplanner`. `gzip -t`, 크기 > 1KB, dump 헤더 확인 후 확정. 7일 초과 백업 삭제 |
| compose/env 동기화 | GA4 서비스 계정 파일, `compose.yml`, `.env`(SEED_*/AWS/Sentry/Toss/EMAIL/GA4 upsert) 갱신 후 `docker compose config` 검증 |
| pre-pull | `:<sha>` 이미지를 먼저 pull(다운타임 단축), `docker image prune -f` 만 실행. **`-a` 금지**: 직전 이미지가 지워져 롤백이 막힌다 |
| free-memory | `docker stop ai-planner-backend-test ai-planner-frontend-test`(없어도 계속) |
| replace | 실행 중이던 이미지 참조를 서버 `/srv/apps/ai-planner/.prev-backend-image` 에 기록 -> `BACKEND_IMAGE=<:sha>` 로 `compose up -d --no-build --no-deps --pull never backend` -> healthy 대기(3초 x 60). 다운타임 약 20~40초 |
| verify-env | 컨테이너에 KAKAO/EMAIL/GOOGLE OAuth 변수가 비어 있지 않은지 |
| smoke | 읽기 전용: `/api/version` 에 java, `/api/budget/limits` 200, 무토큰 `/api/plan/list`·`/api/admin/summary` 401, 기존 사용자 JWT 로 `/api/plan/list`·`/api/subscription/status` 200, OAuth 시작 3종 302 + `redirect_uri` 검사. 이어서 러너에서 `https://date-planner.us/api/version` 확인. **`/api/plan/generate` 는 DB 쓰기/외부 API 비용 때문에 호출하지 않는다**(필요하면 서버에서 `SMOKE_MODE=generate` 로 수동 실행) |
| frontend | 프론트가 바뀐 경우 `:latest` pull -> `up -d --no-deps frontend` -> healthy 대기 |
| record | `docker stats`, `free -m`, 스왑, OOMKilled/RestartCount 기록 |
| 자동 롤백 | replace 이후 ~ 공개 URL 확인 전에 실패/취소되면 `.prev-backend-image`(직전 `:<sha>`) 로 복구(4.1) |

- 관리자 계정 seed 는 앱 기동 시 `AdminSeedRunner` 가 수행한다. `SEED_*` 4개가 모두 있을 때만 동작하고 이미 있는 계정은 건드리지 않는다(배포 때 비밀번호를 덮어쓰지 않음). 비밀번호 변경은 DB 직접 수정이 필요하다.
- 동시 배포는 대기열에 둔다(`cancel-in-progress: false`): 교체 도중 취소하면 컨테이너가 중간 상태로 남기 때문이다.
- 스케줄러(`SCHEDULER_ENABLED` 기본 true)는 prod 에서 03:00/03:30 KST 에 만료 토큰과 deletedAt 30일 경과 사용자를 정리한다.

### 2.1 서버 준비 (이 구조의 첫 배포 전, 1회)

현재 서버는 `compose.yml`(구형 prod compose)과 `compose.spring.yml`(Spring 백엔드 단독)이 공존한다. 첫 배포는 `compose.yml` 을 통합본으로 덮어쓰고 같은 컨테이너(`ai-planner-backend`)를 recreate 한다.

1. **구형 compose 보관**: `cd /srv/apps/ai-planner && cp -n compose.yml compose.nestjs.yml` (덮어쓰기 전. NestJS 긴급 복구(4.3)에 필요). `ls regions.json` 도 확인(복구 때만 필요).
2. 현재 prod 컨테이너 확인: `docker inspect -f '{{.Config.Image}}' ai-planner-backend` 가 `ghcr.io/<owner>/ai-planner-backend:spring-<sha>` 이고 healthy 인지. 이 이미지가 첫 배포의 롤백 대상(`.prev-backend-image`)이 되므로 GHCR 에서 pull 가능해야 한다.
3. GHCR 에 `:nestjs-rollback` 태그가 있는지: `docker buildx imagetools inspect ghcr.io/<owner>/ai-planner-backend:nestjs-rollback`. 없고 `:latest` 가 아직 NestJS 이미지면 첫 배포 build 단계의 가드가 실패하며 중단한다(덮어쓰기 방지).
4. test 컨테이너가 내려가 있는지(`docker ps`), `free -m` 여유, 디스크 여유 >= 1GB, `/srv/backups` 쓰기 가능 여부.
5. 병합 시각: 약 20~40초 API 5xx 가 생기므로 KST 04:00~05:00(03:00/03:30 크론 종료 후, 트래픽 최소) 권장.
6. 첫 배포가 성공한 뒤 서버에서 정리: `rm /srv/apps/ai-planner/compose.spring.yml`(통합 compose 와 중복, 더 이상 쓰지 않음).

## 3. 메모리 (가장 큰 제약)

서버는 t3.micro(RAM 916MB). 대략 prod Spring 265 + FE 37 + PG 31 + nginx 7 = 약 340MB 이고, test Spring 260 + test FE 39 를 더하면 약 640MB 로 **상시 병행 불가**(스왑 폭주). 그래서:

- test 스택은 평소 **정지 상태가 의도**다. `canary` 푸시가 test 를 자동으로 올리지 않는다(canary.yml 은 이미지 빌드만).
- prod 배포(`free-memory` 단계)는 test 컨테이너를 정지시킨다.
- 한도 초과 시 `mem_limit` 288m 또는 인스턴스 상향. 상시 test 가 필요하면 인스턴스 상향이 유일한 방법이다.
- 배포 후 `vmstat 5 5` 의 si/so 가 계속 0 이 아니면 스왑 폭주.

## 4. 롤백

### 4.1 자동 롤백 (deploy.yml)

replace 이후 verify-env/smoke/공개 URL 확인 중 실패하면 `prod-deploy.sh rollback`: 실패한 컨테이너 로그 출력 -> `.prev-backend-image` 의 이미지(없으면 pull)로 `docker rm -f` 후 같은 compose 로 기동 -> healthy 확인 -> 워크플로는 실패로 끝난다. precheck/backup/pull/free-memory 단계 실패 시에는 백엔드를 건드리지 않은 상태라 롤백이 실행되지 않는다(백업 파일은 남음). test 컨테이너는 자동 복구하지 않는다.

### 4.2 수동 롤백 (rollback-prod.yml)

Actions > "Rollback Prod Backend (manual only)" > Run workflow. `confirm=ROLLBACK-PROD` 필수. `image_tag` 를 비우면 직전 배포 이미지, 지정하면 `ghcr.io/<owner>/ai-planner-backend:<image_tag>`(예: 정상이던 배포의 `<sha>`). 이미 그 이미지로 healthy 면 아무것도 바꾸지 않는다.

서버에서 직접 하려면:

```bash
cd /srv/apps/ai-planner
docker rm -f ai-planner-backend
BACKEND_IMAGE=ghcr.io/<owner>/ai-planner-backend:<정상 sha> docker compose -f compose.yml --env-file .env up -d --no-build --no-deps backend
```

DB: Flyway 신규 마이그레이션이 포함된 배포를 되돌릴 때는 스키마 호환 여부를 먼저 확인한다. 데이터 문제가 의심되면 `/srv/backups/aiplanner-*.sql.gz` 로 복원(별도 판단, 자동화하지 않음).

### 4.3 NestJS 이미지 보존과 긴급 복구

- GHCR `ghcr.io/<owner>/ai-planner-backend:nestjs-rollback` 은 NestJS 시절 마지막 prod 이미지다. **덮어쓰거나 삭제하지 않는다.** deploy.yml 은 `:latest`/`:<sha>` 만 push 하고, 서버 이미지 정리는 `prune -f` 만 쓴다. build 단계의 가드는 이 태그가 없고 `:latest` 가 아직 NestJS 일 때만 push 를 막는다.
- NestJS 로 되돌려야 하는 긴급 상황(통합 compose 와 맞지 않으므로 수동):

  ```bash
  cd /srv/apps/ai-planner
  docker rm -f ai-planner-backend
  docker pull ghcr.io/<owner>/ai-planner-backend:nestjs-rollback
  docker tag ghcr.io/<owner>/ai-planner-backend:nestjs-rollback ghcr.io/<owner>/ai-planner-backend:latest   # compose.nestjs.yml 은 :latest 를 쓴다
  docker compose -f compose.nestjs.yml --env-file .env up -d --no-build --no-deps --pull never backend
  ```

  `compose.nestjs.yml` 은 2.1절 1번에서 보관한 구형 compose 다(`regions.json` 볼륨 마운트 포함). NestJS 는 기동 시 `prisma migrate deploy` 를 실행하며 Flyway 의 `flyway_schema_history` 테이블은 무시한다는 가정이다(prod 에서는 롤백을 실행해 본 적이 없다).

## 5. test 스택 (수동)

- **자동 배포 없음.** canary 병합 시 `canary.yml` 은 이미지(`:canary`)만 빌드한다. 메모리 때문에 prod 와 동시에 켜지 않는 것이 의도다.
- 확인이 필요할 때만 Actions > "Deploy to Test (manual)" 실행(backend/frontend 선택). 실행 직후 메모리 경고와 `free -m`, `docker stats` 가 출력된다. 이 시점에 prod 가 떠 있으면 두 스택이 메모리를 나눠 쓴다는 뜻이다.
- 단계: test GA4 파일/compose/env 동기화 -> `:canary` pull(`prune -f` 만) -> `up -d --no-build --pull never` -> healthy 대기 -> `smoke-plan-generate.sh`(`SMOKE_STRICT=0`, 사용자가 없으면 skip).
- **확인이 끝나면 즉시 내린다**: `docker stop ai-planner-backend-test ai-planner-frontend-test`. (test 도메인은 502 가 된다. 의도된 상태.)
- test 컨테이너는 prod 와 같은 postgres(`ai-planner-postgres`)를 쓰고 DB 만 분리돼 있다(`aiplanner_test`).
- 다음 prod 배포는 test 컨테이너를 자동으로 정지시킨다.

## 6. 스모크 (`smoke-plan-generate.sh`)

호스트에서 JWT(HS256)를 `openssl` 로 서명하고(`JWT_SECRET` 은 컨테이너 `printenv`, 값은 출력하지 않음) `psql` 로 사용자 1명을 읽는다. 컨테이너 안에서는 busybox `wget` 만 쓴다. `SMOKE_STRICT=1`(기본, generate 모드)은 Kakao >= 1 로그까지 검사, `SMOKE_STRICT=0` 은 Kakao 키 경고만 검사. DB 사용자/DB명은 컨테이너 `DATABASE_URL` 에서 추출하며 불가능하면 `PGUSER`/`PGDATABASE` 로 지정한다.

## 7. 전환 후 점검

```bash
docker logs --since 10m ai-planner-backend 2>&1 | grep -iE 'error|exception|warn' | tail -50
docker stats --no-stream; free -m; vmstat 5 5
docker inspect -f 'OOMKilled={{.State.OOMKilled}} Restarts={{.RestartCount}} Health={{.State.Health.Status}}' ai-planner-backend
docker logs --since 1h ai-planner-backend 2>&1 | grep -iE 'schedul|cleanup|cron' | tail   # 03:00/03:30 KST 첫 크론 후
curl -s https://date-planner.us/api/version
```

추가 확인: admin 로그인, 이메일 로그인, 소셜 로그인 1회, Sentry 신규 이슈.

## 8. 서버에서 확인된 사실 / 미확인 사실

### 확인됨 (서버를 읽기 전용으로 점검한 결과, 이전 작업 기준)
- prod 컨테이너 `ai-planner-backend`/`-frontend`/`-postgres`. nginx 와 프론트 admin 프록시가 `ai-planner-backend:4000` 을 사용(컨테이너 이름을 바꾸지 않는다).
- prod `.env`: `DATABASE_URL` 형식 정상(Spring 이 JDBC 로 변환), `JWT_SECRET` 존재, `SCHEDULER_ENABLED`/`TURNSTILE_SECRET_KEY` 없음(기본값 사용), GA4 서비스 계정 파일 0바이트.
- Flyway baseline 은 비어 있지 않은 기존 DB 에 `flyway_schema_history` 만 추가한다.
- test 경로 `/srv/apps/ai-planner-test/`: `compose.yml`, `.env`, `secrets/ga4-sa.json`. nginx 는 `ai-planner-backend-test:4000` 으로 프록시, 네트워크는 `ai-planner_app-net`(external), `proxy-net`(external).
- Spring 이미지 약 465MB, 디스크 여유 약 1.7GB, 한도 근거는 `MEMORY.md`(로컬 aarch64 실측).

### 미확인 (첫 실행 로그로 확인)
- [ ] 통합 `compose.yml` 로 `up -d --no-deps backend` 시 compose.spring.yml 로 만든 기존 컨테이너가 같은 서비스로 recreate 되는지(이름 충돌 없는지). 실패하면 자동 롤백 경로가 `docker rm -f` 후 재기동한다.
- [ ] `docker exec ai-planner-postgres pg_dump` 가 `POSTGRES_USER` 환경변수로 인증되는지(소켓 trust 가정).
- [ ] `/srv/backups` 존재/권한(없으면 `mkdir`, 실패 시 `sudo` 시도 -> 패스워드 없는 sudo 가정).
- [ ] 서버의 GHCR pull 권한(`GITHUB_TOKEN`, `packages: read`).
- [ ] 스모크의 사용자 조회 SQL 이 prod 스키마와 일치(`"User"`, `deletedAt`, `isSuspended`).
- [ ] t3.micro(x86_64)에서의 실제 메모리: `backend/memtest` 의 `LIMIT=320m ./memtest.sh stability x86-320` 재측정, `cpus: "2.0"` 은 로컬 실측 조건.
- [ ] GitHub Actions 환경에서 ssh-action `envs` 전달/`set -E` 동작은 첫 실행 전까지 미검증(로컬에서는 actionlint, shellcheck 만 수행).
- [ ] 소셜 로그인 `state` 는 세션(JSESSIONID)에 저장 -> 단일 인스턴스에서만 안전.
