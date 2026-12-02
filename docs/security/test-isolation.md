# test 스택 분리

test 스택(`infra/docker-compose.ai-planner.test.yml`, 배포는 수동 `Deploy to Test (manual)`)은 평소 **정지 상태**가 의도다. 다시 켜기 전에 아래를 끝낸다.

## 코드로 이미 적용된 것

| 항목 | 내용 |
|---|---|
| 자동 배포 차단 | `canary.yml`/`deploy-test.yml` 모두 `workflow_dispatch` + `confirm` 입력 + `refs/heads/canary` 에서만 |
| 시크릿 분리 | test 배포는 `TEST_*` 시크릿만 사용. 필수 항목이 비어 있으면 서버 접속 전에 실패(prod 값/서버의 prod .env 로 폴백하지 않음) |
| prod 비밀 잔재 탐지 | 배포 중 test .env 의 `JWT_SECRET/AWS_*/TOSS_*/DATABASE_URL/REDIS_PASSWORD` 가 prod .env 와 같으면 실패(값은 출력하지 않음) |
| seed 자격증명 제거 | test .env 에서 `SEED_*` 삭제, `ADMIN_PUBLIC_LOGIN_ENABLED=false` 고정 |
| 포트 | `127.0.0.1:4100:4000`, `127.0.0.1:3100:3000` (외부 직접 접근 불가) |
| 하드닝 선적용 | test 컨테이너에 `read_only`, `tmpfs`, `cap_drop: [ALL]`, `no-new-privileges`, `pids_limit` |
| 초기 설정 스크립트 | `infra/setup-test-server.sh` 가 prod .env 를 복사하지 않고 템플릿에서 생성, 전용 DB 롤 생성 |

## 서버 작업이 필요한 것 (코드로 못 바꿈)

1. **DB 롤 분리**: test DB(`aiplanner_test`)는 전용 롤 소유여야 하고 그 롤은 prod DB 에 접속하지 못해야 한다.
   ```sql
   -- 관리 롤로 접속해 실행. <prod_db> 는 실제 prod DB 이름
   REVOKE CONNECT ON DATABASE <prod_db> FROM PUBLIC;
   GRANT CONNECT ON DATABASE <prod_db> TO <prod_role>;
   ```
   기존에 test 가 prod 롤/비밀번호로 접속하고 있었다면 `setup-test-server.sh` 로 전용 롤을 만들고 `TEST_DATABASE_URL`(서버 test .env 의 `DATABASE_URL`)을 교체한 뒤 prod 롤 비밀번호도 로테이션한다.
2. **네트워크 분리**: 현재 test 컨테이너는 prod 의 `ai-planner_app-net`(postgres 와 같은 네트워크)에 붙는다. 장기적으로 test 전용 postgres 와 전용 네트워크로 분리한다(메모리 여유가 생길 때). 그 전까지는 위 1번(롤 분리)이 유일한 DB 경계다.
3. **test 도메인 접근 제한**: nginx test server 블록에 basic auth 또는 `allow <본인 IP>; deny all;`.
4. **보안그룹**: 4100/3100 인터넷 차단 확인.
5. **test 전용 외부 계정**: Toss 테스트 키, 별도 AWS IAM(`/ai-planner-test/*` 로그 그룹만), 별도 Sentry 프로젝트/DSN 권장.

## test 에 필요한 환경 변수 목록 (`.env.test.template` 참고)

- 배포가 기록: `JWT_SECRET`, `AWS_REGION`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `TOSS_SECRET_KEY`, `TOSS_WEBHOOK_SECRET`, `EMAIL_*`(5개), (선택) `NEXT_PUBLIC_TOSS_CLIENT_KEY`, `NEXT_PUBLIC_SENTRY_DSN`, `SENTRY_DSN`, `GA4_PROPERTY_ID`
- `setup-test-server.sh` 가 기록: `DATABASE_URL`, `APP_URL`, `FRONTEND_URL`, `CORS_ORIGIN`, `*_CALLBACK_URL`, `CLOUDWATCH_LOG_GROUP_*`, `SENTRY_ENVIRONMENT`, `SCHEDULER_ENABLED=false`, `ADMIN_PUBLIC_LOGIN_ENABLED=false`
- 직접 채움: 소셜 OAuth ID/시크릿(test redirect URI 등록 필요), `OPENROUTER_API_KEY`, `KAKAO_REST_API_KEY`, `NAVER_SEARCH_*`, `TURNSTILE_SECRET_KEY`(Cloudflare 테스트 키 가능)

## 하드닝 적용 결과와 prod 적용 계획

test 에서 `read_only`/`tmpfs`/`cap_drop` 이 앱을 깨지 않는지 **실제로는 아직 검증하지 못했다**(서버 접근 금지). test 를 켤 때 다음을 확인하고, 문제가 없으면 같은 블록을 prod compose 에 옮긴다.
- backend: 기동/health, 로그 기록(CloudWatch), JVM CDS 아카이브 읽기(`/app/app.jsa` 는 읽기 전용이면 충분), `/tmp` 64MB 로 충분한지. 실패 시 `docker logs` 의 `Read-only file system` 경로를 tmpfs 에 추가.
- frontend: 페이지 렌더, `next/image` 최적화(`/app/.next/cache`), 로그인 후 admin BFF 호출. 실패 시 같은 방식으로 tmpfs 경로 추가.
- tmpfs 사용량은 컨테이너 `mem_limit` 에 포함되므로 t3.micro 에서 `docker stats` 로 확인.
