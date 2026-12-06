# 사용자가 직접 할 설정 체크리스트

코드로 바꿀 수 없는 GitHub/AWS/서버 설정이다. 위에서부터 우선순위 순서다. 완료한 항목은 체크한다.

## A. GitHub 저장소 설정

- [ ] **Environment `production` 생성**: Settings > Environments > New environment.
  - Required reviewers: 본인(1명 이상). 혼자라면 "Prevent self-review" 는 끄고 승인 클릭만 거치게 한다.
  - Deployment branches and tags: `Selected branches` -> `main` 만. (canary/기능 브랜치에서 수정한 워크플로가 prod 시크릿을 못 쓰게 하는 핵심 설정)
  - `deploy.yml`(deploy 잡), `rollback-prod.yml`, `seed-admin.yml` 이 이 환경을 사용한다. 환경이 없어도 GitHub 이 자동 생성하지만 **보호 규칙이 없으면 승인 없이 바로 실행**된다.
- [ ] **시크릿 `EC2_HOST_FINGERPRINT` 등록**: SSH 호스트 키 검증이 켜진다. 비어 있으면 액션은 검증을 생략한다(기존 동작과 호환).
  ```sh
  # 로컬에서: 서버의 호스트 키 핑거프린트(SHA256:... 형식 그대로 값으로 등록)
  ssh-keyscan -t ed25519 <EC2_HOST> 2>/dev/null | ssh-keygen -lf - | awk '{print $2}'
  ```
  서버에서 직접 확인하려면 `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` 결과의 두 번째 열을 쓴다. 서버 재설치/키 교체 후에는 값을 갱신해야 배포가 통과한다.
- [ ] **저장소 변수(Settings > Secrets and variables > Actions > Variables)**
  | 변수 | 값 | 미설정 시 |
  |---|---|---|
  | `ADMIN_PUBLIC_LOGIN_ENABLED` | 기본 설정하지 않음(꺼짐). 마스킹 배포 후 `true` | 공개 admin 로그인 꺼짐(빌드 인자·서버 env 모두 false) |
  | `NEXT_PUBLIC_TURNSTILE_SITE_KEY` | Turnstile 사이트 키(공개 값) | 빈 값 |
  | `NEXT_PUBLIC_SITE_URL` | `https://date-planner.us` | 빈 값 |
  | `REQUIRE_PUBLIC_ENV` | 위 키/URL 설정 후 `1` | `0`(필수 값 검사 안 함, 현재 배포 안 막힘) |
  | `TEST_NEXT_PUBLIC_TURNSTILE_SITE_KEY`, `TEST_NEXT_PUBLIC_SITE_URL` | (선택) test 빌드용 | 빈 값 / `https://test.date-planner.us` |
- [ ] **test 전용 시크릿 `TEST_*` 등록**(test 를 다시 켜기 전에만 필요. 없으면 `Deploy to Test` 가 서버 접속 전에 실패한다)
  - 필수: `TEST_JWT_SECRET`, `TEST_AWS_REGION`, `TEST_AWS_ACCESS_KEY_ID`, `TEST_AWS_SECRET_ACCESS_KEY`, `TEST_TOSS_SECRET_KEY`(Toss 테스트 키), `TEST_TOSS_WEBHOOK_SECRET`, `TEST_EMAIL_HOST`, `TEST_EMAIL_PORT`, `TEST_EMAIL_USER`, `TEST_EMAIL_PASS`, `TEST_EMAIL_FROM`
  - 선택: `TEST_NEXT_PUBLIC_NAVER_MAP_CLIENT_ID`, `TEST_NEXT_PUBLIC_TOSS_CLIENT_KEY`, `TEST_NEXT_PUBLIC_SENTRY_DSN`, `TEST_NEXT_PUBLIC_GA_MEASUREMENT_ID`, `TEST_SENTRY_DSN`, `TEST_GA4_PROPERTY_ID`, `TEST_GA4_SA_JSON`
  - `TEST_AWS_*` 는 `/ai-planner-test/*` 로그 그룹에만 쓰기 가능한 별도 IAM 사용자/역할 키로 만든다(`iam-policies.json` 참고).
- [ ] **Dependabot**: Settings > Advanced Security 에서 Dependabot alerts, Dependabot security updates, Secret scanning(+push protection) 켜기. `.github/dependabot.yml` 은 코드로 추가됨(주간).
- [ ] **외부 기여자 워크플로 승인**: Settings > Actions > General > "Fork pull request workflows from outside collaborators" -> `Require approval for all outside collaborators`.
- [ ] **Workflow permissions**: Settings > Actions > General > Workflow permissions 를 `Read repository contents and packages permissions` 로, "Allow GitHub Actions to create and approve pull requests" 는 끈다. (워크플로는 이미 최소 권한을 명시함)
- [ ] **main 브랜치 보호(승인 1명)**: Settings > Branches > main — PR 필수, 승인 1명, `Require review from Code Owners`(`.github/CODEOWNERS` 사용), 필수 체크(CI, CodeQL), force-push/삭제 금지. (canary 보호는 하지 않기로 결정했다. 대신 canary/test 배포는 수동 + confirm 이고, prod 는 main + Environment 승인으로만 간다.)
- [ ] **Actions 허용 목록**(선택): Settings > Actions > General > "Allow select actions" + "Require actions to be pinned to a full-length commit SHA".
- [ ] **CodeQL**: 첫 실행 후 Security > Code scanning 에서 결과 확인. 기본 설정(default setup)을 켜 두었다면 중복되므로 끈다.
- [ ] **GHCR 패키지 가시성 확인**: 이미지에 시크릿이 없어야 하며(`.dockerignore` 로 .env 제외), private 이 필요하면 패키지 설정에서 변경.

