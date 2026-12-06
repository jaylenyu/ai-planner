#!/usr/bin/env bash
# prod 배포(deploy.yml)와 수동 롤백(rollback-prod.yml)의 서버 측 단계 스크립트. 서버(EC2)에서 실행된다.
# 직접 실행하지 말 것(사용자 명시 요청 없이는 서버에서 돌리지 않는다).
#
# 사용: prod-deploy.sh <stage>
#   precheck      사전 점검 (읽기 전용)
#   backup        DB 백업 (/srv/backups)
#   pull          이미지 선 pull (image prune -f 만)
#   free-memory   test 컨테이너 정지로 메모리 확보
#   replace       현재 이미지 기록 -> 백엔드 교체 -> healthy 대기
#   verify-env    컨테이너 필수 환경변수 확인
#   smoke         읽기 전용 스모크 (smoke-plan-generate.sh SMOKE_MODE=readonly, 토큰 없이 공개/무인증 엔드포인트만)
#   frontend      프론트 갱신 -> healthy 대기
#   record        리소스 기록 + 관찰 명령 출력
#   prune-images  배포 성공 후 이미지 보존 정책 적용(현재 + 직전 sha 만 남김). 로컬 이미지 정리 전용
#   rollback      직전 이미지(또는 지정 이미지)로 백엔드 복구
#
# 환경변수: BACKEND_IMAGE, FRONTEND_IMAGE, GHCR_USER, GHCR_TOKEN, ROLLBACK_IMAGE(rollback 에서 직전 이미지 대신 사용)
set -Eeuo pipefail

STACK_DIR=/srv/apps/ai-planner
BACKUP_DIR=/srv/backups
BACKEND=ai-planner-backend
FRONTEND=ai-planner-frontend
POSTGRES=ai-planner-postgres
SMOKE_SCRIPT=/tmp/smoke-plan-generate.sh
PREV_FILE="$STACK_DIR/.prev-backend-image"   # replace 직전에 실행 중이던 이미지 참조(롤백 대상)
PREV_FE_FILE="$STACK_DIR/.prev-frontend-image"   # frontend 교체 직전 이미지 참조(보존 정책용)
STAGE="${1:-}"

trap 'echo "[prod][${STAGE:-init}] FAILED (exit $?, line $LINENO)" >&2' ERR

log() { echo "[prod][$STAGE] $*"; }

