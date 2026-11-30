#!/usr/bin/env bash
# Memory harness for the Spring backend on a small (t3.micro-class) host. See README.md.
#
#   memtest.sh build                 build the app image + the JDK "measure" image (adds jcmd)
#   memtest.sh infra-up              docker network + postgres (tmpfs) + schema (Flyway) + seed data
#   memtest.sh run <name>            one full scenario against a fresh app container (results in out/<name>/)
#   memtest.sh stability <name>      stability scenario only (worst-path loop, GC log, no jcmd) -> one summary row
#   memtest.sh infra-down            remove everything
#
# Environment (all optional):
#   LIMIT=320m  CPUS=2  RESERVATION=   JAVA_OPTS=<jvm flags, replaces the image default>
#   EXTRA_ENV="-e A=b -e C=d"          extra docker -e flags (e.g. spring.main.lazy-initialization)
#   IMAGE=aip-spring:measure           image to run; the stability scenario can use the real JRE image (IMAGE=aip-spring:base)
#   HEAVY_PLANS=5000 OTHER_USERS=300 OTHER_PLANS=3000   seed size
#   DUR_NORMAL=120 DUR_HEAVY=60 CONC=30 HEAVY_CONC=6                load shape
#
# Safety: every external integration env var is empty, AWS IMDS is disabled, no .env is read, the containers only
# publish on 127.0.0.1 and talk to a throw-away postgres on a private docker network. Nothing leaves the machine.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
OUTROOT="$HERE/out"
NET=mt-net
PG=mt-pg
APP=mt-app
PORT=${PORT:-4100}
SECRET="memtest-secret-0123456789-abcdefghijklmnopqrstuvwxyz"
LIMIT=${LIMIT:-320m}
CPUS=${CPUS:-2}
IMAGE=${IMAGE:-aip-spring:measure}
HEAVY_PLANS=${HEAVY_PLANS:-5000}
OTHER_USERS=${OTHER_USERS:-300}
OTHER_PLANS=${OTHER_PLANS:-3000}
DUR_NORMAL=${DUR_NORMAL:-120}
DUR_HEAVY=${DUR_HEAVY:-60}
CONC=${CONC:-30}
HEAVY_CONC=${HEAVY_CONC:-6}
EXTRA_ENV=${EXTRA_ENV:-}
# NMT is on for every run so the per-category numbers exist; it costs a few MB and is noted in the report.
MEASURE_OPTS="-XX:NativeMemoryTracking=summary -Xlog:gc:stdout:time,uptime"
DEFAULT_JAVA_OPTS=$(docker image inspect "${BASE_IMAGE:-aip-spring:base}" --format '{{range .Config.Env}}{{println .}}{{end}}' 2>/dev/null | sed -n 's/^JAVA_OPTS=//p' || true)

now() { python3 -c 'import time;print(time.time())'; }

build() {
  docker build -f "$REPO/backend-spring/Dockerfile" -t aip-spring:base "$REPO"
  docker build -f "$HERE/Dockerfile.measure" --build-arg APP_IMAGE=aip-spring:base -t aip-spring:measure "$HERE"
}

app_env() {
  # shellcheck disable=SC2086
  echo -e "PORT=4000\nJWT_SECRET=$SECRET\nDATABASE_URL=postgresql://postgres:test@$PG:5432/app\nTZ=UTC\n\
SCHEDULER_ENABLED=true\nDAILY_API_LIMIT=500\nREDIS_HOST=\nOPENROUTER_API_KEY=\nNAVER_SEARCH_CLIENT_ID=\nNAVER_SEARCH_CLIENT_SECRET=\n\
KAKAO_REST_API_KEY=\nTOSS_SECRET_KEY=\nTURNSTILE_SECRET_KEY=\nEMAIL_HOST=\nEMAIL_USER=\nEMAIL_PASS=\nSUPPORT_EMAIL=\n\
AWS_REGION=\nAWS_ACCESS_KEY_ID=\nAWS_SECRET_ACCESS_KEY=\nAWS_EC2_METADATA_DISABLED=true\nGA4_PROPERTY_ID=\nGA4_CLIENT_EMAIL=\n\
GA4_PRIVATE_KEY=\nGOOGLE_APPLICATION_CREDENTIALS=\nSENTRY_DSN=\nSENTRY_AUTH_TOKEN=\nSENTRY_ORG=\nSENTRY_PROJECT=\n\
GOOGLE_CLIENT_ID=memtest\nGOOGLE_CLIENT_SECRET=memtest\nKAKAO_CLIENT_ID=memtest\nKAKAO_CLIENT_SECRET=memtest\n\
NAVER_CLIENT_ID=memtest\nNAVER_CLIENT_SECRET=memtest"
}

