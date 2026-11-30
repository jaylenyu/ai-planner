# backend-spring 배포 / 롤백 메모

이 문서는 저장소에 있는 파일(Dockerfile, 워크플로, `infra/*.yml`)만 근거로 작성했다.
서버(`/srv/apps/ai-planner/compose.yml`, nginx, `.env`)는 저장소에 없으므로 추정하지 않고 "서버 확인 필요"로 표시한다.

## 1. 파일 구성

| 파일 | 역할 |
|---|---|
| `backend-spring/Dockerfile` | JDK21 빌드 → JRE21 alpine 런타임, non-root(uid 1001), 포트 4000, `HEALTHCHECK GET /health` |
| `backend-spring/Dockerfile.dockerignore` | 루트 컨텍스트 빌드용 ignore (BuildKit) |
| `.github/workflows/ci-spring.yml` | PR(`backend-spring/**`)에서 `./gradlew build` + Docker dry-run. job명 `Spring Build & Test`, `Spring Docker Build` |
| `.github/workflows/deploy-spring.yml` | **workflow_dispatch 전용, test 서버만 지원.** 자동 트리거 없음. `deploy=false`(기본)면 이미지 push까지만. 자세한 절차는 5절 |
| `infra/docker-compose.ai-planner.test-spring.yml` | test 서버용 Spring compose(backend 하나). 서버에 `compose.spring.yml` 로 복사됨 |
| `.github/scripts/smoke-plan-generate.sh` | JVM 컨테이너용 스모크(psql + openssl HS256 + wget) |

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
GitHub Actions > "Deploy Spring Backend (test, manual only)" > Run workflow. 입력:

| 입력 | 값 | 동작 |
|---|---|---|
| `target` | `test` 만 허용 | `prod` 선택 시 첫 스텝(Guard target)에서 오류로 즉시 실패 |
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
- [ ] prod 전환 시: `/srv/apps/ai-planner/compose.yml` 내용, 관리자 seed(`SEED_*`) 대체 방식, `deploy.yml` 자동 트리거(`backend/**` push) 가 `backend-spring/**` 에 반응하지 않는 점에 따른 배포 워크플로 결정. prod 는 이 워크플로가 지원하지 않는다.
