#!/usr/bin/env bash
# N parallel GET /api/plan/list for the heavy user (5000 plans, ~15 MB JSON each) against `memtest.sh up`.
#   par-list.sh <n> [port]
HERE="$(cd "$(dirname "$0")" && pwd)"
PORT=${2:-4100}
H=$(python3 -c "import sys; sys.path.insert(0,'$HERE'); import load; print(load.token('memtest-secret-0123456789-abcdefghijklmnopqrstuvwxyz','00000000-0000-4000-8000-000000000fff','USER','x@y.z'))")
for _ in $(seq 1 "$1"); do
  curl -s -m 60 -o /dev/null -w "%{http_code} %{time_total}s\n" -H "Authorization: Bearer $H" "http://127.0.0.1:$PORT/api/plan/list" &
done
wait
