#!/usr/bin/env bash
# Stability matrix: heap variant x container limit, one summary line each in out/stability.txt.
#   stab-matrix.sh F128:256m F128:288m F144:320m
# Variants (all share the production flags, only -Xmx/-Xmn differ):
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
COMMON="-XX:SharedArchiveFile=/app/app.jsa -XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0 -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -XX:MaxDirectMemorySize=32m -Xms32m"
heap_opts() {
  case "$1" in
    F112) echo "$COMMON -Xmx112m -Xmn20m" ;;
    F128) echo "$COMMON -Xmx128m -Xmn24m" ;;
    F144) echo "$COMMON -Xmx144m -Xmn32m" ;;
    F160) echo "$COMMON -Xmx160m -Xmn32m" ;;
    *) echo "unknown variant $1" >&2; return 1 ;;
  esac
}
for spec in "$@"; do
  v=${spec%%:*}; lim=${spec##*:}
  opts=$(heap_opts "$v") || continue
  LIMIT=$lim JAVA_OPTS="$opts" DUR_NORMAL=${DUR_NORMAL:-45} DUR_HEAVY=${DUR_HEAVY:-30} "$HERE/memtest.sh" stability "$v-$lim"
done
