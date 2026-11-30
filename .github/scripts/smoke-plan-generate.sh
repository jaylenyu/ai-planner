#!/usr/bin/env bash
# Spring(JVM) 백엔드 컨테이너용 스모크 테스트 (서버에서 실행, 기존 node/prisma 의존 대체).
#
# 사용: smoke-plan-generate.sh <backend-container> <postgres-container>
# 환경변수:
#   SMOKE_STRICT=1  Kakao >= 1 로그 검사 포함 (운영 deploy.yml 기준, 기본값)
#   SMOKE_STRICT=0  Kakao 키 경고만 검사 (deploy-test.yml 기준)
#   PGUSER / PGDATABASE  미지정 시 백엔드 컨테이너의 DATABASE_URL에서 추출
#   SMOKE_MODE=generate  (기본) plan/generate 를 호출하는 기존 동작 (test 용)
#   SMOKE_MODE=readonly  읽기 전용 prod 스모크. plan/generate 및 로그 검사는 하지 않는다(DB 쓰기/외부 API 비용 방지).
#                        호스트에 curl 필요. 아래 환경변수는 readonly 에서만 사용:
#     SMOKE_BASE_URL       대상 URL. 미지정 시 백엔드 컨테이너 IP 로 http://<ip>:4000 구성
#     SMOKE_NETWORK        컨테이너 IP 를 읽을 네트워크 (기본 ai-planner_app-net)
#     SMOKE_PUBLIC_ORIGIN  OAuth redirect_uri 기대 origin (기본 https://date-planner.us)
#
# 전제: postgres 컨테이너에 psql, 백엔드 컨테이너에 printenv/wget(busybox) 존재, 호스트에 openssl.
set -euo pipefail

b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

# sign_jwt <secret> <sub> <email> -> HS256 JWT (유효 10분, 기존 expiresIn '10m'과 동일)
sign_jwt() {
  local secret="$1" sub="$2" email="$3" now exp header payload sig
  now=$(date +%s)
  exp=$((now + 600))
  header=$(printf '{"alg":"HS256","typ":"JWT"}' | b64url)
  payload=$(printf '{"sub":"%s","email":"%s","iat":%s,"exp":%s}' "$sub" "$email" "$now" "$exp" | b64url)
  sig=$(printf '%s.%s' "$header" "$payload" | openssl dgst -sha256 -hmac "$secret" -binary | b64url)
  printf '%s.%s.%s' "$header" "$payload" "$sig"
}

# ---- readonly 모드 ----
SMOKE_FAILS=0

smoke_expect() { # <label> <expected> <actual>
  if [ "$2" = "$3" ]; then
    echo "[smoke] PASS $1 ($3)"
  else
    echo "[smoke] FAIL $1: expected $2, got $3"
    SMOKE_FAILS=$((SMOKE_FAILS + 1))
  fi
}

http_code() { curl -s -o /dev/null -w '%{http_code}' --max-time 20 "$@" || true; }

# readonly_checks <backend-container> <token>
readonly_checks() {
  local backend="$1" token="$2"
  local base="${SMOKE_BASE_URL:-}" net="${SMOKE_NETWORK:-ai-planner_app-net}"
  local origin="${SMOKE_PUBLIC_ORIGIN:-https://date-planner.us}"
  local ip body headers code loc got want_enc want_raw p

  if [ -z "$base" ]; then
    ip=$(docker inspect -f "{{with index .NetworkSettings.Networks \"$net\"}}{{.IPAddress}}{{end}}" "$backend" 2>/dev/null || true)
    if [ -z "$ip" ]; then
      ip=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}} {{end}}' "$backend" | awk '{print $1}')
    fi
    if [ -z "$ip" ]; then
      echo "[smoke] FAIL: cannot determine container IP for $backend (set SMOKE_BASE_URL)"
      exit 1
    fi
    base="http://$ip:4000"
  fi
  echo "[smoke] readonly mode against $base (no plan/generate)"

  body=$(curl -s --max-time 20 "$base/api/version" || true)
  case "$body" in
    *java*) echo "[smoke] PASS /api/version contains java: $body" ;;
    *) echo "[smoke] FAIL /api/version does not contain java: $body"; SMOKE_FAILS=$((SMOKE_FAILS + 1)) ;;
  esac

  smoke_expect "GET /api/budget/limits" 200 "$(http_code "$base/api/budget/limits")"
  smoke_expect "GET /api/plan/list (no token)" 401 "$(http_code "$base/api/plan/list")"
  smoke_expect "GET /api/admin/summary (no token)" 401 "$(http_code "$base/api/admin/summary")"
  smoke_expect "GET /api/plan/list (user token)" 200 "$(http_code -H "Authorization: Bearer $token" "$base/api/plan/list")"
  smoke_expect "GET /api/subscription/status (user token)" 200 "$(http_code -H "Authorization: Bearer $token" "$base/api/subscription/status")"

  for p in google kakao naver; do
    headers=$(curl -s -o /dev/null -D - --max-time 20 "$base/api/auth/$p" | tr -d '\r' || true)
    code=$(printf '%s\n' "$headers" | awk 'NR==1{print $2}')
    loc=$(printf '%s\n' "$headers" | awk 'tolower($1)=="location:"{print $2; exit}')
    smoke_expect "GET /api/auth/$p status" 302 "$code"
    got=$(printf '%s' "$loc" | sed -n 's/.*[?&]redirect_uri=\([^&]*\).*/\1/p')
    want_raw="$origin/api/auth/$p/callback"
    want_enc=$(printf '%s' "$want_raw" | sed 's#:#%3A#g; s#/#%2F#g')
    if [ "$got" = "$want_enc" ] || [ "$got" = "$want_raw" ]; then
      echo "[smoke] PASS /api/auth/$p redirect_uri = $want_raw"
    else
      echo "[smoke] FAIL /api/auth/$p redirect_uri: expected $want_raw, got '$got'"
      SMOKE_FAILS=$((SMOKE_FAILS + 1))
    fi
  done

  if [ "$SMOKE_FAILS" -gt 0 ]; then
    echo "[smoke] FAIL: $SMOKE_FAILS readonly check(s) failed"
    exit 1
  fi
  echo "[smoke] PASS (readonly)"
}

