#!/usr/bin/env bash
# Boot-only A/B of JVM / Spring flags at a roomy limit (so nothing is OOM-killed): one row per variant in out/boot.txt.
#   boot-matrix.sh            run every variant below
#   boot-matrix.sh b03 b05    run only the named ones
# (bash 3.2 compatible: no associative arrays)
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
B="-XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx160m"
ALL="b00 b01 b02 b03 b04 b05 b06 b07 b08 b09 c01 c02 c03 c04 d01 d02 d03 e01 e02 e03 e04 e05 e06"

variant() { # variant <name> -> sets O (JAVA_OPTS) and E (extra docker env)
  E=""
  case "$1" in
    b00) O="$B" ;;
    b01) O="$B -Xms32m" ;;
    b02) O="$B -Xms32m -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=64m" ;;
    b03) O="$B -Xms32m -XX:TieredStopAtLevel=1" ;;
    b04) O="$B -Xms32m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=32m -XX:MaxMetaspaceSize=128m" ;;
    b05) O="$B -Xms32m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=20" ;;
    b06) O="$B -Xms32m -XX:MaxDirectMemorySize=16m -XX:+UseStringDeduplication" ;;
    b07) O="$B -Xms32m"; E="-e SPRING_MAIN_LAZY_INITIALIZATION=true" ;;
    b08) O="$B -Xms32m"; E="-e DB_POOL_SIZE=3 -e SERVER_TOMCAT_THREADS_MAX=20" ;;
    b09) O="$B -Xms32m -XX:-UsePerfData" ;;
    c01) O="-XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx128m -Xms32m -Xmn24m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=40m -XX:MaxMetaspaceSize=110m" ;;
    c02) O="-XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx128m -Xms32m -Xmn24m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=40m -XX:MaxMetaspaceSize=110m -XX:-UsePerfData -XX:MaxDirectMemorySize=16m" ;;
    c03) O="-XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx128m -Xms32m -Xmn24m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=40m -XX:MaxMetaspaceSize=110m"; E="-e DB_POOL_SIZE=4 -e SERVER_TOMCAT_THREADS_MAX=32 -e SERVER_TOMCAT_ACCEPT_COUNT=100" ;;
    c04) O="-XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx128m -Xms32m -Xmn24m -XX:MaxMetaspaceSize=110m -XX:ReservedCodeCacheSize=48m" ;;
    d01) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx128m -Xms32m -Xmn24m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=40m -XX:MaxMetaspaceSize=110m" ;;
    d02) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx128m -Xms32m -Xmn24m -XX:MaxMetaspaceSize=110m -XX:ReservedCodeCacheSize=48m" ;;
    d03) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -Xmx160m" ;;
    e01) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -Xmx128m -Xms32m -Xmn24m" ;;
    e02) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -Xmx96m -Xms32m -Xmn16m" ;;
    e03) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -Xmx112m -Xms32m -Xmn20m -XX:-UsePerfData -XX:MaxDirectMemorySize=16m" ;;
    e04) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -Xmx128m -Xms32m -Xmn24m"; E="-e DB_POOL_SIZE=4 -e SERVER_TOMCAT_THREADS_MAX=32" ;;
    e05) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -Xmx112m -Xms32m -Xmn20m -XX:-UsePerfData -XX:MaxDirectMemorySize=16m -XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0" ;;
    e06) O="-XX:SharedArchiveFile=/app/app.jsa -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -Xmx112m -Xms32m -Xmn20m -XX:-UsePerfData -XX:MaxDirectMemorySize=16m -XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0 -XX:-UseCompressedClassPointers" ;;
    *) echo "unknown variant $1" >&2; return 1 ;;
  esac
}

names="${*:-$ALL}"
for n in $names; do
  variant "$n" || continue
  LIMIT=${LIMIT:-900m} JAVA_OPTS="$O" EXTRA_ENV="$E" "$HERE/memtest.sh" boot "$n"
done
