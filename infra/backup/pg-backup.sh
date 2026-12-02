#!/usr/bin/env bash
# 정기 백업 예시: pg_dump -> age 암호화 -> S3 업로드. 서버에서 사용자가 직접 설치/실행한다(CI 는 실행하지 않는다).
#
# 사전 준비(서버, 1회):
#   1) age 설치 후 키 생성(개인키는 서버 밖에 보관): age-keygen -o backup.key  ->  공개키(age1...)만 서버에 둔다
#   2) 별도 계정/버킷(버전 관리 + 수명 주기 설정) 과 쓰기 전용 IAM 정책(docs/security/iam-policies.json 의 backup-writer 참고)
#   3) /etc/ai-planner-backup.env (chmod 600) 에 아래 변수 기록:
#        BACKUP_AGE_RECIPIENT=age1...        # 공개키
#        BACKUP_S3_URI=s3://<bucket>/ai-planner/
#        (AWS 자격증명은 인스턴스 역할 권장. 정적 키를 쓰면 이 파일에 두지 말고 AWS_PROFILE 사용)
#   4) cron 예시(매일 03:10 UTC): 10 3 * * * /srv/apps/ai-planner/pg-backup.sh >> /var/log/ai-planner-backup.log 2>&1
#
# 복구 리허설(분기 1회): 별도 DB 로 복원해 행 수를 대조한다.
#   age -d -i backup.key file.sql.gz.age | gunzip | docker exec -i ai-planner-postgres sh -c 'psql -U "$POSTGRES_USER" -d aiplanner_restore'
set -euo pipefail
umask 077

# shellcheck disable=SC1091
source /etc/ai-planner-backup.env
: "${BACKUP_AGE_RECIPIENT:?}" "${BACKUP_S3_URI:?}"

POSTGRES=ai-planner-postgres
TMP_DIR=$(mktemp -d)
trap 'rm -rf "$TMP_DIR"' EXIT
ts=$(date -u +%Y%m%dT%H%M%SZ)
out="$TMP_DIR/aiplanner-$ts.sql.gz.age"

# 평문 덤프를 디스크에 남기지 않도록 파이프로 암호화한다. DB 이름/사용자는 컨테이너 환경에서 읽는다.
docker exec "$POSTGRES" sh -c 'pg_dump -U "$POSTGRES_USER" -d "${PGDB:-aiplanner}"' \
  | gzip \
  | age -r "$BACKUP_AGE_RECIPIENT" > "$out"

size=$(stat -c %s "$out")
if [ "$size" -le 1024 ]; then
  echo "[backup] FAIL: backup too small ($size bytes)" >&2
  exit 1
fi

aws s3 cp "$out" "${BACKUP_S3_URI}aiplanner-$ts.sql.gz.age" --only-show-errors --sse AES256
echo "[backup] OK aiplanner-$ts.sql.gz.age ($size bytes)"