app_start() { # app_start <limit> -> sets START_T0
  docker rm -f $APP >/dev/null 2>&1 || true
  local opts="${JAVA_OPTS-$DEFAULT_JAVA_OPTS} $MEASURE_OPTS"
  local envfile; envfile=$(mktemp)
  app_env >"$envfile"
  START_T0=$(now)
  # shellcheck disable=SC2086
  docker run -d --name $APP --network $NET --memory="$LIMIT" --memory-swap="$LIMIT" --cpus="$CPUS" \
    ${RESERVATION:+--memory-reservation=$RESERVATION} -p 127.0.0.1:$PORT:4000 --env-file "$envfile" \
    -e JAVA_OPTS="$opts" $EXTRA_ENV "$IMAGE" >/dev/null
  rm -f "$envfile"
}

infra_up() {
  docker network create $NET >/dev/null 2>&1 || true
  docker rm -f $PG >/dev/null 2>&1 || true
  docker run -d --name $PG --network $NET -e POSTGRES_PASSWORD=test -e POSTGRES_DB=app --tmpfs /var/lib/postgresql/data \
    postgres:16-alpine -c shared_buffers=64MB -c max_connections=50 >/dev/null
  for _ in $(seq 1 60); do docker exec $PG pg_isready -U postgres -d app >/dev/null 2>&1 && break; sleep 1; done
  # First boot creates the schema through Flyway (V1 baseline), then we load the seed data.
  LIMIT=1g JAVA_OPTS="-Xmx512m" app_start
  python3 "$HERE/snap.py" wait $PORT 240 >/dev/null
  docker rm -f $APP >/dev/null
  local seed="$REPO/backend-spring/contract-diff/seed.sql"
  docker exec -i $PG psql -U postgres -d app -q -v now="$(date -u '+%Y-%m-%d %H:%M:%S.123')" <"$seed" >/dev/null
  docker exec -i $PG psql -U postgres -d app -q -v heavy_plans="$HEAVY_PLANS" -v other_users="$OTHER_USERS" \
    -v other_plans="$OTHER_PLANS" <"$HERE/seed-big.sql" >/dev/null
  docker exec $PG psql -U postgres -d app -At -c \
    'select (select count(*) from "Plan"), (select count(*) from "PlanItem"), (select count(*) from "User")'
}

load() { # load <profile> <concurrency> <duration> [extra load.py flags]
  python3 "$HERE/load.py" --base "http://127.0.0.1:$PORT" --secret "$SECRET" --profile "$1" --concurrency "$2" \
    --duration "$3" --heavy-plans "$HEAVY_PLANS" "${@:4}"
}

snap() { python3 "$HERE/snap.py" snap $APP "$1" "${@:2}" --tsv "$OUT/snaps.jsonl"; }

