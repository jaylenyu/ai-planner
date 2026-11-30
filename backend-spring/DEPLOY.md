# backend-spring 배포 / 롤백 메모

## 0. 현재 운영 상태

- prod 백엔드는 2026-11-30 부터 Spring(Java 21)으로 운영 중이다.
- 배포는 `.github/workflows/deploy-spring.yml` 이다(수동 전용, `target=test|prod`). prod 의 `deploy=true` 또는 `rollback=true` 는 `confirm` 입력이 필요하다(7.2절).
- 롤백: `target=prod, rollback=true` (7.5절). 롤백에 쓰는 이전 이미지는 GHCR `ai-planner-backend:nestjs-rollback` 으로 보존돼 있다.
- test 스택은 서버 메모리 때문에 평소 정지해 둔다. test 가 필요할 때만 `target=test` 로 올린다.
- **운영 주의 (이전 구현이 저장소에 남아 있는 동안):** `main` 에 `backend/**`(이전 구현) 또는 `frontend/**` 변경이 병합되면 옛 `deploy.yml` 이 자동 실행된다. 이전 구현이 남아 있는 동안 `backend/` 변경을 `main` 에 올리면 prod 백엔드가 덮어써질 수 있으므로 올리지 않는다(정리 PR 병합 전까지).
- 아래 2~7절은 test 검증과 prod 교체 시점에 작성한 계획/절차 기록이며, 7절의 워크플로 입력과 롤백 절차는 현재도 그대로 쓴다.

이 문서는 저장소에 있는 파일(Dockerfile, 워크플로, `infra/*.yml`)만 근거로 작성했다.
서버(`/srv/apps/ai-planner/compose.yml`, nginx, `.env`)는 저장소에 없으므로 추정하지 않고 "서버 확인 필요"로 표시한다.

## 1. 파일 구성

| 파일 | 역할 |
|---|---|
| `backend-spring/Dockerfile` | JDK21 빌드 → JRE21 alpine 런타임, non-root(uid 1001), 포트 4000, `HEALTHCHECK GET /health` |
| `backend-spring/Dockerfile.dockerignore` | 루트 컨텍스트 빌드용 ignore (BuildKit) |
| `.github/workflows/ci-spring.yml` | PR(`backend-spring/**`)에서 `./gradlew build` + Docker dry-run. job명 `Spring Build & Test`, `Spring Docker Build` |
| `.github/workflows/deploy-spring.yml` | **workflow_dispatch 전용.** `target=test`(5절)와 `target=prod`(7절, `confirm=CUTOVER-PROD` 필요) 지원. 자동 트리거 없음. `deploy=false`(기본)면 이미지 push까지만 |
| `infra/docker-compose.ai-planner.test-spring.yml` | test 서버용 Spring compose(backend 하나). 서버에 `compose.spring.yml` 로 복사됨 |
| `.github/scripts/smoke-plan-generate.sh` | JVM 컨테이너용 스모크(psql + openssl HS256 + wget). `SMOKE_MODE=readonly`(prod용, curl) 추가 |
| `infra/docker-compose.ai-planner.prod-spring.yml` | prod 전환용 Spring compose(backend 하나). 서버에 `compose.spring.yml` 로 복사됨 |
| `.github/scripts/prod-cutover.sh` | prod 전환 서버 측 단계 스크립트(precheck/backup/pull/free-memory/replace/smoke/record/rollback) |

기존 `ci.yml`/`deploy.yml`/`deploy-test.yml`/`canary.yml`/`release.yml`은 변경하지 않았다.

### 이미지 빌드
빌드 컨텍스트는 저장소 루트다.

```bash
docker build -f backend-spring/Dockerfile -t ai-planner-backend-spring .
```