container_health() { docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$1" 2>/dev/null || echo missing; }

ghcr_login() {
  if [ -n "${GHCR_TOKEN:-}" ] && [ -n "${GHCR_USER:-}" ]; then
    echo "$GHCR_TOKEN" | docker login ghcr.io -u "$GHCR_USER" --password-stdin >/dev/null
  else
    log "WARN: GHCR_USER/GHCR_TOKEN not provided, skipping docker login"
  fi
}

# wait_healthy <container> <tries>  (3초 간격)
wait_healthy() {
  local name="$1" max="$2" count=0 state
  until [ "$(container_health "$name")" = "healthy" ]; do
    count=$((count + 1))
    state=$(docker inspect --format '{{.State.Status}}' "$name" 2>/dev/null || echo missing)
    if [ "$state" = "exited" ] || [ "$state" = "dead" ] || [ "$state" = "missing" ]; then
      log "FAIL: $name state=$state"
      docker logs --tail 80 "$name" 2>&1 || true
      return 1
    fi
    if [ "$count" -ge "$max" ]; then
      log "FAIL: $name did not become healthy ($max tries)"
      docker logs --tail 80 "$name" 2>&1 || true
      return 1
    fi
    log "Waiting for $name... ($count/$max, status=$(container_health "$name"))"
    sleep 3
  done
  log "$name healthy"
}

stage_precheck() {
  log "== 컨테이너 상태 =="
  if [ "$(container_health "$POSTGRES")" != "healthy" ]; then
    log "FAIL: $POSTGRES is not healthy (status=$(container_health "$POSTGRES"))"
    return 1
  fi
  log "$POSTGRES healthy"
  local c
  for c in "$BACKEND" "$FRONTEND"; do
    log "$c status=$(container_health "$c")"   # 장애 복구용 배포를 막지 않도록 경고만 한다
  done
  if docker inspect "$BACKEND" >/dev/null 2>&1; then
    log "현재 백엔드 이미지: $(docker inspect --format '{{.Config.Image}} {{.Image}}' "$BACKEND")"
  fi

  log "== 디스크 (루트 여유 >= 1GB) =="
  df -h /
  local avail_kb
  avail_kb=$(df -Pk / | awk 'NR==2{print $4}')
  if [ "$avail_kb" -lt 1048576 ]; then
    log "FAIL: root free space ${avail_kb}KB < 1048576KB"
    return 1
  fi

  log "== 필수 파일/네트워크 =="
  [ -f "$STACK_DIR/.env" ] || { log "FAIL: $STACK_DIR/.env missing"; return 1; }
  docker network inspect ai-planner_app-net >/dev/null || { log "FAIL: network ai-planner_app-net missing"; return 1; }
  docker network inspect proxy-net >/dev/null || { log "FAIL: network proxy-net missing"; return 1; }
  command -v curl >/dev/null || { log "FAIL: curl missing on host (readonly smoke needs it)"; return 1; }
  command -v openssl >/dev/null || { log "FAIL: openssl missing on host (readonly smoke needs it)"; return 1; }

  log "== 리소스 기록 =="
  free -m
  docker stats --no-stream
}

stage_backup() {
  if [ ! -d "$BACKUP_DIR" ]; then
    log "creating $BACKUP_DIR (700)"
    # shellcheck disable=SC2174  # BACKUP_DIR 의 부모(/srv)는 이미 존재
    mkdir -p -m 700 "$BACKUP_DIR" 2>/dev/null || {
      sudo mkdir -p -m 700 "$BACKUP_DIR"
      sudo chown "$(id -u):$(id -g)" "$BACKUP_DIR"
    }
  fi
  local ts out tmp size head_txt
  ts=$(date -u +%Y%m%dT%H%M%SZ)
  out="$BACKUP_DIR/aiplanner-$ts.sql.gz"
  tmp="$out.tmp"
  log "pg_dump aiplanner -> $out"
  (
    umask 077
    # DB 이름은 서버 .env 를 읽지 않고 aiplanner 로 고정한다
    docker exec "$POSTGRES" sh -c 'pg_dump -U "$POSTGRES_USER" -d "${PGDB:-aiplanner}"' | gzip > "$tmp"
  ) || { rm -f "$tmp"; log "FAIL: pg_dump/gzip failed"; return 1; }
  gzip -t "$tmp" || { rm -f "$tmp"; log "FAIL: gzip -t"; return 1; }
  size=$(stat -c %s "$tmp")
  if [ "$size" -le 1024 ]; then
    rm -f "$tmp"
    log "FAIL: backup too small (${size} bytes)"
    return 1
  fi
  head_txt=$(gzip -dc "$tmp" 2>/dev/null | head -c 4096 || true)
  case "$head_txt" in
    *"PostgreSQL database dump"*) ;;
    *) rm -f "$tmp"; log "FAIL: dump header not found"; return 1 ;;
  esac
  mv "$tmp" "$out"
  log "backup OK: $out ($size bytes)"
  log "cleanup: 7일 지난 백업 삭제"
  find "$BACKUP_DIR" -name 'aiplanner-*.sql.gz' -mtime +7 -delete
  ls -l "$BACKUP_DIR"
}

stage_pull() {
  ghcr_login
  docker image prune -f >/dev/null 2>&1 || true   # dangling 만. -a 금지(직전 이미지와 GHCR 롤백 태그의 로컬 사본 보존)
  if [ -n "${BACKEND_IMAGE:-}" ]; then
    log "pull $BACKEND_IMAGE"
    docker pull "$BACKEND_IMAGE"
  fi
  if [ -n "${FRONTEND_IMAGE:-}" ]; then
    log "pull $FRONTEND_IMAGE"
    docker pull "$FRONTEND_IMAGE"
  fi
  df -h /
}

stage_free_memory() {
  log "test 컨테이너 정지 (없거나 이미 멈춰 있어도 계속). prod Spring 과 test 스택은 동시 구동 불가(t3.micro 916MB)"
  docker stop ai-planner-backend-test ai-planner-frontend-test || log "stop skipped for some containers (missing or already stopped)"
  free -m
}

