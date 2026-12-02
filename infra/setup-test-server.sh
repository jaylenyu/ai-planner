#!/usr/bin/env bash
# EC2에서 1회 실행하는 test 서버 초기 설정 스크립트 (사용자가 직접 실행. 이 저장소의 CI 는 실행하지 않는다)
#
# 실행 예 (호스트는 변수로 지정. 공개 저장소에 서버 IP 를 적지 않는다):
#   scp .env.test.template "$EC2_USER@$EC2_HOST:/tmp/env.test.template"
#   ssh "$EC2_USER@$EC2_HOST" 'TEST_ENV_TEMPLATE=/tmp/env.test.template TEST_DATABASE_URL=postgresql://<test_role>:<pw>@postgres:5432/aiplanner_test bash -s' < infra/setup-test-server.sh
#
# 중요: prod .env 를 복사하지 않는다. test 는 prod 와 JWT_SECRET/AWS_*/TOSS_*/SEED_*/DB 비밀번호를 공유하면 안 된다.
#       .env 는 .env.test.template 에서 만들고, 비밀 값은 직접 채운다(docs/security/test-isolation.md 의 변수 목록 참고).
#       필수 TEST_* 값은 GitHub Secrets(deploy-test.yml)가 배포 때 .env 에 기록한다.
set -euo pipefail

STACK_DIR=/srv/apps/ai-planner-test
PROD_ENV=/srv/apps/ai-planner/.env
TEST_ENV=$STACK_DIR/.env
TEST_HOST_DOMAIN="${TEST_HOST_DOMAIN:-test.date-planner.us}"

echo "=== [1] 디렉터리 생성 ==="
sudo mkdir -p "$STACK_DIR"
sudo chown "$(whoami)":"$(whoami)" "$STACK_DIR"
mkdir -p "$STACK_DIR/secrets"
chmod 700 "$STACK_DIR/secrets"

echo "=== [2] test .env 준비 (prod .env 복사 금지) ==="
if [ ! -f "$TEST_ENV" ]; then
  if [ -n "${TEST_ENV_TEMPLATE:-}" ] && [ -f "$TEST_ENV_TEMPLATE" ]; then
    (umask 077; cp "$TEST_ENV_TEMPLATE" "$TEST_ENV")
    echo "템플릿에서 생성: $TEST_ENV (비밀 값은 비어 있다. 직접 채우거나 deploy-test.yml 이 TEST_* 시크릿으로 채운다)"
  else
    echo "ERROR: $TEST_ENV 가 없고 TEST_ENV_TEMPLATE 도 지정되지 않았습니다." >&2
    echo "       저장소의 .env.test.template 을 서버로 복사한 뒤 TEST_ENV_TEMPLATE=<경로> 로 다시 실행하세요." >&2
    exit 1
  fi
fi
chmod 600 "$TEST_ENV"

if [ -z "${TEST_DATABASE_URL:-}" ]; then
  echo "ERROR: TEST_DATABASE_URL 환경변수를 설정한 뒤 다시 실행하세요 (prod 와 다른 전용 DB 롤 사용)." >&2
  exit 1
fi

# 안전장치: test 가 prod 와 같은 DB 자격증명을 쓰면 중단한다(값은 출력하지 않는다)
if [ -f "$PROD_ENV" ]; then
  prod_db=$(grep -m1 '^DATABASE_URL=' "$PROD_ENV" | cut -d= -f2- || true)
  if [ -n "$prod_db" ] && [ "$prod_db" = "$TEST_DATABASE_URL" ]; then
    echo "ERROR: TEST_DATABASE_URL 이 prod DATABASE_URL 과 같습니다. test 전용 롤/비밀번호를 사용하세요." >&2
    exit 1
  fi
fi

# 값은 sed 패턴 구분자/특수문자 영향을 받지 않도록 awk(ENVIRON)로 기록한다
set_env() {
  local key="$1" value="$2" tmp="${TEST_ENV}.tmp"
  UPSERT_KEY="$key" UPSERT_VALUE="$value" awk -F= '
    BEGIN { found = 0; key = ENVIRON["UPSERT_KEY"]; value = ENVIRON["UPSERT_VALUE"] }
    $1 == key { print key "=" value; found = 1; next }
    { print }
    END { if (!found) print key "=" value }
  ' "$TEST_ENV" > "$tmp"
  mv "$tmp" "$TEST_ENV"
}