- 마이그레이션은 앱 기동 시 Flyway가 수행한다(`prisma migrate deploy` 없음).
- TODO: `regions.json`은 현재 `backend/src/shared/region/regions.json`을 이미지 빌드 시 클래스패스 리소스로 복사한다. `backend-spring`이 파일을 자체 보관하게 되면 Dockerfile의 해당 COPY와 `Dockerfile.dockerignore`의 `backend/*` 예외를 제거한다. 클래스패스로 읽으므로 기존처럼 서버에서 `regions.json`을 볼륨 마운트할 필요가 없다.
- JVM 옵션 기본값(AppCDS, SerialGC, `MaxRAMPercentage=45`, 코드캐시/메타스페이스 상한 등)은 Dockerfile 의 `JAVA_OPTS` 와 `backend-spring/MEMORY.md` 참고. 권고 compose: `mem_limit: 320m`, `mem_reservation: 256m`, healthcheck `start_period: 30s`. 컨테이너 환경변수 `JAVA_OPTS`로 통째로 덮어쓴다.
- HEALTHCHECK는 interval 10s / timeout 3s / retries 3으로 기존과 같고, JVM 기동 시간을 감안해 `start-period`만 5s → 30s로 늘렸다.

## 2. 현재 배포 방식과 Spring 전환 시 충돌 지점 (저장소 근거)

`infra/docker-compose.ai-planner.{prod,test}.yml`, `deploy.yml`, `deploy-test.yml` 기준:

1. **메모리**: backend `mem_limit: 128m`(prod) / `150m`(test). JVM은 불가능하므로 상향 필요(실측 근거 320m 권고, 256m 은 OOMKilled: `MEMORY.md`). 힙은 한도의 45%. (EC2 사양과 postgres 160m, frontend 등과의 합계는 서버 확인 필요)
2. **command**: compose가 `prisma migrate deploy && node dist/src/main.js`를 `command`로 강제한다. Spring 이미지에서는 제거해야 한다(ENTRYPOINT 사용).
3. **환경변수**: compose가 `NODE_ENV`, `NODE_OPTIONS`, `GOOGLE_APPLICATION_CREDENTIALS`를 주입한다. Spring이 무시하므로 무해하지만 `JAVA_OPTS`/DB 접속 변수(`DATABASE_URL` 형식이 JDBC로 변환되는지)를 확인해야 한다.
4. **볼륨**: `regions.json`(prod `./regions.json`, test `/home/ec2-user/infra/regions.json`)을 `/app/dist/src/shared/region/regions.json`에 마운트한다. Spring은 이 경로를 쓰지 않으므로 마운트 제거. GA4 서비스 계정 마운트(`/app/secrets/ga4-sa.json`)는 Spring이 GA4를 쓸 때만 유지.
5. **healthcheck**: compose가 이미지의 HEALTHCHECK를 `interval 30s / timeout 3s / retries 3 / start_period 15s(prod), 30s(test)`로 덮어쓴다. JVM 콜드 스타트가 이보다 길면 `start_period` 상향이 필요(실측 필요, 계획 10단계).
6. **배포 후 대기**: `deploy.yml` 헬스 대기는 3초 × 20회(60초). JVM 기동이 길면 초과 가능.
7. **`docker image prune -af`**: `deploy.yml`/`deploy-test.yml`이 배포 때마다 실행해 "사용 중이 아닌" 이미지를 전부 삭제 → 이전 NestJS 이미지가 남지 않는다. (아래 롤백 절)
8. **관리자 seed**: `deploy.yml`의 seed 단계는 컨테이너 내 `node`/`bcrypt`/`@prisma/client`에 의존 → JVM 컨테이너에서는 동작하지 않는다. Spring 전환 시 seed 방식 재설계 필요(이번 범위 밖). `deploy-spring.yml` 초안에는 포함하지 않았다.
9. **환경 검증 단계**: `deploy.yml`의 `docker exec ai-planner-backend printenv ...` 검증은 JRE alpine에서도 동작(busybox `printenv`).

## 3. 롤백 수단: 이전 이미지 태그 보존

### 문제
- `deploy.yml`은 `:latest`와 `:<git sha>`를 push하지만 서버에서 `docker image prune -af`를 먼저 실행해 미사용 이미지를 모두 삭제한다.
- compose는 `:latest`(prod) / `:canary`(test)를 참조하고 `pull_policy: always`(prod)라서, 한 번 덮어쓰면 서버에 이전 이미지가 없다. GHCR에는 `:<sha>` 태그가 남아 있으므로 pull로 복구는 가능하지만, 서버 디스크/네트워크/GHCR 로그인 상태에 의존한다.

