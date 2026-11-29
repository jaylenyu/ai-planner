#!/usr/bin/env bash
# Spring(JVM) 백엔드 컨테이너용 스모크 테스트 (서버에서 실행, 기존 node/prisma 의존 대체).
#
# 사용: smoke-plan-generate.sh <backend-container> <postgres-container>
# 환경변수:
#   SMOKE_STRICT=1  Kakao >= 1 로그 검사 포함 (운영 deploy.yml 기준, 기본값)
#   SMOKE_STRICT=0  Kakao 키 경고만 검사 (deploy-test.yml 기준)
#   PGUSER / PGDATABASE  미지정 시 백엔드 컨테이너의 DATABASE_URL에서 추출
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

main() {
  local backend="${1:?backend container}" postgres="${2:?postgres container}"
  local strict="${SMOKE_STRICT:-1}"
  local start_ts db_url pguser pgdb row user_id email secret token logs

  start_ts=$(date -u +"%Y-%m-%dT%H:%M:%SZ")

  db_url=$(docker exec "$backend" printenv DATABASE_URL 2>/dev/null || true)
  pguser="${PGUSER:-$(printf '%s' "$db_url" | sed -E 's#^[a-z]+://([^:/@]+).*#\1#')}"
  pgdb="${PGDATABASE:-$(printf '%s' "$db_url" | sed -E 's#^.*/([^/?]+)(\?.*)?$#\1#')}"
  if [ -z "$pguser" ] || [ -z "$pgdb" ]; then
    echo "[smoke] FAIL: cannot determine PGUSER/PGDATABASE (set them or DATABASE_URL in backend container)"
    exit 1
  fi

  row=$(docker exec "$postgres" psql -U "$pguser" -d "$pgdb" -At -F '|' \
    -c 'SELECT id, email FROM "User" WHERE email IS NOT NULL LIMIT 1' | head -n1)
  if [ -z "$row" ]; then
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