set_env DATABASE_URL "$TEST_DATABASE_URL"
set_env APP_URL "https://${TEST_HOST_DOMAIN}"
set_env FRONTEND_URL "https://${TEST_HOST_DOMAIN}"
set_env CORS_ORIGIN "https://${TEST_HOST_DOMAIN}"
set_env GOOGLE_CALLBACK_URL "https://${TEST_HOST_DOMAIN}/api/auth/google/callback"
set_env KAKAO_CALLBACK_URL "https://${TEST_HOST_DOMAIN}/api/auth/kakao/callback"
set_env NAVER_CALLBACK_URL "https://${TEST_HOST_DOMAIN}/api/auth/naver/callback"
set_env CLOUDWATCH_LOG_GROUP_BACKEND /ai-planner-test/backend
set_env CLOUDWATCH_LOG_GROUP_FRONTEND /ai-planner-test/frontend
set_env SENTRY_ENVIRONMENT test
set_env SCHEDULER_ENABLED false
set_env ADMIN_PUBLIC_LOGIN_ENABLED false
chmod 600 "$TEST_ENV"
echo ".env 준비 완료: $TEST_ENV"
echo "  직접 채울 비밀(test 전용 값): JWT_SECRET AWS_* TOSS_* EMAIL_* (미리 채우지 않으면 deploy-test.yml 이 TEST_* 시크릿으로 채움)"

echo "=== [3] test DB/롤 생성 (aiplanner_test, 전용 롤) ==="
TEST_DB_AUTHORITY=${TEST_DATABASE_URL#*://}
TEST_DB_CREDENTIALS=${TEST_DB_AUTHORITY%%@*}
TEST_DB_HOST_PATH=${TEST_DB_AUTHORITY#*@}
TEST_DB_USER=${TEST_DB_CREDENTIALS%%:*}
TEST_DB_PASSWORD=${TEST_DB_CREDENTIALS#*:}
TEST_DB_NAME_WITH_QUERY=${TEST_DB_HOST_PATH#*/}
TEST_DB_NAME=${TEST_DB_NAME_WITH_QUERY%%\?*}

# 관리 롤은 postgres 컨테이너의 POSTGRES_USER 를 컨테이너 안에서 읽어 쓴다. SQL(비밀번호 포함)은 stdin 으로 전달한다(프로세스 인자 노출 방지).
pw_escaped=${TEST_DB_PASSWORD//\'/\'\'}
docker exec -i ai-planner-postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres' <<SQL
DO \$\$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${TEST_DB_USER}') THEN
    CREATE ROLE "${TEST_DB_USER}" LOGIN PASSWORD '${pw_escaped}';
  END IF;
END
\$\$;
SELECT 'CREATE DATABASE "${TEST_DB_NAME}" OWNER "${TEST_DB_USER}"'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = '${TEST_DB_NAME}')\gexec
-- test 롤이 prod DB 에 접속하지 못하게 한다(DB 이름은 서버의 실제 prod DB 이름으로 바꿔 실행: REVOKE CONNECT ON DATABASE <prod_db> FROM "${TEST_DB_USER}")
SQL
echo "롤 ${TEST_DB_USER} / DB ${TEST_DB_NAME} 준비 완료. prod DB 접근 차단(REVOKE CONNECT)은 docs/security/test-isolation.md 참고."

echo "=== [4] compose.yml ==="
echo "compose.yml 은 deploy-test.yml 이 infra/docker-compose.ai-planner.test.yml 을 $STACK_DIR/compose.yml 로 배포한다(수동 링크 불필요)."

echo ""
echo "=== 초기 설정 완료 ==="
echo "다음 단계:"
echo "  1. GitHub Secrets 에 TEST_* 등록 (docs/security/user-checklist.md)"
echo "  2. nginx test server block 추가 후 reload (infra/nginx-test-server-block.conf), certbot 으로 인증서 발급"
echo "  3. DNS 콘솔에서 ${TEST_HOST_DOMAIN} A 레코드 -> 서버 공인 IP"
echo "  4. Google OAuth 콘솔에 https://${TEST_HOST_DOMAIN}/api/auth/google/callback redirect URI 추가"
echo "  5. Actions > 'Deploy Canary (manual)' 로 이미지 빌드 후 'Deploy to Test (manual)' 실행 (둘 다 confirm 입력 필요)"
