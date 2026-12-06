# infra/

서버에 흩어져 있던 Docker/nginx/systemd 설정의 **단일 출처**다. 새 서버는 이 디렉터리만으로 구축한다.
(이전 절차: `docs/ops/lightsail-migration.md`)

```
infra/
  compose/
    prod.yml        postgres + backend + frontend. deploy.yml 이 서버 /srv/apps/ai-planner/compose.yml 로 동기화
    test.yml        test 스택(평소 정지). deploy-test.yml 이 /srv/apps/ai-planner-test/compose.yml 로 동기화
    edge.yml        nginx + certbot(profile ops). 서버 /srv/infra/compose/edge.yml
  nginx/
    nginx.conf                  전역(body 1m, 로그 형식, 레이트 리밋 include)
    conf.d/ai-planner.conf      prod 서버 블록
    conf.d/test.conf.disabled   test 서버 블록(평소 비활성, 활성화 절차는 파일 상단)
    snippets/                   ssl-params, proxy-common, proxy-upgrade, security-headers, rate-limit
  server/
    bootstrap.sh                새 서버 멱등 구축(AL2023)
    docker-daemon.json          로그 상한 + live-restore
    sysctl.d/99-ai-planner.conf swappiness
    systemd/                    certbot-renew, pg-backup, docker-prune (service + timer)
    setup-test-server.sh        test 스택 최초 설정(DB 롤 분리 등, 수동 실행)
  backup/pg-backup.sh           DB 백업(7일 보관, 선택적 오프사이트)
  env/                          환경변수 이름 목록(값 없음)
```

## 서버 배치

저장소의 `infra/` 전체가 서버 `/srv/infra/` 로 복사된다(`bootstrap.sh` 가 수행). 앱 스택은 별도 디렉터리다.

```
/srv/infra/                 compose/ nginx/ backup/ server/ env/   (이 저장소의 infra/)
/srv/apps/ai-planner/       compose.yml(deploy.yml 이 동기화), .env, secrets/ga4-sa.json   (비밀은 저장소에 없다)
/etc/letsencrypt, /var/www/certbot
```

## 구성 요약

- 요청 흐름: Cloudflare DNS(DNS only) -> `infra-nginx`(80/443) -> `ai-planner-frontend:3000` / `ai-planner-backend:4000`(도커 네트워크 `proxy-net`, 컨테이너 이름으로 접근).
- 보안 헤더 단일 출처: nginx 가 HSTS/nosniff/Referrer-Policy, Next(`frontend/next.config.ts`)가 CSP/X-Frame-Options/Permissions-Policy. 업스트림 중복은 `proxy_hide_header` 로 제거.
- 프론트 컨테이너는 `env_file` 이 없다. 런타임에 읽는 변수만 `compose/prod.yml` 의 `environment` 에 있다. 프론트 코드가 새 `process.env.X` 를 읽기 시작하면 compose 와 `env/frontend.env.example` 에도 추가해야 한다.
- 헬스체크와 `NODE_OPTIONS` 는 compose 가 단일 출처다(Dockerfile 에 없다). 이미지를 compose 없이 `docker run` 하면 헬스체크가 없다.

## 로컬 검증

```bash
# nginx 문법(인증서 경로는 임시 더미 파일로 대체해야 한다)
docker run --rm -v "$PWD/infra/nginx/nginx.conf:/etc/nginx/nginx.conf:ro" -v "$PWD/infra/nginx/conf.d:/etc/nginx/conf.d:ro" \
  -v "$PWD/infra/nginx/snippets:/etc/nginx/snippets:ro" -v <더미-letsencrypt-디렉터리>:/etc/letsencrypt:ro nginx:1.29-alpine nginx -t
# compose (prod.yml 은 같은 디렉터리의 .env 를 읽는다)
docker compose -f infra/compose/edge.yml config -q
shellcheck infra/server/bootstrap.sh infra/backup/pg-backup.sh
```

## nginx 변경 적용(서버)

```bash
sudo cp -a /srv/infra/nginx /srv/infra/nginx.bak-$(date +%F)     # 백업
# (파일 반영 후)
docker exec infra-nginx nginx -t && docker exec infra-nginx nginx -s reload
```
