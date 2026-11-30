#!/usr/bin/env bash
# NestJS vs Spring contract-diff harness.
#
#   ./run.sh            build + boot both stacks on empty DBs, seed, compare, tear down
#   ./run.sh up         build + boot only (leave running; state in out/state.env)
#   ./run.sh diff       reset DBs to the seed, restart both servers, run the comparison
#   ./run.sh down       stop servers and remove containers
#
# Safety: every external-integration env var is blanked (or points at 127.0.0.1:9), Docker
# containers publish only on 127.0.0.1. Nothing talks to OpenRouter/Naver/Kakao/Toss/
# Turnstile/SMTP/AWS/GA4/Sentry. No .env file is read.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
OUT="$HERE/out"
STATE="$OUT/state.env"
mkdir -p "$OUT"

JWT_SECRET_VALUE="contract-diff-secret-0123456789-abcdefghijklmnopqrstuvwxyz"
SEED_NOW="${SEED_NOW:-$(python3 -c 'import datetime;print((datetime.datetime.utcnow().replace(microsecond=123000)).strftime("%Y-%m-%d %H:%M:%S.%f")[:-3])')}"
DAILY_LIMIT=20

free_port() { python3 -c 'import socket;s=socket.socket();s.bind(("127.0.0.1",0));print(s.getsockname()[1]);s.close()'; }

load_state() { [ -f "$STATE" ] && source "$STATE" || true; }

# Environment shared by both servers: all outbound integrations disabled.
safe_env() {
  cat <<EOF
TZ=UTC
NODE_ENV=development
JWT_SECRET=$JWT_SECRET_VALUE
JWT_EXPIRES_IN=15m
LINK_TOKEN_SECRET=
FRONTEND_URL=http://localhost:3000
APP_URL=http://localhost:3000
CORS_ORIGIN=http://localhost:3000
DAILY_API_LIMIT=$DAILY_LIMIT
MONTHLY_API_BUDGET=1.5
SCHEDULER_ENABLED=false
# NestJS refuses to boot without a non-empty key. It is a dummy: the harness never sends a valid
# plan/generate|preview body, so no OpenRouter request can ever be made.
OPENROUTER_API_KEY=contract-diff-dummy-never-used
NAVER_SEARCH_CLIENT_ID=
NAVER_SEARCH_CLIENT_SECRET=
KAKAO_REST_API_KEY=
TOSS_SECRET_KEY=
NEXT_PUBLIC_TOSS_CLIENT_KEY=
TURNSTILE_SECRET_KEY=
EMAIL_HOST=
EMAIL_PORT=
EMAIL_USER=
EMAIL_PASS=
EMAIL_FROM=
SUPPORT_EMAIL=
AWS_REGION=
AWS_ACCESS_KEY_ID=
AWS_SECRET_ACCESS_KEY=
AWS_EC2_METADATA_DISABLED=true
AWS_SHARED_CREDENTIALS_FILE=/dev/null
AWS_CONFIG_FILE=/dev/null
GA4_PROPERTY_ID=
GA4_CLIENT_EMAIL=
GA4_PRIVATE_KEY=
GOOGLE_APPLICATION_CREDENTIALS=
SENTRY_DSN=
SENTRY_AUTH_TOKEN=
SENTRY_ORG=
SENTRY_PROJECT=
GOOGLE_CLIENT_ID=contract-diff-google
GOOGLE_CLIENT_SECRET=contract-diff-secret
GOOGLE_CALLBACK_URL=http://localhost:3000/api/auth/google/callback
KAKAO_CALLBACK_URL=http://localhost:3000/api/auth/kakao/callback
NAVER_CALLBACK_URL=http://localhost:3000/api/auth/naver/callback
KAKAO_CLIENT_ID=contract-diff-kakao
KAKAO_CLIENT_SECRET=contract-diff-secret
NAVER_CLIENT_ID=contract-diff-naver
NAVER_CLIENT_SECRET=contract-diff-secret
EOF
}

