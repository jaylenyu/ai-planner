#!/usr/bin/env bash
# 새 서버(Amazon Linux 2023 x86_64, Lightsail 1GB 기준) 구축 스크립트. 사용자가 서버에서 직접 실행한다(CI 는 실행하지 않는다).
#
# 사용:
#   1) 저장소의 infra/ 디렉터리를 서버로 복사한다(예: scp -r infra ec2-user@<서버>:/tmp/infra-src).
#   2) sudo bash /tmp/infra-src/server/bootstrap.sh
#
# 멱등: 여러 번 실행해도 안전하다. 이미 있는 것은 건너뛰거나 같은 상태로 맞춘다.
# 절대 건드리지 않는 것: /srv/apps/*/.env, /srv/apps/*/secrets, /etc/letsencrypt(인증서), 도커 볼륨(DB 데이터).
#
# 환경변수(선택):
#   APP_USER         배포/운영 계정(기본: SUDO_USER, 없으면 ec2-user). docker 그룹에 추가된다.
#   INFRA_SRC        복사해 올 infra/ 디렉터리(기본: 이 스크립트의 상위 디렉터리)
#   SWAP_MB          스왑 파일 크기(MB, 기본 1024). 이미 /swapfile 이 있으면 그대로 둔다.
#   COMPOSE_VERSION  설치할 docker compose 플러그인 버전(기본 v5.1.1, 현재 운영 서버와 동일)
#   SWAP_LANGPACKS   1(기본)이면 glibc-all-langpacks(약 217MB)를 en/ko 로케일만 있는 패키지로 교체 시도
set -Eeuo pipefail
trap 'echo "[bootstrap] 실패 (exit $?, line $LINENO)" >&2' ERR

if [ "$(id -u)" -ne 0 ]; then
  echo "root 로 실행하세요: sudo bash $0" >&2
  exit 1
fi

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_SRC=${INFRA_SRC:-$(dirname "$SCRIPT_DIR")}
INFRA_DIR=/srv/infra
APP_USER=${APP_USER:-${SUDO_USER:-ec2-user}}
SWAP_MB=${SWAP_MB:-1024}
COMPOSE_VERSION=${COMPOSE_VERSION:-v5.1.1}
SWAP_LANGPACKS=${SWAP_LANGPACKS:-1}
COMPOSE_PLUGIN=/usr/local/lib/docker/cli-plugins/docker-compose

log() { echo "[bootstrap] $*"; }

# 내용이 다를 때만 복사한다. 바뀌었으면 0, 그대로면 1 을 반환한다.
install_if_changed() {
  local src="$1" dst="$2" mode="${3:-644}"
  if [ -f "$dst" ] && cmp -s "$src" "$dst"; then
    return 1
  fi
  install -D -m "$mode" "$src" "$dst"
  return 0
}

id "$APP_USER" >/dev/null 2>&1 || { echo "계정 $APP_USER 가 없습니다. APP_USER 를 지정하세요." >&2; exit 1; }
[ -f "$INFRA_SRC/compose/edge.yml" ] || { echo "INFRA_SRC($INFRA_SRC)가 infra/ 디렉터리가 아닙니다." >&2; exit 1; }

# ---------------------------------------------------------------------------
log "1/8 패키지 설치 (필요한 것만, 권장/약한 의존성 제외)"
# docker: 엔진(containerd/runc 포함). curl-minimal/openssl 은 배포 스크립트의 스모크 단계가 쓴다.
# nodejs/awscli/vim/git 등은 설치하지 않는다(운영에 필요 없다).
dnf install -y --setopt=install_weak_deps=False docker openssl curl-minimal

if [ "$SWAP_LANGPACKS" = "1" ] && rpm -q glibc-all-langpacks >/dev/null 2>&1; then
  # 전체 로케일 패키지(약 217MB) 대신 en/ko 만. 실패해도 구축은 계속한다.
  log "glibc-all-langpacks -> glibc-langpack-en/ko 교체 (217MB 절약)"
  # 두 패키지는 충돌하지 않으므로 먼저 en/ko 를 설치한 뒤 전체 로케일 패키지만 제거한다(AL2023 컨테이너에서 트랜잭션 확인).
  # 실패해도 구축은 계속한다.
  { dnf install -y --setopt=install_weak_deps=False glibc-langpack-en glibc-langpack-ko \
      && dnf remove -y glibc-all-langpacks; } \
    || log "경고: langpack 교체 실패(무시하고 계속). 필요하면 수동으로 처리하세요."
fi

# ---------------------------------------------------------------------------
log "2/8 docker compose 플러그인 ($COMPOSE_VERSION)"
if [ -x "$COMPOSE_PLUGIN" ] && "$COMPOSE_PLUGIN" version 2>/dev/null | grep -q "${COMPOSE_VERSION#v}"; then
  log "이미 설치됨"