# Full scenario: idle -> normal load -> heavy paths -> admin fallbacks -> histogram
run() {
  local name=$1
  OUT="$OUTROOT/$name"; rm -rf "$OUT"; mkdir -p "$OUT"
  echo "[$name] limit=$LIMIT cpus=$CPUS image=$IMAGE opts=${JAVA_OPTS-$DEFAULT_JAVA_OPTS} extra=$EXTRA_ENV" | tee "$OUT/config.txt"
  app_start
  local t; t=$(python3 "$HERE/snap.py" wait $PORT 240)
  echo "startup_s=$t" | tee -a "$OUT/config.txt"
  if [ "$t" = "NaN" ]; then
    docker logs $APP >"$OUT/app.log" 2>&1 || true
    python3 "$HERE/snap.py" oom $APP | tee -a "$OUT/config.txt"
    docker rm -f $APP >/dev/null; return 0
  fi
  docker logs $APP 2>&1 | grep -m1 'Started .* in ' | tee -a "$OUT/config.txt" || true
  snap "01-just-started" --deep
  sleep 30; snap "02-idle-30s" --deep
  echo "-- normal load c=$CONC ${DUR_NORMAL}s"; load normal "$CONC" "$DUR_NORMAL" | tee "$OUT/load-normal.json"
  snap "03-after-normal" --deep
  echo "-- normal load c=50 60s"; load normal 50 60 | tee "$OUT/load-normal50.json"
  snap "04-after-normal-c50" --deep
  echo "-- heavy paths (plan/list of a 1000-plan user, admin aggregates over ${HEAVY_PLANS}+ plans) c=$HEAVY_CONC ${DUR_HEAVY}s"
  load heavy "$HEAVY_CONC" "$DUR_HEAVY" | tee "$OUT/load-heavy.json"
  snap "05-after-heavy" --deep
  echo "-- worst single response: 5000-plan user, plan/list = 15 MB JSON, c=1 (--huge)"
  load heavy 1 20 --huge | tee "$OUT/load-huge.json"
  snap "05b-after-huge-list" --deep
  echo "-- admin unconfigured fall-backs (AWS/GA4/Sentry/OpenRouter)"; load admin 5 20 | tee "$OUT/load-admin.json"
  snap "06-after-admin-fallback" --deep
  sleep 20; snap "07-idle-after-load" --deep
  python3 "$HERE/snap.py" hist $APP 30 >"$OUT/histogram.txt" || true
  snap "08-after-histogram-gc" --deep
  docker logs $APP 2>&1 | grep -E '\[gc' >"$OUT/gc.log" || true
  docker logs $APP >"$OUT/app.log" 2>&1 || true
  python3 "$HERE/snap.py" oom $APP | tee -a "$OUT/config.txt"
  docker rm -f $APP >/dev/null
}

# Boot-only: start, settle, one deep snapshot, one summary row (fast A/B of startup flags).
boot() {
  local name=$1
  OUT="$OUTROOT/$name"; rm -rf "$OUT"; mkdir -p "$OUT"
  app_start
  local t; t=$(python3 "$HERE/snap.py" wait $PORT 240)
  if [ "$t" = "NaN" ]; then
    echo "BOOT name=$name limit=$LIMIT FAILED $(python3 "$HERE/snap.py" oom $APP)" | tee -a "$OUTROOT/boot.txt"
    docker logs $APP >"$OUT/app.log" 2>&1; docker rm -f $APP >/dev/null; return 0
  fi
  sleep "${SETTLE:-15}"
  local row; row=$(python3 "$HERE/snap.py" snap $APP "$name" --deep | tee "$OUT/boot.json")
  echo "BOOT name=$name limit=$LIMIT startup_s=$t $(python3 -c "import json,sys;d=json.loads(sys.argv[1]);print('rss=%s hwm=%s thr=%s cpu_s=%s heap_used=%s heap_comm=%s meta=%s nmt=%s'%(d['rss'],d['hwm'],d['threads'],d['cpu_s'],d.get('heap_used'),d.get('heap_comm'),d.get('meta_comm'),d.get('nmt_total')));print(' '.join('%s=%s'%(k.replace(' ','_'),v) for k,v in d['nmt'].items() if v>=3))" "$row" | tr '\n' ' ')" | tee -a "$OUTROOT/boot.txt"
  docker logs $APP >"$OUT/app.log" 2>&1; docker rm -f $APP >/dev/null
}

