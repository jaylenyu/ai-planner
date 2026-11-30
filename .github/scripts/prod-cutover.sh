#!/usr/bin/env bash
# prod 백엔드 NestJS -> Spring 수동 전환용 서버 측 단계 스크립트 (deploy-spring.yml target=prod 에서만 사용).
# 서버(EC2)에서 실행된다. 직접 실행하지 말 것(사용자 명시 요청 없이는 서버에서 돌리지 않는다).
#
# 사용: prod-cutover.sh <stage>
#   precheck      a. 사전 점검 (읽기 전용)
#   backup        b. DB 백업 (/srv/backups)
#   pull          d. Spring 이미지 선 pull (image prune -f 만)
#   free-memory   e. test 컨테이너 정지로 메모리 확보
#   replace       f. NestJS 정지 -> Spring 기동 -> healthy 대기
#   smoke         g. 읽기 전용 스모크 (smoke-plan-generate.sh SMOKE_MODE=readonly)
#   record        i. 리소스 기록 + 1시간 관찰 명령 출력
#   rollback      h. Spring 제거 -> NestJS 복귀
#
# 환경변수: SPRING_IMAGE, GHCR_USER, GHCR_TOKEN, REPO_COMPOSE_SHA256, ALLOW_COMPOSE_DRIFT(true|false), IMAGE_REPO
set -Eeuo pipefail

STACK_DIR=/srv/apps/ai-planner
BACKUP_DIR=/srv/backups
BACKEND=ai-planner-backend
FRONTEND=ai-planner-frontend
POSTGRES=ai-planner-postgres
SMOKE_SCRIPT=/tmp/smoke-plan-generate.sh
STAGE="${1:-}"

trap 'echo "[prod][${STAGE:-init}] FAILED (exit $?, line $LINENO)" >&2' ERR

log() { echo "[prod][$STAGE] $*"; }

container_health() { docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$1" 2>/dev/null || echo missing; }

# 이미지가 Spring 이면 true (Dockerfile 이 JAVA_OPTS 를 ENV 로 가진다. NestJS 이미지에는 없다)
image_is_spring() { docker image inspect --format '{{json .Config.Env}}' "$1" 2>/dev/null | grep -q 'JAVA_OPTS='; }
container_is_spring() { docker inspect --format '{{json .Config.Env}}' "$1" 2>/dev/null | grep -q 'JAVA_OPTS='; }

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
  local c
  for c in "$BACKEND" "$FRONTEND" "$POSTGRES"; do
    if [ "$(container_health "$c")" != "healthy" ]; then
      log "FAIL: $c is not healthy (status=$(container_health "$c"))"
      return 1
    fi
    log "$c healthy"
  done
  if container_is_spring "$BACKEND"; then
    log "FAIL: $BACKEND is already a Spring container (JAVA_OPTS present). 이미 전환된 것으로 보이므로 중단"
    return 1
  fi
  log "현재 백엔드(NestJS) 이미지: $(docker inspect --format '{{.Config.Image}} {{.Image}}' "$BACKEND")"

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
  # compose 가 파일을 bind 할 때 없으면 디렉터리를 만들어 버리므로 사전에 파일인지 확인한다
  [ -f "$STACK_DIR/secrets/ga4-sa.json" ] || { log "FAIL: $STACK_DIR/secrets/ga4-sa.json is not a file"; return 1; }
  [ -f "$STACK_DIR/compose.yml" ] || { log "FAIL: $STACK_DIR/compose.yml missing (롤백이 의존)"; return 1; }
  docker network inspect ai-planner_app-net >/dev/null || { log "FAIL: network ai-planner_app-net missing"; return 1; }
  docker network inspect proxy-net >/dev/null || { log "FAIL: network proxy-net missing"; return 1; }
  command -v curl >/dev/null || { log "FAIL: curl missing on host (readonly smoke needs it)"; return 1; }
  command -v openssl >/dev/null || { log "FAIL: openssl missing on host (readonly smoke needs it)"; return 1; }

  log "== 리소스 기록 =="
  free -m
  docker stats --no-stream

  log "== 서버 compose.yml 해시 vs 저장소 prod compose =="
  local server_sha
  server_sha=$(sha256sum "$STACK_DIR/compose.yml" | cut -d' ' -f1)
  log "server compose.yml sha256: $server_sha"
  log "repo   prod compose sha256: ${REPO_COMPOSE_SHA256:-unset}"
  if [ "$server_sha" != "${REPO_COMPOSE_SHA256:-}" ]; then
    if [ "${ALLOW_COMPOSE_DRIFT:-false}" = "true" ]; then
      log "WARN: compose.yml drift detected but allow_compose_drift=true, continuing"
    else
      log "FAIL: server compose.yml differs from infra/docker-compose.ai-planner.prod.yml (롤백이 서버 compose.yml 에 의존). 확인 후 allow_compose_drift=true 로 재실행"
      return 1
    fi
  else
    log "compose.yml matches repository"
  fi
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
  : "${SPRING_IMAGE:?SPRING_IMAGE required}"
  ghcr_login
  log "pull $SPRING_IMAGE"
  docker pull "$SPRING_IMAGE"
  docker image prune -f >/dev/null 2>&1 || true   # dangling 만. -a 금지(NestJS 롤백 이미지 보존)
  docker image ls "${SPRING_IMAGE%%:*}" || true
  df -h /
}

stage_free_memory() {
  log "test 컨테이너 정지 (없거나 이미 멈춰 있어도 계속)"
  docker stop ai-planner-backend-test ai-planner-frontend-test || log "stop skipped for some containers (missing or already stopped)"
  free -m
}