else
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  base="https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-linux-x86_64"
  curl -fsSL "$base" -o "$tmp/docker-compose"
  curl -fsSL "$base.sha256" -o "$tmp/docker-compose.sha256"
  # 체크섬 파일은 "<sha256> *docker-compose-linux-x86_64" 형식이다. 파일명만 바꿔 검증한다.
  expected=$(awk '{print $1}' "$tmp/docker-compose.sha256")
  actual=$(sha256sum "$tmp/docker-compose" | awk '{print $1}')
  [ -n "$expected" ] && [ "$expected" = "$actual" ] || { echo "docker compose 체크섬 불일치" >&2; exit 1; }
  install -D -m 755 "$tmp/docker-compose" "$COMPOSE_PLUGIN"
fi

# ---------------------------------------------------------------------------
log "3/8 도커 데몬 설정(로그 상한 + live-restore)"
daemon_changed=0
if install_if_changed "$SCRIPT_DIR/docker-daemon.json" /etc/docker/daemon.json 644; then
  daemon_changed=1
fi
systemctl enable docker >/dev/null
if systemctl is-active --quiet docker; then
  # live-restore 는 reload(SIGHUP)로 반영된다. 로그 옵션은 새로 만드는 컨테이너부터 적용된다.
  if [ "$daemon_changed" = 1 ]; then systemctl reload docker; fi
else
  systemctl start docker
fi
usermod -aG docker "$APP_USER"

# ---------------------------------------------------------------------------
log "4/8 스왑 ${SWAP_MB}MB + vm.swappiness"
if swapon --show=NAME --noheadings | grep -q .; then
  log "스왑이 이미 활성화되어 있어 만들지 않는다: $(swapon --show=NAME,SIZE --noheadings | tr '\n' ' ')"
elif [ -e /swapfile ]; then
  chmod 600 /swapfile
  mkswap /swapfile >/dev/null
  swapon /swapfile
else
  dd if=/dev/zero of=/swapfile bs=1M count="$SWAP_MB" status=none
  chmod 600 /swapfile
  mkswap /swapfile >/dev/null
  swapon /swapfile
fi
grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab

install_if_changed "$SCRIPT_DIR/sysctl.d/99-ai-planner.conf" /etc/sysctl.d/99-ai-planner.conf 644 || true
sysctl -q -p /etc/sysctl.d/99-ai-planner.conf

# ---------------------------------------------------------------------------
log "5/8 디렉터리"
install -d -m 755 -o "$APP_USER" -g "$APP_USER" /srv/apps /srv/apps/ai-planner "$INFRA_DIR"
install -d -m 700 -o "$APP_USER" -g "$APP_USER" /srv/apps/ai-planner/secrets /srv/backups
install -d -m 755 /var/www/certbot
install -d -m 755 /etc/letsencrypt   # 인증서는 복사/발급으로 채운다. 이 스크립트는 내용을 건드리지 않는다.

# ---------------------------------------------------------------------------
log "6/8 infra/ 파일을 $INFRA_DIR 로 동기화(비밀 파일은 포함되지 않는다)"
if [ "$(readlink -f "$INFRA_SRC")" != "$(readlink -f "$INFRA_DIR")" ]; then
  for sub in compose nginx backup server; do
    install -d -m 755 "$INFRA_DIR/$sub"
    cp -a "$INFRA_SRC/$sub/." "$INFRA_DIR/$sub/"
  done
  # env 예시는 참고용이다
  install -d -m 755 "$INFRA_DIR/env"
  cp -a "$INFRA_SRC/env/." "$INFRA_DIR/env/"
fi
chmod 755 "$INFRA_DIR/backup/pg-backup.sh"
chown -R "$APP_USER":"$APP_USER" "$INFRA_DIR"

# ---------------------------------------------------------------------------
log "7/8 도커 네트워크 proxy-net"
docker network inspect proxy-net >/dev/null 2>&1 || docker network create proxy-net >/dev/null

# ---------------------------------------------------------------------------
log "8/8 systemd 타이머(certbot 갱신, DB 백업, dangling 이미지 정리)"
units_changed=0
for unit in certbot-renew pg-backup docker-prune; do
  for kind in service timer; do
    if install_if_changed "$SCRIPT_DIR/systemd/$unit.$kind" "/etc/systemd/system/$unit.$kind" 644; then
      units_changed=1
    fi
  done
done
if [ "$units_changed" = 1 ]; then systemctl daemon-reload; fi
for unit in certbot-renew pg-backup docker-prune; do
  systemctl enable --now "$unit.timer" >/dev/null
done

echo
log "완료. 확인:"
systemctl list-timers --no-pager 'certbot-renew*' 'pg-backup*' 'docker-prune*' || true
free -m | sed -n '1,3p'
docker --version
docker compose version
cat <<EOF

다음 단계(수동):
  - $APP_USER 로 다시 로그인해야 docker 그룹이 적용된다.
  - /srv/apps/ai-planner/.env 와 secrets/ga4-sa.json 을 안전한 경로로 복사한다(chmod 600).
  - /etc/letsencrypt 에 인증서를 복사하거나 새로 발급한다.
  - 엣지 기동: docker compose -f $INFRA_DIR/compose/edge.yml up -d nginx
  - 상세 절차: docs/ops/lightsail-migration.md
EOF