### 방안 (우선순위 순)
1. **교체 직전 현재 이미지를 고정 태그로 보존**: `docker tag <현재 이미지ID> ghcr.io/jaylenyu/ai-planner-backend:rollback-<타임스탬프>`. 단 `docker image prune -a`는 태그 유무와 무관하게 컨테이너가 쓰지 않는 이미지를 모두 삭제하므로, 태그만으로는 보존되지 않는다. **`-a`를 빼고** `docker image prune -f`(dangling만 정리)를 쓰고, 오래된 `rollback-*` 태그는 최근 3개만 남기고 `docker rmi`로 정리한다.
   - (prod 전환 시 적용할 방안이다. 현재 `deploy-spring.yml`(test 전용)은 `docker image prune -f`(dangling 만)만 실행하고 rollback 태그는 만들지 않는다. test 의 NestJS 이미지는 정지된 컨테이너가 참조하므로 보존된다.)
2. **배포 이미지에 불변 태그 사용**: compose의 backend `image`를 변수화하고 불변 태그(`:spring-<sha>`)를 지정. test 는 `infra/docker-compose.ai-planner.test-spring.yml` 이 `${SPRING_BACKEND_IMAGE:?...}` 를 필수로 요구하며, 워크플로가 셸 환경변수로 주입한다(서버 `.env` 는 수정하지 않는다).
3. **NestJS 최종 이미지 고정**: 전환 직전의 NestJS prod 이미지를 `:nestjs-final`(또는 확정 sha)로 GHCR에 별도 태그 push해 두면 서버 상태와 무관하게 pull 가능. 계획 11단계(prod 교체) 직전에 수행.

### 롤백 절차 (전환 후 문제 발생 시)
1. `.env`의 `BACKEND_IMAGE`를 `rollback-*` 또는 `:nestjs-final`로 되돌리고 `docker compose ... up -d --no-build backend`.
2. 이때 compose의 `command`(prisma migrate deploy), regions.json 마운트, `mem_limit`가 NestJS용으로 필요하다. **Spring용으로 compose를 수정했다면 NestJS용 compose도 함께 보관**(예: `compose.nestjs.yml`)해야 롤백이 한 번에 된다.
3. DB: Flyway는 baseline 이후 신규 마이그레이션이 있으면 NestJS가 모르는 스키마 변경이 생길 수 있다. 전환 초기에 Flyway 신규 마이그레이션을 추가하지 않는다(= 스키마 동일 유지)면 NestJS로 즉시 롤백 가능. 서버 DB에 `flyway_schema_history` 테이블이 추가되지만 NestJS/Prisma는 이를 무시한다. (Prisma `migrate deploy`가 알 수 없는 테이블 때문에 실패하지 않는지는 test 서버에서 확인 필요)

## 4. 스모크 테스트 재작성 (`.github/scripts/smoke-plan-generate.sh`)

기존 `deploy.yml`/`deploy-test.yml` 스모크는 `docker exec <backend> node -e ...`로 `@prisma/client`와 `jsonwebtoken`을 사용한다. JVM 컨테이너에는 node가 없으므로 다음으로 대체:

| 기존 | 대체 |
|---|---|
| prisma로 사용자 1명 조회 | `docker exec <postgres> psql -At -c 'SELECT id, email FROM "User" ...'` (테이블명은 Prisma 기본 `"User"`; 계획상 스키마 동일 유지) |
| `jsonwebtoken` HS256 서명(`sub`, `email`, 10분) | 호스트에서 `openssl dgst -sha256 -hmac`로 서명. `JWT_SECRET`은 `docker exec <backend> printenv JWT_SECRET` |
| node `fetch` POST `/api/plan/generate` | `docker exec <backend> wget --post-data` (busybox, 비-2xx면 비정상 종료) |
| 로그 검사 | 동일: `Kakao REST API 키 없음` 없음 / `food] 통합 N개 (Naver N, Kakao [1-9]...)` 있음 / `source=ai` 없음 |

`SMOKE_STRICT=1`(기본)은 prod(`deploy.yml`) 기준, `SMOKE_STRICT=0`은 test(`deploy-test.yml`: Kakao 키 경고만 검사, 사용자가 없으면 skip) 기준이다. 전제: Spring 로그가 NestJS와 동일 문구를 남길 것(계획의 로그 포맷 보존 항목). DB 사용자/DB명은 백엔드 컨테이너의 `DATABASE_URL`에서 추출하며, 추출 불가 시 `PGUSER`/`PGDATABASE`로 지정한다.


