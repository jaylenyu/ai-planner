# backend-spring 배포 / 롤백 메모

이 문서는 저장소에 있는 파일(Dockerfile, 워크플로, `infra/*.yml`)만 근거로 작성했다.
서버(`/srv/apps/ai-planner/compose.yml`, nginx, `.env`)는 저장소에 없으므로 추정하지 않고 "서버 확인 필요"로 표시한다.

## 1. 파일 구성

| 파일 | 역할 |
|---|---|
| `backend-spring/Dockerfile` | JDK21 빌드 → JRE21 alpine 런타임, non-root(uid 1001), 포트 4000, `HEALTHCHECK GET /health` |
| `backend-spring/Dockerfile.dockerignore` | 루트 컨텍스트 빌드용 ignore (BuildKit) |
| `.github/workflows/ci-spring.yml` | PR(`backend-spring/**`)에서 `./gradlew build` + Docker dry-run. job명 `Spring Build & Test`, `Spring Docker Build` |
| `.github/workflows/deploy-spring.yml` | **workflow_dispatch 전용 초안.** 자동 트리거 없음. `deploy=false`(기본)면 이미지 push까지만 |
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
   - `deploy-spring.yml` 초안이 이 방식(rollback 태그 생성 → dangling만 prune → 최근 3개 유지)을 구현한다.
2. **배포 이미지에 불변 태그 사용**: compose의 backend `image`를 `${BACKEND_IMAGE:-ghcr.io/jaylenyu/ai-planner-backend:latest}` 처럼 변수화하고 `.env`의 `BACKEND_IMAGE`에 `:spring-<sha>`를 기록. 롤백은 `.env` 값을 이전 태그로 되돌리고 `docker compose up -d --no-build backend`. (`deploy-spring.yml` 초안은 `.env`의 `BACKEND_IMAGE`를 갱신한다.)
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

## 5. 서버 확인 필요 항목

- [ ] `/srv/apps/ai-planner/compose.yml` 실제 내용: backend 서비스명/`container_name`, `image` 참조 방식, `command`, 볼륨, `mem_limit`, healthcheck, `env_file`. (저장소의 `infra/docker-compose.ai-planner.prod.yml`과 동일한지 — `deploy.yml`이 이 파일을 `compose.yml`로 덮어쓰므로 저장소 파일이 원본일 가능성이 높으나 서버에서 확인)
- [ ] nginx upstream(`/srv/infra/nginx/conf.d/`): 컨테이너명/포트(4000) 가정이 유지되는지, 프록시 read timeout이 `/api/plan/generate` 소요시간에 충분한지, 헤더(`X-API-*`) 통과 여부.
- [ ] test 스택: test compose에 postgres가 없다. test 백엔드가 어느 Postgres 컨테이너/DB를 쓰는지(`DATABASE_URL`), `deploy-spring.yml`의 `postgres=ai-planner-postgres` 가정이 맞는지, 스택 디렉터리(`/srv/apps/ai-planner-test`)와 `.env` 위치.
- [ ] EC2 인스턴스 사양/가용 메모리: JVM 백엔드 한도를 얼마까지 줄 수 있는지(현재 backend 128m + postgres 160m + frontend + 기타). 상향 필요 시 비용 영향.
- [ ] 서버 `.env`의 `DATABASE_URL` 형식과 Spring의 JDBC 변환 호환, `JWT_SECRET` 존재, `GOOGLE_*`/`EMAIL_*`/`KAKAO_REST_API_KEY` 등 `deploy.yml`이 검증하는 키.
- [ ] GHCR 로그인/권한: 서버가 `ai-planner-backend:spring-*`, `rollback-*` 태그를 pull 가능한지, 서버 디스크 여유(이미지 여러 개 보존 시).
- [ ] 서버의 현재 Postgres 버전(compose상 `postgres:16-alpine`)과 Flyway `baseline-on-migrate` 적용 시 `_prisma_migrations`/`flyway_schema_history` 공존 동작, Prisma `migrate deploy`가 롤백 시 정상인지(test 서버에서 사전 검증).
- [ ] 관리자 seed(`SEED_*`) 대체 방식 결정 (Node 의존 제거 필요).
- [ ] 기존 `deploy.yml`의 자동 트리거(`backend/**` push)는 `backend-spring/**` 변경에 반응하지 않는다. 실제 전환(계획 11~12단계)에서 어떤 워크플로가 Spring 이미지를 `:latest`로 배포할지 결정 필요.