stage_replace() {
  : "${BACKEND_IMAGE:?BACKEND_IMAGE required}"
  cd "$STACK_DIR"
  local prev=""
  if docker inspect "$BACKEND" >/dev/null 2>&1; then
    prev=$(docker inspect --format '{{.Config.Image}}' "$BACKEND")
  fi
  if [ -n "$prev" ] && [ "$prev" != "$BACKEND_IMAGE" ]; then
    echo "$prev" > "$PREV_FILE"
    log "직전 이미지 기록: $prev -> $PREV_FILE"
  elif [ -z "$prev" ]; then
    rm -f "$PREV_FILE"
    log "WARN: 현재 $BACKEND 컨테이너가 없어 롤백 대상이 없다"
  else
    log "현재 이미지가 배포 대상과 같다($prev). 기존 $PREV_FILE 유지"
  fi
  log "교체 전에 compose 설정 검증"
  BACKEND_IMAGE="$BACKEND_IMAGE" docker compose -f compose.yml --env-file .env config -q
  log "== 백엔드 교체 (다운타임 시작): $BACKEND_IMAGE =="
  date -u
  BACKEND_IMAGE="$BACKEND_IMAGE" docker compose -f compose.yml --env-file .env up -d --no-build --no-deps --pull never backend
  wait_healthy "$BACKEND" 60
  date -u
  log "== 다운타임 종료 =="
}

stage_verify_env() {
  local key
  for key in KAKAO_REST_API_KEY EMAIL_HOST EMAIL_PORT EMAIL_USER EMAIL_PASS EMAIL_FROM GOOGLE_CLIENT_ID GOOGLE_CLIENT_SECRET GOOGLE_CALLBACK_URL; do
    if docker exec "$BACKEND" printenv "$key" 2>/dev/null | grep -q .; then
      log "$key: OK in container"
    else
      log "FAIL: $key MISSING in container (compose/.env 확인 필요)"
      return 1
    fi
  done
}

stage_smoke() {
  [ -f "$SMOKE_SCRIPT" ] || { log "FAIL: $SMOKE_SCRIPT missing"; return 1; }
  SMOKE_MODE=readonly SMOKE_PUBLIC_ORIGIN="https://date-planner.us" bash "$SMOKE_SCRIPT" "$BACKEND" "$POSTGRES"
}

stage_frontend() {
  : "${FRONTEND_IMAGE:?FRONTEND_IMAGE required}"
  cd "$STACK_DIR"
  local fe_prev=""
  fe_prev=$(docker inspect --format '{{.Config.Image}}' "$FRONTEND" 2>/dev/null || true)
  if [ -n "$fe_prev" ] && [ "$fe_prev" != "$FRONTEND_IMAGE" ]; then
    echo "$fe_prev" > "$PREV_FE_FILE"
    log "직전 프론트 이미지 기록: $fe_prev"
  fi
  # compose 의 ${FRONTEND_IMAGE} 로 sha 태그(ghcr.io/<owner>/ai-planner-frontend:<sha>)를 고정해 기동한다
  FRONTEND_IMAGE="$FRONTEND_IMAGE" docker compose -f compose.yml --env-file .env up -d --no-build --no-deps --pull never frontend
  wait_healthy "$FRONTEND" 60
}

stage_record() {
  log "== 배포 후 리소스 =="
  docker stats --no-stream
  free -m
  swapon --show 2>/dev/null || true
  grep -E 'SwapTotal|SwapFree' /proc/meminfo || true
  docker inspect --format 'OOMKilled={{.State.OOMKilled}} RestartCount={{.RestartCount}}' "$BACKEND" || true
  cat <<'EOF'

[prod] 배포 후 관찰 체크 (서버에서 직접 실행):
  docker logs --since 10m ai-planner-backend 2>&1 | grep -iE 'error|exception|warn' | tail -50
  docker stats --no-stream; free -m; vmstat 5 5            # si/so 가 계속 0 이 아니면 스왑 폭주
  docker inspect -f 'OOMKilled={{.State.OOMKilled}} Restarts={{.RestartCount}} Health={{.State.Health.Status}}' ai-planner-backend
  curl -s https://date-planner.us/api/version
  ls -l /srv/backups/                                      # 배포 전 백업 확인
롤백: Actions > Rollback Prod Backend 실행 (기본: 직전 이미지로 복구)
EOF
}