## 5. test 서버 교체 (deploy-spring.yml)

### 5.1 실행 방법
GitHub Actions > "Deploy Spring Backend (manual only)" > Run workflow. test 용 입력(prod 는 7절):

| 입력 | 값 | 동작 |
|---|---|---|
| `target` | `test` | prod 는 7절. `confirm` 은 test 에서 무시됨 |
| `deploy` | `false`(기본) | 이미지 빌드/푸시(`ghcr.io/<owner>/ai-planner-backend:spring-<sha>`)까지만 |
| `deploy` | `true` | 빌드 후 아래 5.2 절차로 test 서버 교체 |
| `rollback` | `true` | 빌드/배포 없이 Spring 컨테이너를 제거하고 NestJS test 로 복귀만 수행 |

권장 순서: `deploy=false` 로 이미지 빌드 확인 → `deploy=true`. 시크릿은 `deploy-test.yml` 과 같은 `EC2_HOST`/`EC2_USERNAME`/`EC2_SSH_KEY`.

### 5.2 deploy=true 절차
1. `infra/docker-compose.ai-planner.test-spring.yml` 을 서버 `/srv/apps/ai-planner-test/compose.spring.yml` 로 scp (기존 `compose.yml` 은 건드리지 않음), 스모크 스크립트를 `/tmp` 로 scp.
2. ssh: `docker ps`/`free -m`/`docker stats --no-stream` 기록 → GHCR 로그인, 이미지 pull(`image prune -f` 만, `-a` 아님) → `docker stop ai-planner-backend-test`(없거나 멈춰 있어도 계속) → `SPRING_BACKEND_IMAGE=<이미지> docker compose -f compose.spring.yml --env-file .env up -d --no-build backend` → healthy 대기(3초 x 60회, 컨테이너가 exited 되면 즉시 실패).
3. `SMOKE_STRICT=0 smoke-plan-generate.sh ai-planner-backend-test <postgres 컨테이너>` 실행.
4. 성공 시 `docker stats --no-stream` 와 `free -m` 를 로그에 남긴다.
5. **3 단계까지 중 하나라도 실패하면 자동 롤백**: `docker rm -f ai-planner-backend-test` 후 `compose.yml`(NestJS test)로 `up -d backend`, 워크플로는 실패로 끝난다.

### 5.3 수동 롤백
- 권장: 워크플로를 `rollback=true`(target=test)로 실행.
- 서버에서 직접(사용자가 수동 실행): 
  ```bash
  cd /srv/apps/ai-planner-test
  docker rm -f ai-planner-backend-test
  docker compose -f compose.yml --env-file .env up -d backend   # 이미지가 없으면 ghcr 로그인 후 :canary pull
  ```
- Flyway 가 `flyway_schema_history` 테이블을 추가했을 수 있으나 NestJS/Prisma 는 무시한다는 가정(3절 참고)은 test 에서 아직 검증되지 않았다.

### 5.4 주의: canary 배포와의 충돌
- `deploy-test.yml`(canary 브랜치 배포)은 매번 `infra/docker-compose.ai-planner.test.yml` 로 서버 `compose.yml` 을 덮어쓰고, `backend/` 변경이 있으면 `up -d backend` 를 실행한다. **Spring test 가 떠 있는 동안 backend/ 변경이 canary 에 올라가면 NestJS test 백엔드가 같은 이름(`ai-planner-backend-test`)으로 다시 떠 Spring 을 대체한다.** Spring 검증 기간에는 canary 에 `backend/` 변경을 올리지 않거나, 올라간 뒤에는 `deploy-spring.yml` 을 다시 실행한다.
- 같은 이유로 frontend 만 변경된 canary 배포는 backend 를 건드리지 않는다(`backend_changed=false`면 backend 서비스는 up 대상이 아님).
- `deploy-test.yml` 은 `docker image prune -af` 를 실행한다. 컨테이너가 쓰지 않는 이미지는 삭제되므로 Spring 이 내려가 있고 NestJS 컨테이너도 없으면 이미지가 사라질 수 있다(롤백 시 pull 필요).
- nginx 의 CORS 헤더는 프론트와 same-origin 호출이라 백엔드 교체의 영향이 없다(Spring 은 컨테이너명/포트 4000 으로 동일 응답).
- 두 compose 는 같은 디렉터리라 같은 compose project 로 취급되어, `up` 시 같은 서비스명(`backend`)의 컨테이너를 recreate 하는 방식으로 교체된다(미검증, 아래 6절).

