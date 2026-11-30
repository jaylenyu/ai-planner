#!/usr/bin/env bash
# Time/size of each big-response endpoint once, against the app started by `memtest.sh up`.
#   probe.sh [port]
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
PORT=${1:-4100}
SECRET="memtest-secret-0123456789-abcdefghijklmnopqrstuvwxyz"
tok() { python3 -c "import sys; sys.path.insert(0,'$HERE'); import load; print(load.token('$SECRET', '$1', '$2', '$3'))"; }
A=$(tok 00000000-0000-4000-8000-000000000003 ADMIN admin@example.test)
H=$(tok 00000000-0000-4000-8000-000000000fff USER heavy@example.test)
t() { curl -s -m 120 -o /dev/null -w "$1 -> %{http_code} %{time_total}s %{size_download}B\n" -H "Authorization: Bearer $2" "http://127.0.0.1:$PORT$1"; }
t /api/plan/list "$H"
t /api/plan/list "$H"
t /api/admin/plans "$A"
t '/api/admin/plans/list?limit=100&page=3' "$A"
t '/api/admin/plans/workspaces?limit=100' "$A"
t '/api/admin/users?limit=100' "$A"
t /api/admin/summary "$A"
t /api/admin/billing "$A"
t /api/admin/ops/api-usage "$A"
