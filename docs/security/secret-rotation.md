# 시크릿 로테이션 절차

원칙: 새 값 준비 -> GitHub Secrets 갱신 -> 배포(또는 서버 .env 갱신) -> 확인 -> 이전 값 폐기 순서. 값은 채팅/이슈/로그에 붙여넣지 않는다. 서버 `.env` 는 600 권한을 유지한다.

서버 `.env` 값은 deploy.yml 의 "Update env file" 단계가 시크릿에서 덮어쓴다(비어 있지 않은 선택 항목은 보존). 따라서 **GitHub Secret 을 먼저 바꾸고 배포하는 것이 기본 경로**다. 코드 변경이 없어도 배포를 일으키려면 `.github/workflows/deploy.yml` 에 의미 없는 변경이 필요하므로, 급할 때는 서버 `.env` 를 직접 고친 뒤 백엔드 컨테이너만 재생성한다(아래 "서버에서 직접").

```sh
# 서버에서 직접(현재 이미지 유지). BACKEND_IMAGE 를 지정하지 않으면 :latest 로 바뀐다.
cd /srv/apps/ai-planner
BACKEND_IMAGE=$(docker inspect --format '{{.Config.Image}}' ai-planner-backend) \
  docker compose -f compose.yml --env-file .env up -d --no-build --no-deps --pull never --force-recreate backend
```

## JWT_SECRET

영향: 서명 키를 바꾸면 **모든 발급 토큰(access/refresh/admin)이 무효**가 되어 전원 재로그인한다. 주기적 로테이션은 사용자 영향이 있으므로 유출 의심 시에만 한다(정기는 연 1회, 공지 후).

1. 새 값 생성: `openssl rand -base64 48`
2. 백엔드와 프론트(admin BFF 가 `JWT_SECRET` 을 읽는다)가 **같은 값**을 써야 한다. 서버 `.env` 한 곳에서 둘 다 읽으므로 한 번에 바뀐다.
3. 서버 .env 의 `JWT_SECRET` 교체 후 backend, frontend 컨테이너 재생성.
4. 확인: 기존 토큰으로 `/api/plan/list` 가 401, 새 로그인 후 200.
5. DB 의 refresh 토큰 테이블은 비워도 된다(서명이 이미 무효). 필요 시 인시던트 runbook 의 "전체 세션 폐기" 참고.
- test 는 `TEST_JWT_SECRET` 을 별도로 관리한다(prod 와 같은 값 금지).

## Toss Payments (`TOSS_SECRET_KEY`, `TOSS_WEBHOOK_SECRET`, 클라이언트 키)

1. Toss 개발자센터에서 시크릿 키 재발급(재발급하면 이전 키는 즉시/유예 후 무효 — 콘솔 안내 확인).
2. `TOSS_SECRET_KEY`, 필요 시 `TOSS_WEBHOOK_SECRET` 갱신 -> 배포.
3. 클라이언트 키(`NEXT_PUBLIC_TOSS_CLIENT_KEY`)는 이미지에 구워지므로 프론트 이미지 재빌드(배포)가 필요하다.
4. 확인: 결제창 진입, 테스트 승인(가능하면 test 키로 먼저). 웹훅 URL 에 새 시크릿/검증 설정 반영.
5. test 는 `TEST_TOSS_*`(테스트 키) 만 사용.

## AWS 키 (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`)

권장: 정적 키를 없애고 EC2 인스턴스 역할로 전환(`user-checklist.md` C). 키를 유지하는 동안의 로테이션:
1. IAM 사용자에 **두 번째 액세스 키** 생성(최대 2개).
2. GitHub Secrets(`AWS_*`) 갱신 -> 배포(서버 .env 갱신).
3. CloudWatch 로그/admin 비용 조회가 새 키로 동작하는지 확인(`docker logs` 에 AccessDenied/InvalidClientTokenId 없음).
4. 이전 키를 비활성화(Deactivate) -> 하루 관찰 -> 삭제.
5. 유출 시: 먼저 키 비활성화, 그다음 CloudTrail 에서 사용 내역 확인.

## SSH 키 (`EC2_SSH_KEY`)

1. 새 키쌍 생성: `ssh-keygen -t ed25519 -f deploy_key -C "gha-deploy-$(date +%F)"` (패스프레이즈 없음, 배포 전용).
2. 서버 `~/.ssh/authorized_keys` 에 **새 공개키 추가**(이전 키는 아직 유지).
3. GitHub Secret `EC2_SSH_KEY` 를 새 개인키로 교체. 로컬의 개인키 파일은 삭제.
4. 배포(또는 `Rollback`/`Deploy to Test` dry 실행)로 접속 확인.
5. 서버에서 이전 공개키 제거.
- 호스트 키가 바뀐 경우(서버 재설치)에는 `EC2_HOST_FINGERPRINT` 도 갱신.

## 관리자 seed (`SEED_ADMIN_*`, `SEED_PUBLIC_ADMIN_*`)

- seed 는 **계정이 없을 때만 생성**한다. 기존 계정 비밀번호는 시크릿을 바꿔도 바뀌지 않는다.
- 관리자 비밀번호 변경: 관리자 UI/비밀번호 재설정으로 바꾸거나, DB 에서 BCrypt 해시를 직접 갱신(별도 판단). 그 뒤 GitHub Secret `SEED_ADMIN_PASSWORD` 도 같은 값으로 맞춰 두면 계정 재생성 시 일관된다.
- 계정을 새로 만들 때: Actions > `Seed Admin Accounts (manual, one-time)` (confirm=`SEED-ADMIN`). 실행 후 서버 .env 의 `SEED_ADMIN_*` 는 자동 제거된다.
- 공개 admin 계정(`SEED_PUBLIC_ADMIN_*`)은 공개 로그인 변수가 켜져 있는 동안 BFF 가 서버 env 에서 읽는다. 비밀번호를 바꾸면 DB 의 해당 계정 비밀번호와 GitHub Secret 을 함께 바꾸고 배포한다.

## 그 외 (같은 방식)

| 값 | 비고 |
|---|---|
| `SENTRY_AUTH_TOKEN` | Sentry 에서 토큰 재발급 -> Secret 갱신 -> 프론트 재빌드(빌드 때만 사용) |
| `EMAIL_PASS` | SMTP 제공자에서 재발급 -> Secret -> 배포 -> 이메일 인증 코드 발송 확인 |
| OAuth 클라이언트 시크릿(Google/Kakao/Naver) | 서버 .env 에만 있음. 콘솔에서 재발급 -> 서버 .env 수정 -> backend 재생성 -> 소셜 로그인 확인 |
| `POSTGRES_PASSWORD`/DB 롤 비밀번호 | `ALTER ROLE ... PASSWORD` + `.env` 의 `DATABASE_URL`/`POSTGRES_PASSWORD` 동시 변경, backend 재생성 |
| `GA4_SA_JSON` | GCP 에서 서비스 계정 키 재발급 -> Secret -> 배포 -> 이전 키 삭제 |

로테이션 후에는 `docs/security/incident-runbook.md` 의 확인 목록으로 이전 값이 쓰이지 않는지 점검한다.