## 6. 서버에서 확인된 사실 / 미확인 사실

### 확인됨 (서버를 읽기 전용으로 점검한 결과)
- test 스택 경로 `/srv/apps/ai-planner-test/`: `compose.yml`, `.env`, `secrets/ga4-sa.json`(0바이트).
- nginx 는 test 백엔드를 컨테이너명 `ai-planner-backend-test:4000` 으로 프록시. 네트워크는 `ai-planner_app-net`(external), `proxy-net`(external).
- `.env`(`env_file`)에 Spring 이 필요한 키는 이미 있거나 기본값/폴백이 있음. `DATABASE_URL` 은 `postgresql://` 형식이며 Spring 이 JDBC 로 변환. `SCHEDULER_ENABLED=false`, `REDIS_HOST` 없음.
- 기존 NestJS test compose 는 저장소의 `infra/docker-compose.ai-planner.test.yml` 이며 canary 배포가 서버 `compose.yml` 로 덮어쓴다.
- 한도(mem_limit 320m, mem_reservation 256m, healthcheck start_period 30s)의 근거는 로컬 Docker 실측(`MEMORY.md`).

### 미확인 (실행 전 또는 첫 실행 로그로 확인 필요)
- [ ] test DB 를 가진 postgres 컨테이너명. 워크플로의 `POSTGRES_CONTAINER=ai-planner-postgres` 는 prod compose 기준 가정이며, 틀리면 스모크가 실패 -> 자동 롤백된다.
- [ ] EC2 사양/가용 메모리와 NestJS test(150m)+prod+frontend+postgres 공존 시 여유. `cpus: "2.0"` 은 로컬 실측 조건이며 서버 재측정 필요. `docker stats` 출력으로 확인.
- [ ] 서버의 GHCR 로그인/pull 권한(워크플로가 `GITHUB_TOKEN` 으로 로그인, `packages: read`). 패키지가 Actions 에서 읽기 가능해야 함.
- [ ] 같은 project/서비스명으로 NestJS 정지 컨테이너가 Spring 으로 recreate 되는지, 이름 충돌 없는지(실패 시 자동 롤백으로 복귀).
- [ ] 서버 `compose.yml` 이 저장소 `docker-compose.ai-planner.test.yml` 과 동일한지(롤백이 이 파일에 의존). 
- [ ] 서버 `.env` 에 `JWT_SECRET`/`KAKAO_REST_API_KEY` 가 있는지(JWT_SECRET 이 없으면 스모크 실패), GA4 시크릿이 0바이트일 때 Spring 의 GA4 호출 동작.
- [ ] test 서버에서 Prisma `migrate deploy` 가 `flyway_schema_history` 존재 후에도 롤백 시 정상인지.
- [ ] nginx 프록시 read timeout 이 `/api/plan/generate` 소요시간에 충분한지, 헤더(`X-API-*`) 통과 여부.
- [ ] prod 전환 관련 미확인 사항은 7.7절.

## 7. prod 수동 전환 (deploy-spring.yml, target=prod)

NestJS prod 컨테이너(`ai-planner-backend`)를 같은 이름의 Spring 컨테이너로 교체한다. nginx/프론트(`BACKEND_URL=http://ai-planner-backend:4000`)는 변경 없음.
`deploy.yml`, prod compose(서버 `compose.yml`), nginx 는 수정하지 않는다. 전체 계획: `~/.claude/plans/prod-cutover-spring.md`.
**이 문서와 워크플로를 작성한 시점에는 prod 서버에 접속하지 않았고 워크플로를 실행하지 않았다(7.7절 참고).**