# 이미지 보존 정책: ghcr.io/<owner>/ai-planner-{backend,frontend} 의 로컬 태그 중 아래만 남기고 untag 한다.
#   - 컨테이너(중지된 것 포함)가 쓰는 이미지 = 현재 배포 + test 스택
#   - 직전 이미지(PREV_FILE / PREV_FE_FILE)
#   - :nestjs-rollback (NestJS 긴급 롤백용)
#   - 위 이미지와 같은 이미지 ID 를 가리키는 다른 태그(:latest 등)
# `docker image prune -a` 는 쓰지 않는다. 실행 중/롤백 이미지는 항상 보존되며, 사용 중인 이미지는 docker 가 삭제를 거부한다.
stage_prune_images() {
  local keep_refs keep_ids repo cand ref id tag
  keep_refs=$(mktemp)
  keep_ids=$(mktemp)

  docker ps -a --format '{{.Image}}' >> "$keep_refs"
  docker ps -aq | while read -r cid; do docker inspect --format '{{.Image}}' "$cid"; done >> "$keep_ids" || true
  [ -s "$PREV_FILE" ] && cat "$PREV_FILE" >> "$keep_refs"
  [ -s "$PREV_FE_FILE" ] && cat "$PREV_FE_FILE" >> "$keep_refs"
  [ -n "${BACKEND_IMAGE:-}" ] && echo "$BACKEND_IMAGE" >> "$keep_refs"
  [ -n "${FRONTEND_IMAGE:-}" ] && echo "$FRONTEND_IMAGE" >> "$keep_refs"

  # 보존 대상 참조의 이미지 ID 도 보존 집합에 넣는다(같은 ID 를 가리키는 별칭 태그 보호)
  while read -r ref; do
    [ -n "$ref" ] || continue
    docker image inspect --format '{{.Id}}' "$ref" 2>/dev/null >> "$keep_ids" || true
  done < "$keep_refs"

  # 대상 저장소는 현재 컨테이너의 이미지에서 알아낸다(소유자 이름을 하드코딩하지 않는다)
  for c in "$BACKEND" "$FRONTEND"; do
    cand=$(docker inspect --format '{{.Config.Image}}' "$c" 2>/dev/null || true)
    [ -n "$cand" ] || { log "$c 컨테이너가 없어 정리를 건너뜀"; continue; }
    repo="${cand%:*}"
    while read -r ref id; do
      tag="${ref#*:}"
      case "$tag" in "<none>"|nestjs-rollback|buildcache*) continue ;; esac
      if grep -qxF "$ref" "$keep_refs" || grep -qxF "$id" "$keep_ids"; then
        continue
      fi
      log "이미지 정리: $ref"
      docker image rm "$ref" >/dev/null 2>&1 || log "  (삭제 건너뜀: 사용 중이거나 참조됨)"
    done < <(docker image ls --no-trunc --format '{{.Repository}}:{{.Tag}} {{.ID}}' "$repo")
  done
  rm -f "$keep_refs" "$keep_ids"
  df -h /
}

stage_rollback() {
  cd "$STACK_DIR"
  local target="${ROLLBACK_IMAGE:-}"
  if [ -z "$target" ] && [ -s "$PREV_FILE" ]; then
    target=$(cat "$PREV_FILE")
  fi
  if [ -z "$target" ]; then
    log "FAIL: 롤백 대상 이미지를 알 수 없다($PREV_FILE 없음, ROLLBACK_IMAGE 미지정). backend/DEPLOY.md 의 수동 롤백 참고"
    return 1
  fi
  log "== 롤백 대상: $target =="
  docker ps -a --filter "name=$BACKEND" --format '{{.Names}} {{.Image}} {{.Status}}'
  if [ "$(docker inspect --format '{{.Config.Image}}' "$BACKEND" 2>/dev/null || true)" = "$target" ] \
    && [ "$(container_health "$BACKEND")" = "healthy" ]; then
    log "이미 $target 로 healthy 상태이므로 롤백할 것이 없음 (아무것도 변경하지 않음)"
    return 0
  fi

  log "== 실패한 컨테이너 로그 (마지막 80줄) =="
  docker logs --tail 80 "$BACKEND" 2>&1 || true

  if ! docker image inspect "$target" >/dev/null 2>&1; then
    log "로컬에 $target 이 없어 pull"
    ghcr_login
    docker pull "$target"
  fi

  log "== 컨테이너 교체 (--pull never, --no-deps) =="
  docker rm -f "$BACKEND" || true
  BACKEND_IMAGE="$target" docker compose -f compose.yml --env-file .env up -d --no-build --no-deps --pull never backend
  wait_healthy "$BACKEND" 60
  docker ps
  free -m
  log "롤백 완료: $target. Flyway 마이그레이션이 추가됐다면 스키마 호환 여부를 확인한다. 백업: $BACKUP_DIR"
}

case "$STAGE" in
  precheck) stage_precheck ;;
  backup) stage_backup ;;
  pull) stage_pull ;;
  free-memory) stage_free_memory ;;
  replace) stage_replace ;;
  verify-env) stage_verify_env ;;
  smoke) stage_smoke ;;
  frontend) stage_frontend ;;
  record) stage_record ;;
  prune-images) stage_prune_images ;;
  rollback) stage_rollback ;;
  *) echo "usage: $0 {precheck|backup|pull|free-memory|replace|verify-env|smoke|frontend|record|prune-images|rollback}" >&2; exit 2 ;;
esac
