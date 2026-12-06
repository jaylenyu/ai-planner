#!/usr/bin/env bash
# 정기 DB 백업: pg_dump -> gzip -> /srv/backups (기본 7일 보관). systemd 타이머(infra/server/systemd/pg-backup.timer)가 매일 실행한다.
# 배포 스크립트(.github/scripts/prod-deploy.sh 의 backup 단계)도 같은 디렉터리/파일명 규칙을 쓰므로 보관 정책이 하나로 합쳐진다.
#
# 선택: 서버 밖 보관(오프사이트). /etc/ai-planner-backup.env (chmod 600)가 있으면 age 로 암호화해 S3 에 올린다.
#   BACKUP_AGE_RECIPIENT=age1...        # 공개키(개인키는 서버 밖에 보관)
#   BACKUP_S3_URI=s3://<bucket>/ai-planner/
#   (AWS 자격증명은 인스턴스 역할 또는 AWS_PROFILE 권장. 이 파일에 정적 키를 두지 않는다. age, aws CLI 는 호스트에 별도 설치해야 한다)
#   쓰기 전용 IAM 정책은 docs/security/iam-policies.json 의 backup-writer 참고.
#
# 복구 리허설(분기 1회): 별도 DB 로 복원해 행 수를 대조한다.
#   gunzip -c /srv/backups/aiplanner-<ts>.sql.gz | docker exec -i ai-planner-postgres sh -c 'psql -U "$POSTGRES_USER" -d aiplanner_restore'
set -Eeuo pipefail
umask 077

POSTGRES=ai-planner-postgres
BACKUP_DIR=${BACKUP_DIR:-/srv/backups}
RETENTION_DAYS=${RETENTION_DAYS:-7}
OFFSITE_ENV=/etc/ai-planner-backup.env

mkdir -p "$BACKUP_DIR"
ts=$(date -u +%Y%m%dT%H%M%SZ)
out="$BACKUP_DIR/aiplanner-$ts.sql.gz"
tmp="$out.tmp"
trap 'rm -f "$tmp"' EXIT

# DB 이름은 prod-deploy.sh 와 같은 규칙(aiplanner 고정, PGDB 로 덮어쓰기)
docker exec "$POSTGRES" sh -c 'pg_dump -U "$POSTGRES_USER" -d "${PGDB:-aiplanner}"' | gzip > "$tmp"
gzip -t "$tmp"

size=$(stat -c %s "$tmp")
if [ "$size" -le 1024 ]; then
  echo "[backup] FAIL: backup too small ($size bytes)" >&2
  exit 1
fi
if ! gzip -dc "$tmp" 2>/dev/null | head -c 4096 | grep -q "PostgreSQL database dump"; then
  echo "[backup] FAIL: dump header not found" >&2
  exit 1
fi
mv "$tmp" "$out"
echo "[backup] OK $out ($size bytes)"

# 보관 기간이 지난 백업 삭제(새 백업이 성공한 뒤에만)
find "$BACKUP_DIR" -name 'aiplanner-*.sql.gz' -mtime +"$RETENTION_DAYS" -delete

# 선택: 암호화 후 오프사이트 업로드. 평문 덤프를 디스크에 새로 만들지 않도록 로컬 gzip 파일을 파이프로 암호화한다.
if [ -f "$OFFSITE_ENV" ]; then
  # shellcheck disable=SC1090
  source "$OFFSITE_ENV"
  : "${BACKUP_AGE_RECIPIENT:?}" "${BACKUP_S3_URI:?}"
  enc=$(mktemp)
  trap 'rm -f "$tmp" "$enc"' EXIT
  age -r "$BACKUP_AGE_RECIPIENT" < "$out" > "$enc"
  aws s3 cp "$enc" "${BACKUP_S3_URI}aiplanner-$ts.sql.gz.age" --only-show-errors --sse AES256
  echo "[backup] offsite OK aiplanner-$ts.sql.gz.age"
fi