### 7.1 사전 조건 (go/no-go)
1. test 에서 사용자 확인 완료: 이메일/비밀번호 로그인, 소셜 3종, 플랜 생성·저장·수정, 워크스페이스 초대(메일), 결제(Toss 테스트 키), admin 화면.
2. test Spring 24~48시간 soak: 스왑 증가, OOMKilled, 에러 로그/Sentry 이상 없음. x86 에서 `memtest.sh stability` 재측정(MEMORY.md).
3. 이 워크플로 PR 리뷰·병합, `target=prod, deploy=false` 로 이미지(`:spring-<sha>`) 빌드 확인(서버 변경 없음, confirm 불필요).
4. 전환 시각: KST 04:00~05:00 권장(03:00/03:30 크론 종료 후, 트래픽 최소). Toss 웹훅 시각과 겹치지 않는지 확인.
5. test 스택(backend-test/frontend-test)을 전환 중 내리는 것에 동의(메모리 때문에 상시 병행 불가). 이후 test 가 필요하면 수동으로 올린다.
6. 서버 `/srv/apps/ai-planner/compose.yml` 이 저장소 `infra/docker-compose.ai-planner.prod.yml` 과 같아야 한다(롤백이 의존). 다르면 사전 점검에서 실패한다.
7. 알림 채널(Sentry, 직접 확인) 준비. 사용자 영향: 약 20~40초 API 5xx.
8. 워크플로를 실행할 ref 는 prod 와 같은 코드 상태(권장: main 또는 병합된 develop)이어야 compose 해시 비교가 의미 있다.

### 7.2 실행 방법
Actions > "Deploy Spring Backend (manual only)" > Run workflow:

| 입력 | 값 | 비고 |
|---|---|---|
| `target` | `prod` | |
| `deploy` | `true` | `false` 면 이미지 빌드/푸시만(confirm 불필요) |
| `rollback` | `false` | `true` 면 7.5절 수동 롤백만 수행(배포 안 함) |
| `confirm` | `CUTOVER-PROD` | prod 의 deploy=true 또는 rollback=true 일 때 정확히 일치해야 함. 아니면 `guard` job 에서 즉시 실패하고 아무것도 실행되지 않음 |
| `allow_compose_drift` | `false`(기본) | 서버 compose.yml 해시가 저장소와 다를 때 `true` 면 경고만 하고 진행 |

동시 실행: concurrency 그룹 `deploy-spring` 하나라 test/prod 가 동시에 돌지 않는다(대기열에 들어감).
필요 시크릿은 `deploy.yml` 과 같은 `EC2_HOST`/`EC2_USERNAME`/`EC2_SSH_KEY`.

### 7.3 단계별 동작
job 순서: `guard` -> `prod-precheck-backup`(a, b) -> `prod-preserve-rollback`(c) -> `build`(d, 공용 job, 병렬) -> `prod-deploy`(d~i). 서버 측 로직은 `.github/scripts/prod-cutover.sh`, 실패 시 `[prod][<stage>] FAILED` 로 단계가 출력된다.