# Stability: worst path loop without jcmd (so cgroup peak / VmHWM are trustworthy). One summary line.
stability() {
  local name=$1
  OUT="$OUTROOT/$name"; rm -rf "$OUT"; mkdir -p "$OUT"
  echo "[$name] limit=$LIMIT cpus=$CPUS image=$IMAGE opts=${JAVA_OPTS-$DEFAULT_JAVA_OPTS} extra=$EXTRA_ENV"
  app_start
  local t; t=$(python3 "$HERE/snap.py" wait $PORT 240)
  if [ "$t" = "NaN" ]; then
    docker logs $APP >"$OUT/app.log" 2>&1 || true
    local st; st=$(python3 "$HERE/snap.py" oom $APP)
    echo "RESULT name=$name limit=$LIMIT STARTUP_FAILED status=[$st]" | tee -a "$OUTROOT/stability.txt"
    docker rm -f $APP >/dev/null 2>&1 || true; return 0
  fi
  # Phases in order; the first one that finds the container dead is recorded and the run stops there.
  local died="none" ph
  for ph in normal30 normal50 heavy heavy2x huge admin normal-after; do
    case $ph in
      normal30) load normal "$CONC" "$DUR_NORMAL" >"$OUT/load-$ph.json" || true ;;
      normal50) load normal 50 45 >"$OUT/load-$ph.json" || true ;;
      heavy) load heavy "$HEAVY_CONC" "$DUR_HEAVY" >"$OUT/load-$ph.json" || true ;;
      heavy2x) load heavy "$((HEAVY_CONC * 2))" 45 >"$OUT/load-$ph.json" || true ;;
      huge) load heavy 1 20 --huge >"$OUT/load-$ph.json" || true ;;
      admin) load admin 5 15 >"$OUT/load-$ph.json" || true ;;
      normal-after) load normal 30 20 >"$OUT/load-$ph.json" || true ;;
    esac
    if [ "$(docker inspect -f '{{.State.Running}}' $APP 2>/dev/null)" != "true" ]; then died=$ph; break; fi
  done
  local q status
  q=$(python3 "$HERE/snap.py" snap $APP final 2>/dev/null | tee "$OUT/final.json" || true)
  status=$(python3 "$HERE/snap.py" oom $APP)
  docker logs $APP >"$OUT/app.log" 2>&1 || true
  local ooms; ooms=$(grep -c 'OutOfMemoryError' "$OUT/app.log" || true)
  local fullgc; fullgc=$(grep -cE 'Pause Full' "$OUT/app.log" || true)
  local errs; errs=$(python3 - "$OUT" <<'PY'
import glob, json, sys
e = n = 0
for f in glob.glob(sys.argv[1] + '/load-*.json'):
    try:
        d = json.loads(open(f).read().strip().splitlines()[-1]); e += d['errors_5xx_or_conn']; n += d['requests']
    except Exception:
        pass
print(f'{e}/{n}')
PY
)
  echo "RESULT name=$name limit=$LIMIT died_in=$died startup_s=$t status=[$status] oom_in_log=$ooms fullgc=$fullgc errors/requests=$errs final=$q" | tee -a "$OUTROOT/stability.txt"
  docker rm -f $APP >/dev/null 2>&1 || true
}

case "${1:-}" in
  build) build ;;
  infra-up) infra_up ;;
  run) run "${2:?name}" ;;
  stability) stability "${2:?name}" ;;
  up) OUT="$OUTROOT/adhoc"; mkdir -p "$OUT"; app_start; python3 "$HERE/snap.py" wait $PORT 240 ;;
  down) docker rm -f $APP >/dev/null 2>&1 || true ;;
  boot) boot "${2:?name}" ;;
  infra-down) docker rm -f $APP $PG >/dev/null 2>&1 || true; docker network rm $NET >/dev/null 2>&1 || true ;;
  *) sed -n '2,20p' "$0"; exit 2 ;;
esac