main() {
  local backend="${1:?backend container}" postgres="${2:?postgres container}"
  local strict="${SMOKE_STRICT:-1}"
  local mode="${SMOKE_MODE:-generate}"
  local start_ts db_url pguser pgdb row user_id email secret token logs user_query

  start_ts=$(date -u +"%Y-%m-%dT%H:%M:%SZ")

  db_url=$(docker exec "$backend" printenv DATABASE_URL 2>/dev/null || true)
  pguser="${PGUSER:-$(printf '%s' "$db_url" | sed -E 's#^[a-z]+://([^:/@]+).*#\1#')}"
  pgdb="${PGDATABASE:-$(printf '%s' "$db_url" | sed -E 's#^.*/([^/?]+)(\?.*)?$#\1#')}"
  if [ -z "$pguser" ] || [ -z "$pgdb" ]; then
    echo "[smoke] FAIL: cannot determine PGUSER/PGDATABASE (set them or DATABASE_URL in backend container)"
    exit 1
  fi

  case "$mode" in
    generate | readonly) ;;
    *) echo "[smoke] FAIL: unknown SMOKE_MODE=$mode (generate|readonly)"; exit 1 ;;
  esac

  user_query='SELECT id, email FROM "User" WHERE email IS NOT NULL LIMIT 1'
  if [ "$mode" = "readonly" ]; then
    user_query='SELECT id, email FROM "User" WHERE email IS NOT NULL AND "deletedAt" IS NULL AND "isSuspended" = false LIMIT 1'
  fi
  row=$(docker exec "$postgres" psql -U "$pguser" -d "$pgdb" -At -F '|' -c "$user_query" | head -n1)
  if [ -z "$row" ]; then
    if [ "$mode" = "readonly" ]; then
      echo "[smoke] FAIL: no usable user in DB for readonly smoke"
      exit 1
    fi
    echo "[smoke] No users in DB — skipping smoke test"
    exit 0
  fi
  user_id="${row%%|*}"
  email="${row#*|}"

  secret=$(docker exec "$backend" printenv JWT_SECRET 2>/dev/null || true)
  if [ -z "$secret" ]; then
    echo "[smoke] FAIL: JWT_SECRET missing in backend container"
    exit 1
  fi
  token=$(sign_jwt "$secret" "$user_id" "$email")

  if [ "$mode" = "readonly" ]; then
    readonly_checks "$backend" "$token"
    return
  fi

  # busybox wget은 HTTP 4xx/5xx에서 non-zero 종료한다
  docker exec "$backend" wget -q -O /dev/null -T 120 \
    --header "Authorization: Bearer $token" \
    --header "Content-Type: application/json" \
    --post-data '{"rawInput":"연남동에서 피자 먹고 싶어.","mode":"date"}' \
    http://localhost:4000/api/plan/generate \
    || { echo "[smoke] FAIL: POST /api/plan/generate returned non-2xx"; exit 1; }
  echo "[smoke] POST /api/plan/generate OK"

  sleep 2
  logs=$(docker logs --since "$start_ts" "$backend" 2>&1 || true)
  echo "$logs" | tail -120

  if echo "$logs" | grep -q "Kakao REST API 키 없음"; then
    echo "[smoke] FAIL: Kakao REST API key warning exists"
    exit 1
  fi

  if [ "$strict" = "1" ]; then
    if ! echo "$logs" | grep -Eq "food\] 통합 [0-9]+개 \(Naver [0-9]+, Kakao [1-9][0-9]*\)"; then
      echo "[smoke] FAIL: food merge log does not show Kakao >= 1"
      exit 1
    fi
    if echo "$logs" | grep -q "source=ai"; then
      echo "[smoke] FAIL: source=ai detected"
      exit 1
    fi
    echo "[smoke] PASS: Kakao results included, no missing-key warning, no source=ai"
  else
    echo "[smoke] PASS"
  fi
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  main "$@"
fi