| 단계 | 내용 |
|---|---|
| a. 사전 점검(읽기 전용) | backend/frontend/postgres 가 healthy, 루트 여유 >= 1GB, `.env`·`secrets/ga4-sa.json`(파일)·`compose.yml`·네트워크(`ai-planner_app-net`, `proxy-net`) 존재, 이미 Spring 이면 중단, `free -m`/`docker stats` 기록, 서버 compose.yml sha256 vs 저장소(다르면 `allow_compose_drift=false` 일 때 실패) |
| b. DB 백업 | `/srv/backups`(없으면 700 으로 생성)에 `aiplanner-<UTC>.sql.gz`. DB 이름은 `aiplanner` 고정. `gzip -t`, 크기 > 1KB, dump 헤더 확인 후 확정. 7일 초과 백업만 삭제. 파일명/크기 로그 |
| c. 롤백 이미지 보존 | GHCR `:latest` digest 로그 -> `:nestjs-rollback` 이 **없을 때만** `docker buildx imagetools create`(레지스트리 측 재태그). `:latest` 가 Spring(JAVA_OPTS 존재)이면 거부. 이미 있으면 건너뜀. 이 job 만 `packages: write` |
| d. 이미지 | `build` job 이 `:spring-<sha>` push, 서버에서 선 pull, `docker image prune -f` 만(`-a` 금지) |
| e. 메모리 확보 | `docker stop ai-planner-backend-test ai-planner-frontend-test`(없어도 계속), `free -m` |
| f. 교체 | 서버로 올린 compose 를 `compose.spring.yml` 로 배치 -> `config -q` 검증 -> `docker stop ai-planner-backend` -> `SPRING_BACKEND_IMAGE=... docker compose -f compose.spring.yml --env-file .env up -d --no-build backend` -> healthy 대기(3초 x 60, exited 면 즉시 실패). 컨테이너 제거는 compose 가 처리 |
| g. 읽기 전용 스모크 | `SMOKE_MODE=readonly`: `/api/version` 에 java, `/api/budget/limits` 200, 무토큰 `/api/plan/list`·`/api/admin/summary` 401, DB 의 기존 사용자 1명(삭제/정지 아님)용 HS256 토큰(컨테이너 `JWT_SECRET` 사용, 값 미출력)으로 `/api/plan/list`·`/api/subscription/status` 200, `/api/auth/{google,kakao,naver}` 302 + `redirect_uri=https://date-planner.us/api/auth/<p>/callback`. 이어서 러너에서 공개 URL `https://date-planner.us/api/version` 확인. **`/api/plan/generate` 는 prod 에서 호출하지 않는다** |
| h. 자동 롤백 | f 이후 단계 중 실패/취소 시(공개 URL 확인 전까지) Spring 제거 -> 서버 로컬 `:latest` 가 NestJS 면 그대로, 아니면 `:nestjs-rollback` pull 후 로컬 `:latest` 로 태그 -> 기존 `compose.yml` 로 `up -d --no-build --no-deps --pull never backend` -> healthy 확인 -> 워크플로 실패. test 컨테이너는 자동 복구하지 않는다 |
| i. 기록 | `docker stats`, `free -m`, 스왑, OOMKilled/RestartCount, 1시간 관찰 명령 출력(실패해도 배포 결과에는 영향 없음) |

a~e 중 실패하면 NestJS 는 건드리지 않은 상태라 롤백이 실행되지 않는다(b 이후 실패 시 백업 파일은 남음).

### 7.4 예상 다운타임
`docker stop ai-planner-backend` 부터 Spring healthy 까지 약 20~40초(JVM 기동 약 3초 + 컨테이너 교체 + healthcheck 30초 주기). 정확한 값은 워크플로 로그의 `다운타임 시작/종료` 시각(UTC)으로 확인.

### 7.5 수동 롤백
- 워크플로: `target=prod, rollback=true, confirm=CUTOVER-PROD`. 서버에서 이미 NestJS 가 healthy 면 아무것도 바꾸지 않는다.
- 서버 직접(사용자가 수동 실행): `cd /srv/apps/ai-planner && docker rm -f ai-planner-backend && docker compose -f compose.yml --env-file .env up -d --no-build --no-deps --pull never backend` (로컬 `:latest` 가 NestJS 가 아니면 먼저 `docker pull ghcr.io/<owner>/ai-planner-backend:nestjs-rollback && docker tag ... :latest`).
- DB: Flyway 가 `flyway_schema_history` 만 추가하므로 보통 복구 불필요. 데이터 문제가 의심되면 `/srv/backups/aiplanner-*.sql.gz` 로 복원(별도 판단, 자동화하지 않음).
- 롤백 후 `deploy-test.yml`/수동으로 test 컨테이너를 올릴 때 메모리 여유를 먼저 확인한다.

### 7.6 전환 후 점검
워크플로 마지막 로그(단계 i)에 같은 명령이 출력된다.
```bash
docker logs --since 10m ai-planner-backend 2>&1 | grep -iE 'error|exception|warn' | tail -50
docker stats --no-stream; free -m; vmstat 5 5   # si/so 가 계속 0 이 아니면 스왑 폭주
docker inspect -f 'OOMKilled={{.State.OOMKilled}} Restarts={{.RestartCount}} Health={{.State.Health.Status}}' ai-planner-backend
docker logs --since 1h ai-planner-backend 2>&1 | grep -iE 'schedul|cleanup|cron' | tail   # 03:00/03:30 KST 첫 크론 후
curl -s https://date-planner.us/api/version
```
추가 확인: admin 로그인, 이메일 로그인, 소셜 로그인 1회, Sentry 신규 이슈.