start_infra() {
  PG_NEST_PORT=$(free_port); PG_SPRING_PORT=$(free_port)
  REDIS_NEST_PORT=$(free_port); REDIS_SPRING_PORT=$(free_port)
  NEST_PORT=$(free_port); SPRING_PORT=$(free_port)
  SFX="$$"
  for spec in "nest:$PG_NEST_PORT" "spring:$PG_SPRING_PORT"; do
    n=${spec%%:*}; p=${spec##*:}
    docker run -d --rm --name "cd-pg-$n-$SFX" -e POSTGRES_PASSWORD=test -e POSTGRES_DB=app \
      -p "127.0.0.1:$p:5432" --tmpfs /var/lib/postgresql/data postgres:16-alpine >/dev/null
  done
  for spec in "nest:$REDIS_NEST_PORT" "spring:$REDIS_SPRING_PORT"; do
    n=${spec%%:*}; p=${spec##*:}
    docker run -d --rm --name "cd-redis-$n-$SFX" -p "127.0.0.1:$p:6379" redis:7-alpine >/dev/null
  done
  cat > "$STATE" <<EOF
SFX=$SFX
PG_NEST_PORT=$PG_NEST_PORT
PG_SPRING_PORT=$PG_SPRING_PORT
REDIS_NEST_PORT=$REDIS_NEST_PORT
REDIS_SPRING_PORT=$REDIS_SPRING_PORT
NEST_PORT=$NEST_PORT
SPRING_PORT=$SPRING_PORT
SEED_NOW="$SEED_NOW"
EOF
  for n in nest spring; do
    for _ in $(seq 1 60); do
      docker exec "cd-pg-$n-$SFX" pg_isready -U postgres -d app >/dev/null 2>&1 && break; sleep 1
    done
    for _ in $(seq 1 30); do
      docker exec "cd-redis-$n-$SFX" redis-cli ping >/dev/null 2>&1 && break; sleep 1
    done
  done
}

psql_in() { # psql_in <nest|spring> [args...]
  local n=$1; shift
  docker exec -i "cd-pg-$n-$SFX" psql -U postgres -d app -v ON_ERROR_STOP=1 -q "$@"
}

stop_servers() {
  for f in nest spring; do
    if [ -f "$OUT/$f.pid" ]; then
      pid=$(cat "$OUT/$f.pid"); kill "$pid" 2>/dev/null || true
      for _ in $(seq 1 20); do kill -0 "$pid" 2>/dev/null || break; sleep 0.5; done
      kill -9 "$pid" 2>/dev/null || true
      rm -f "$OUT/$f.pid"
    fi
  done
}

wait_http() { # wait_http <port> <name>
  for _ in $(seq 1 120); do
    code=$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$1/health" || true)
    [ "$code" = "200" ] && return 0; sleep 1
  done
  echo "$2 did not become healthy; see $OUT/$2.log" >&2; return 1
}

build_nest() {
  echo "== build NestJS"
  (cd "$REPO/backend" && { [ -d node_modules ] || npm ci --no-audit --no-fund; } \
     && { [ -d node_modules/.prisma/client ] || npx prisma generate; } && npx nest build) >"$OUT/build-nest.log" 2>&1 \
     || { tail -20 "$OUT/build-nest.log"; exit 1; }
}

build_spring() {
  echo "== build Spring (bootJar)"
  (cd "$REPO/backend-spring" && ./gradlew bootJar -x test --console=plain -q) >"$OUT/build-spring.log" 2>&1 \
     || { tail -20 "$OUT/build-spring.log"; exit 1; }
}

build_all() { build_nest; build_spring; }

start_nest() {
  # cwd = $OUT so dotenv/ConfigModule can never pick up a stray .env file.
  ( cd "$OUT"; env -i PATH="$PATH" HOME="$OUT" $(safe_env | grep -v '^#' | tr '\n' ' ') \
      DATABASE_URL="postgresql://postgres:test@127.0.0.1:$PG_NEST_PORT/app" \
      REDIS_HOST="${CD_REDIS_HOST-127.0.0.1}" REDIS_PORT=$REDIS_NEST_PORT PORT=$NEST_PORT \
      nohup node "$REPO/backend/dist/src/main.js" >"$OUT/nest.log" 2>&1 & echo $! >"$OUT/nest.pid" )
}

start_spring() {
  local jar; jar=$(ls "$REPO"/backend-spring/build/libs/*.jar | grep -v plain | head -1)
  ( cd "$OUT"; env -i PATH="$PATH" HOME="$OUT" $(safe_env | grep -v '^#' | tr '\n' ' ') \
      DATABASE_URL="postgresql://postgres:test@127.0.0.1:$PG_SPRING_PORT/app" \
      REDIS_HOST="${CD_REDIS_HOST-127.0.0.1}" REDIS_PORT=$REDIS_SPRING_PORT PORT=$SPRING_PORT \
      nohup java -Xmx512m -Duser.timezone=UTC -jar "$jar" >"$OUT/spring.log" 2>&1 & echo $! >"$OUT/spring.pid" )
}

# First boot on EMPTY databases: Prisma migrate deploy (Nest) / Flyway V1 + ddl validate (Spring).
first_boot_schema() {
  echo "== schema: prisma migrate deploy (NestJS DB)"
  (cd "$REPO/backend" && env -i PATH="$PATH" HOME="$OUT" \
     DATABASE_URL="postgresql://postgres:test@127.0.0.1:$PG_NEST_PORT/app" npx prisma migrate deploy) >"$OUT/prisma-migrate.log" 2>&1 \
     || { tail -20 "$OUT/prisma-migrate.log"; exit 1; }
  echo "== schema: Flyway baseline via first Spring boot (empty DB)"
  start_spring
  wait_http "$SPRING_PORT" spring
  stop_servers
  # Schema parity (informational): compare pg_dump of both schemas.
  for n in nest spring; do
    docker exec "cd-pg-$n-$SFX" pg_dump -U postgres -d app --schema-only --no-owner --no-privileges \
      | grep -v '^--' | grep -v '^$' | grep -v '_prisma_migrations\|flyway_schema_history' >"$OUT/schema-$n.sql" || true
  done
}

reset_and_seed() {
  for n in nest spring; do
    psql_in "$n" -c "SET client_min_messages=warning; DO \$\$ DECLARE r record; BEGIN FOR r IN SELECT tablename FROM pg_tables WHERE schemaname='public' AND tablename NOT IN ('_prisma_migrations','flyway_schema_history') LOOP EXECUTE 'TRUNCATE TABLE ' || quote_ident(r.tablename) || ' CASCADE'; END LOOP; END \$\$;"
    psql_in "$n" -v now="$SEED_NOW" <"$HERE/seed.sql"
    docker exec "cd-redis-$n-$SFX" redis-cli flushall >/dev/null
  done
}

boot_servers() {
  start_nest; start_spring
  wait_http "$NEST_PORT" nest
  wait_http "$SPRING_PORT" spring
}

do_up() {
  start_infra
  build_all
  first_boot_schema
  reset_and_seed
  boot_servers
  echo "up: nest=$NEST_PORT spring=$SPRING_PORT (state: $STATE)"
}

do_diff() {
  load_state
  stop_servers
  build_spring
  reset_and_seed
  boot_servers
  python3 "$HERE/diff.py" --nest "http://127.0.0.1:$NEST_PORT" --spring "http://127.0.0.1:$SPRING_PORT" \
    --secret "$JWT_SECRET_VALUE" --pg-nest "cd-pg-nest-$SFX" --pg-spring "cd-pg-spring-$SFX" --redis-nest "cd-redis-nest-$SFX" --redis-spring "cd-redis-spring-$SFX" \
    --seed-now "$SEED_NOW" --daily-limit "$DAILY_LIMIT" --out "$OUT" "$@"
}

do_down() {
  load_state
  stop_servers
  for n in pg-nest pg-spring redis-nest redis-spring; do
    docker rm -f "cd-$n-${SFX:-none}" >/dev/null 2>&1 || true
  done
  rm -f "$STATE"
}

cmd="${1:-all}"; shift || true
case "$cmd" in
  up) do_up ;;
  diff) do_diff "$@" ;;
  down) do_down ;;
  all)
    trap 'do_down' EXIT
    do_up
    do_diff "$@"
    ;;
  *) echo "usage: $0 [all|up|diff|down]"; exit 2 ;;
esac