## B. 마스킹 배포 후 공개 admin 재활성 절차

1. S2(백엔드 마스킹 구현)가 main 에 배포되고 응답에 원문이 없음을 확인한다.
2. `SEED_PUBLIC_ADMIN_EMAIL`, `SEED_PUBLIC_ADMIN_PASSWORD` 시크릿이 있는지 확인한다.
3. Settings > Variables 에 `ADMIN_PUBLIC_LOGIN_ENABLED=true` 추가.
4. main 에서 `backend/**` 또는 `frontend/**` 가 바뀌는 배포를 한 번 실행한다(빌드 인자 `NEXT_PUBLIC_ADMIN_PUBLIC_LOGIN_ENABLED` 가 이미지에 구워지므로 **프론트 이미지 재빌드가 필요**하다). 서버 .env 에는 `ADMIN_PUBLIC_LOGIN_ENABLED=true` 와 `SEED_PUBLIC_ADMIN_*` 가 기록된다.
5. 공개 계정이 DB 에 없으면 Actions > `Seed Admin Accounts (manual, one-time)` 를 실행한다(`confirm=SEED-ADMIN`).
6. 다시 끄려면 변수를 삭제하거나 `false` 로 바꾸고 재배포한다(서버 .env 의 `SEED_PUBLIC_ADMIN_*` 도 배포가 제거한다).

## C. AWS

- [ ] 정적 키(`AWS_ACCESS_KEY_ID/SECRET`)를 EC2 **인스턴스 역할**로 대체하고 `iam-policies.json` 의 최소 권한 정책을 연결한다. 전환 후 GitHub/서버 .env 의 키를 삭제한다.
- [ ] 백업용 별도 계정(또는 최소한 별도 버킷): 버전 관리, 수명 주기(예: 30일), 퍼블릭 액세스 차단, `backup-writer` 정책만 서버에 부여.
- [ ] CloudWatch 알람: 로그인 실패/403/429 급증, 컨테이너 재시작.

## D. 서버(EC2)

- [ ] **보안그룹**: 22 는 본인 IP 만, 4100/3100(test 호스트 포트)은 인터넷에 열지 않는다(compose 가 이미 `127.0.0.1` 바인딩이지만 이중 방어), 80/443 만 공개. Postgres 5432 는 호스트에 공개하지 않는다(현재 compose 는 포트 미공개).
- [ ] **nginx**: `infra/nginx/` 전체(레이트 리밋, X-Forwarded-For 덮어쓰기, HSTS 단일 출처 포함)를 서버 `/srv/infra/nginx/` 에 반영(`nginx -t` 후 reload). 순서와 확인 방법은 `docs/ops/lightsail-migration.md`. 엔드포인트 경로 정규식(`infra/nginx/snippets/rate-limit.conf`)은 실제 컨트롤러 경로와 대조한다.
- [ ] **백업 cron**: `infra/server/bootstrap.sh` 가 `pg-backup.timer`(systemd, 매일, 7일 보관)를 설치한다. 오프사이트 업로드는 `infra/backup/pg-backup.sh` 헤더의 선택 절차 참고. 분기마다 복구 리허설.
- [ ] `.env` 권한 600, 소유자 배포 사용자(`stat -c '%a %U' /srv/apps/ai-planner/.env`). `/srv/apps/ai-planner-test/.env` 도 동일.
- [ ] **배포 전용 SSH 키**: 배포용 키를 로컬 접속 키와 별도로 만들어 `EC2_SSH_KEY` 에 등록하고, `authorized_keys` 항목에 `no-agent-forwarding,no-port-forwarding,no-X11-forwarding` 옵션을 붙인다. GitHub Actions 는 발신 IP 가 고정이 아니라 `from=` 제한은 못 쓰고, `command=` 제한은 ssh-action 의 스크립트 전달 방식과 충돌하므로 권장하지 않는다.
- [ ] **test 분리**(test 를 다시 켜기 전): `test-isolation.md` 의 DB 롤 분리와 prod DB `REVOKE CONNECT`.
- [ ] 서버 `cp -n compose.yml compose.nestjs.yml` 등 기존 롤백 준비물은 유지.

## E. 새로 생긴 시크릿/변수 요약

| 이름 | 종류 | 용도 | 미설정 시 |
|---|---|---|---|
| `EC2_HOST_FINGERPRINT` | secret | SSH 호스트 키 검증 | 검증 생략(기존 동작) |
| `ADMIN_PUBLIC_LOGIN_ENABLED` | variable | 공개 admin 로그인 | 꺼짐 |
| `NEXT_PUBLIC_TURNSTILE_SITE_KEY` / `NEXT_PUBLIC_SITE_URL` / `REQUIRE_PUBLIC_ENV` | variable | 프론트 빌드 인자 | 빈 값 / 빈 값 / 0 |
| `TEST_*` (위 목록) | secret | test 스택 전용 | 필수 항목이 없으면 `Deploy to Test` 실패(폴백 없음). `Deploy Canary` 의 선택 항목은 빈 값 |
