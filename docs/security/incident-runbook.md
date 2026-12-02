# 인시던트 대응 Runbook

모든 서버 명령은 `ssh` 로 접속해 `/srv/apps/ai-planner` 에서 실행한다. DB 접속: `docker exec -it ai-planner-postgres sh -c 'psql -U "$POSTGRES_USER" -d aiplanner'`. 테이블/컬럼 이름은 스키마(Flyway 마이그레이션)에서 확인한 뒤 실행한다(아래 SQL 은 형태 예시).

## 0. 공통 첫 10분

1. 상황 기록(시각, 증상, 의심 경로)을 메모한다. 로그는 삭제하지 않는다.
2. 확산 차단이 먼저, 원인 분석은 그다음.
3. 로그 보존: `docker logs --since 24h ai-planner-backend > /srv/backups/incident-$(date +%F)-backend.log` (권한 600).
4. 의심 IP 차단: nginx `deny <ip>;` 또는 보안그룹.

## 1. 토큰(JWT) 유출/세션 탈취 의심

**전체 refresh 폐기(전원 로그아웃)**
1. DB 의 refresh 토큰 저장소를 비운다(테이블명은 마이그레이션 확인):
   ```sql
   -- 예시: refresh 토큰 테이블 전체 삭제
   DELETE FROM "RefreshToken";
   ```
2. access 토큰은 만료(기본 15분)까지 유효하다. 즉시 무효화가 필요하면 `JWT_SECRET` 교체(`secret-rotation.md`). 교체하면 admin 세션 포함 전원이 로그아웃된다.
3. 확인: 기존 refresh 로 갱신 시 401.

**특정 사용자만**: 해당 사용자의 refresh 행 삭제 + 계정 정지(2번).

## 2. 계정 정지/복구

```sql
-- 정지(예시: 컬럼 isSuspended 가 있다)
UPDATE "User" SET "isSuspended" = true WHERE email = '<대상 이메일>';
DELETE FROM "RefreshToken" WHERE "userId" = (SELECT id FROM "User" WHERE email = '<대상 이메일>');
```
복구는 `isSuspended = false`. 관리자 계정이 침해된 경우: 비밀번호 변경 + refresh 삭제 + `JWT_SECRET` 교체 + 최근 admin 활동 로그 검토.

## 3. 시크릿 유출(저장소/로그/채팅)

1. 해당 시크릿을 **즉시 폐기/재발급**(`secret-rotation.md` 의 각 절). 먼저 외부 서비스 쪽에서 무효화한다.
2. git 이력에 들어갔다면 키가 이미 유출된 것으로 보고 로테이션이 우선이다(이력 삭제는 부가 조치).
3. AWS 키는 CloudTrail 로 사용 내역, Toss 는 결제 내역, Sentry/OAuth 는 접근 로그 확인.
4. GitHub 의 Secret scanning alert 가 있으면 닫기 전에 폐기 완료 여부를 기록.

## 4. 배포 롤백

- **백엔드**: Actions > `Rollback Prod Backend (manual only)` (confirm=`ROLLBACK-PROD`, `image_tag` 비우면 직전 이미지). main 에서만 실행되며 production Environment 승인이 필요하다.
  승인자가 없어 급할 때는 서버에서: 
  ```sh
  cd /srv/apps/ai-planner
  BACKEND_IMAGE=ghcr.io/<owner>/ai-planner-backend:<정상 sha> docker compose -f compose.yml --env-file .env up -d --no-build --no-deps backend
  ```
- **프론트**: 이전 sha 이미지로 `FRONTEND_IMAGE=ghcr.io/<owner>/ai-planner-frontend:<정상 sha> docker compose -f compose.yml --env-file .env up -d --no-build --no-deps --pull never frontend` (이미지가 로컬에 없으면 `docker pull` 먼저).
- DB 마이그레이션(Flyway)이 포함된 배포는 스키마 호환을 확인한다. 데이터 문제는 `/srv/backups/aiplanner-*.sql.gz`(배포 전 자동 백업) 또는 S3 백업으로 별도 DB 에 복원해 대조한 뒤 판단한다.
- NestJS 이미지 긴급 복구는 `backend/DEPLOY.md` 4.3 절.

## 5. 공개 admin 로그인에서 데이터 노출 의심

1. 저장소 변수 `ADMIN_PUBLIC_LOGIN_ENABLED` 를 삭제/false 로 하고 재배포(서버 .env 의 `SEED_PUBLIC_ADMIN_*` 도 제거됨). 급하면 서버 .env 에서 `ADMIN_PUBLIC_LOGIN_ENABLED=false` 로 바꾸고 frontend 재생성.
2. 공개 계정 비밀번호 교체 + refresh 삭제.
3. nginx 에서 `/api/admin/auth/public-login` 을 `return 403;` 으로 임시 차단.
4. 노출 범위(이메일/결제 정보 등)를 로그에서 추정하고 필요 시 영향 사용자에게 고지.

## 6. 서버 침해 의심

1. 보안그룹 22 를 본인 IP 만 허용 또는 일시 차단.
2. 침해 증거 보존 후, `EC2_SSH_KEY`/모든 시크릿/DB 비밀번호/JWT 를 로테이션.
3. `docker ps`, `docker images`(모르는 이미지), `crontab -l`, `~/.ssh/authorized_keys`, `last` 확인.
4. 필요하면 새 인스턴스에 compose + 최신 백업으로 재구성.

## 7. 종료 후

- 원인/영향/조치/재발 방지를 `docs/security/` 에 간단히 기록하고, 이 문서와 `user-checklist.md` 를 갱신한다.