### 7.7 알려진 위험
- **메모리**: t3.micro 916MB. Spring 약 265MB + FE 37 + PG 31 + nginx 7 = 약 340MB 추정(test 내림 전제). 상시 test 병행은 불가. 한도 초과 시 `mem_limit` 288m 또는 인스턴스 상향. cpus `2.0` 은 로컬 실측 조건.
- **크론**: Spring 의 `SCHEDULER_ENABLED` 기본값 true(서버 `.env` 에 없음 = NestJS 와 동일 동작). 첫 실행(03:00/03:30 KST)에서 만료 토큰 / deletedAt 30일 경과 사용자 삭제. 전환 직후 로그 확인, 필요하면 test 에서 DB 사본으로 리허설.
- **관리자 seed**: Spring 은 seed 가 "있으면 건너뜀"이다. 원본(`deploy.yml` seed 단계)은 매 배포마다 비밀번호/권한을 upsert 한다. 전환 후 `deploy.yml` 이 다시 돌기 전까지(2단계) 비밀번호 변경은 DB 직접 수정이 필요하다. 이 워크플로는 seed 를 실행하지 않는다.
- **`deploy.yml` 과의 충돌**: `main` 에 `backend/**` 가 push 되면 NestJS 이미지가 빌드되어 같은 컨테이너명으로 prod 를 자동 배포해 Spring 을 덮어쓴다. 전환 기간(2단계 전까지) `main` 으로 `backend/**` 변경을 병합하지 않는다. 또한 `deploy.yml` 의 `image prune -af` 는 미사용 이미지(롤백용 NestJS 로컬 이미지)를 삭제하므로 레지스트리 `:nestjs-rollback` 이 기준이다.
- **GHCR `:latest`**: c 단계는 전환 전 `:latest` 가 NestJS 라는 전제. 이미 Spring 이면 거부한다.
- 소셜 로그인 `state` 는 세션(JSESSIONID)에 저장 -> 단일 인스턴스에서만 안전.
- 롤백 후 Spring 이 만든 데이터는 NestJS 와 같은 스키마를 쓰므로 호환된다고 가정(계약 diff 근거, prod 에서는 미검증).

### 7.8 서버에서 확인된 사실 / 미확인 사실
확인됨(계획서 기준, 서버 읽기 전용 점검 결과로 보고됨. 이번 작업에서 재확인하지 않음):
- 컨테이너 `ai-planner-backend`/`-frontend`/`-postgres` 존재, nginx 와 프론트 admin 프록시가 `ai-planner-backend:4000` 사용.
- prod `.env`: `DATABASE_URL` 형식 정상, `JWT_SECRET` 존재, `SCHEDULER_ENABLED`/`TURNSTILE_SECRET_KEY` 없음, GA4 서비스 계정 파일 0바이트.
- Flyway baseline 은 test DB 에서 검증. 디스크 여유 약 1.7GB, 인스턴스 t3.micro 916MB.

미확인(첫 실행 로그로 확인):
- [ ] `/srv/backups` 존재 여부와 권한(없으면 `mkdir`, 실패 시 `sudo` 시도 -> 패스워드 없는 sudo 가정).
- [ ] 서버 `compose.yml` 의 sha256 이 저장소와 동일한지.
- [ ] 서버에 `curl`, `openssl`, `stat -c`(GNU) 존재(사전 점검에서 curl/openssl 확인).
- [ ] 정지된 NestJS 컨테이너가 같은 project/서비스로 compose recreate 되는지, `up --pull never` 가 `pull_policy: always` 를 덮어쓰는지(실패 시 자동 롤백 경로가 영향받음).
- [ ] `docker exec ai-planner-postgres pg_dump` 가 `POSTGRES_USER` 환경변수로 인증되는지(소켓 trust 가정).
- [ ] 서버의 GHCR pull 권한(`GITHUB_TOKEN`, `packages: read`)과 레지스트리 `:latest`/`:nestjs-rollback` 실제 digest.
- [ ] 스모크의 사용자 조회 SQL 이 prod 스키마와 일치(`"User"`, `deletedAt`, `isSuspended`).
- [ ] 로컬 Docker(`docker compose config`, actionlint, shellcheck)로만 검증했고 GitHub Actions 환경/ssh-action 의 `envs` 전달·`set -E` 동작은 첫 실행 전까지 미검증.