stage_replace() {
  : "${SPRING_IMAGE:?SPRING_IMAGE required}"
  cd "$STACK_DIR"
  log "compose.spring.yml 배치"
  mv -f docker-compose.ai-planner.prod-spring.yml compose.spring.yml
  log "정지 전에 compose 설정 검증"
  SPRING_BACKEND_IMAGE="$SPRING_IMAGE" docker compose -f compose.spring.yml --env-file .env config -q
  log "== NestJS 정지 (다운타임 시작) =="
  date -u
  docker stop "$BACKEND"
  log "== Spring 기동: $SPRING_IMAGE =="
  SPRING_BACKEND_IMAGE="$SPRING_IMAGE" docker compose -f compose.spring.yml --env-file .env up -d --no-build backend
  wait_healthy "$BACKEND" 60
  date -u
  log "== 다운타임 종료 =="
}

stage_smoke() {
  [ -f "$SMOKE_SCRIPT" ] || { log "FAIL: $SMOKE_SCRIPT missing"; return 1; }
  SMOKE_MODE=readonly SMOKE_PUBLIC_ORIGIN="https://date-planner.us" bash "$SMOKE_SCRIPT" "$BACKEND" "$POSTGRES"
}

stage_record() {
  log "== 전환 후 리소스 =="
  docker stats --no-stream
  free -m
  swapon --show 2>/dev/null || true
  grep -E 'SwapTotal|SwapFree' /proc/meminfo || true
  docker inspect --format 'OOMKilled={{.State.OOMKilled}} RestartCount={{.RestartCount}}' "$BACKEND" || true
  cat <<'EOF'

[prod] 전환 후 1시간 관찰 체크 (서버에서 직접 실행):
  docker logs --since 10m ai-planner-backend 2>&1 | grep -iE 'error|exception|warn' | tail -50
  docker stats --no-stream; free -m; vmstat 5 5            # si/so 가 계속 0 이 아니면 스왑 폭주
  docker inspect -f 'OOMKilled={{.State.OOMKilled}} Restarts={{.RestartCount}} Health={{.State.Health.Status}}' ai-planner-backend
  docker logs --since 1h ai-planner-backend 2>&1 | grep -iE 'schedul|cleanup|cron' | tail   # 03:00/03:30 KST 첫 크론 실행 후
  curl -s https://date-planner.us/api/version
  ls -l /srv/backups/                                      # 전환 전 백업 확인
롤백: Actions > Deploy Spring Backend > rollback=true, target=prod, confirm=CUTOVER-PROD
EOF
}

stage_rollback() {
  cd "$STACK_DIR"
  local img="${IMAGE_REPO:?IMAGE_REPO required (ghcr.io/<owner>/ai-planner-backend)}"
  log "== 현재 상태 =="
  docker ps -a --filter "name=$BACKEND" --format '{{.Names}} {{.Image}} {{.Status}}'
  if docker inspect "$BACKEND" >/dev/null 2>&1 \
    && ! container_is_spring "$BACKEND" \
    && [ "$(container_health "$BACKEND")" = "healthy" ]; then
    log "이미 NestJS 컨테이너가 healthy 상태이므로 롤백할 것이 없음 (아무것도 변경하지 않음)"
    return 0
  fi

  log "== Spring 로그 (마지막 80줄) =="
  docker logs --tail 80 "$BACKEND" 2>&1 || true
  log "== Spring 컨테이너 제거 =="
  docker rm -f "$BACKEND" || true

  log "== NestJS 이미지 결정 (로컬 :latest 의 digest 확인) =="
  if docker image inspect "$img:latest" >/dev/null 2>&1; then
    log "local $img:latest id=$(docker image inspect --format '{{.Id}}' "$img:latest") repoDigests=$(docker image inspect --format '{{json .RepoDigests}}' "$img:latest")"
  fi
  if docker image inspect "$img:latest" >/dev/null 2>&1 && ! image_is_spring "$img:latest"; then
    log "local :latest is NestJS -> 그대로 사용"
  else
    log ":latest 가 없거나 NestJS 가 아님 -> :nestjs-rollback 을 pull 해 로컬 :latest 로 태그"
    ghcr_login
    docker pull "$img:nestjs-rollback"
    if image_is_spring "$img:nestjs-rollback"; then
      log "FAIL: $img:nestjs-rollback 이 Spring 이미지로 보임. 수동 확인 필요"
      return 1
    fi
    docker tag "$img:nestjs-rollback" "$img:latest"
    log "tagged :latest <- :nestjs-rollback ($(docker image inspect --format '{{.Id}}' "$img:latest"))"
  fi

  log "== 기존 compose.yml 로 NestJS 기동 (--pull never, --no-deps) =="
  docker compose -f compose.yml --env-file .env up -d --no-build --no-deps --pull never backend
  wait_healthy "$BACKEND" 60
  docker ps
  free -m
  log "NestJS 롤백 완료. test 컨테이너(ai-planner-backend-test/frontend-test)는 메모리 때문에 자동으로 올리지 않음."
  log "필요하면 서버에서: docker start ai-planner-backend-test ai-planner-frontend-test (메모리 여유 확인 후)"
  log "DB 는 Flyway 가 flyway_schema_history 만 추가했으므로 복구 불필요. 백업: $BACKUP_DIR"
}

case "$STAGE" in
  precheck) stage_precheck ;;
  backup) stage_backup ;;
  pull) stage_pull ;;
  free-memory) stage_free_memory ;;
  replace) stage_replace ;;
  smoke) stage_smoke ;;
  record) stage_record ;;
  rollback) stage_rollback ;;
  *) echo "usage: $0 {precheck|backup|pull|free-memory|replace|smoke|record|rollback}" >&2; exit 2 ;;
esac
