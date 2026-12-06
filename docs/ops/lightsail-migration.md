# EC2 -> Lightsail 이전 런북

목표: 월 고정비를 줄이기 위해 EC2(t3.micro) 운영을 Lightsail 1GB 인스턴스로 옮긴다. **옛 EC2는 롤백용으로 1주일 그대로 둔다.**
새 서버의 모든 설정은 저장소 `infra/`에서 온다(`infra/README.md`).

전제
- 이 런북의 PR(`chore/infra-refactor`)이 develop 에 병합돼 있고, 새 서버에 올릴 `infra/` 는 그 브랜치/커밋 기준이다.
- AWS CLI 가 이 계정의 Lightsail(서울 `ap-northeast-2`)을 쓸 수 있다.
- 새 인스턴스는 **현재와 같은 SSH 키 쌍**을 쓴다(공개키를 가져와 등록). 그래서 GitHub Secret `EC2_SSH_KEY` 는 바꾸지 않는다.
- 아래 `OLD`, `NEW` 는 각각 옛 서버/새 서버 SSH 접속 문자열이다(예: `ec2-user@<IP>`). 비밀 값은 터미널에 출력하지 않는다.

```bash
export KEY=~/Projects/res-web-server-key-pair.pem
export OLD=ec2-user@43.203.63.139        # 옛 EC2
# NEW 는 2단계에서 고정 IP 를 받은 뒤 설정: export NEW=ec2-user@<새 고정 IP>
```

---

## 0. 사전 확인 (영향 없음)

- [ ] Toss·Naver 개발자센터에 **서버 IP 허용 목록**이 있으면 새 고정 IP 를 미리 추가한다(IP 는 2단계에서 확정).
- [ ] 전환 하루 전 Cloudflare 에서 `date-planner.us`, `www` A 레코드 TTL 을 60초로 낮춘다(기존 300초 -> 이 TTL 이 지나야 효과가 난다).
- [ ] 옛 서버의 현재 배포 이미지(sha)를 적어 둔다.
  ```bash
  ssh -i $KEY $OLD "docker inspect --format '{{.Config.Image}}' ai-planner-backend ai-planner-frontend"
  ```

## 1. Lightsail 인스턴스 생성

```bash
REGION=ap-northeast-2
# SSH 키: 현재 EC2 와 같은 키의 공개키를 가져온다
ssh-keygen -y -f $KEY > /tmp/ai-planner.pub
aws lightsail import-key-pair --region $REGION --key-pair-name ai-planner-prod \
  --public-key-base64 "$(base64 < /tmp/ai-planner.pub | tr -d '\n')"
rm /tmp/ai-planner.pub

# 서울 1GB(2vCPU, 40GB). 블루프린트 Amazon Linux 2023
aws lightsail create-instances --region $REGION --instance-names ai-planner \
  --availability-zone ${REGION}a --blueprint-id amazon_linux_2023 --bundle-id micro_3_0 \
  --key-pair-name ai-planner-prod
aws lightsail get-instance --region $REGION --instance-name ai-planner --query 'instance.state.name'   # running 될 때까지
```

번들 ID 가 거부되면 `aws lightsail get-bundles --region $REGION --query "bundles[?ramSizeInGb==\`1.0\`]"` 로 확인한다.

## 2. 고정 IP + 방화벽

```bash
aws lightsail allocate-static-ip --region $REGION --static-ip-name ai-planner-ip
aws lightsail attach-static-ip   --region $REGION --static-ip-name ai-planner-ip --instance-name ai-planner
aws lightsail get-static-ip      --region $REGION --static-ip-name ai-planner-ip --query 'staticIp.ipAddress' --output text
export NEW=ec2-user@<위에서 나온 IP>

# 22/80/443 만 공개. 22 는 GitHub Actions 러너(IP 가 계속 바뀜)가 배포에 쓰므로 전체 허용 + 키 인증만 쓴다.
aws lightsail put-instance-public-ports --region $REGION --instance-name ai-planner --port-infos \
  fromPort=22,toPort=22,protocol=tcp fromPort=80,toPort=80,protocol=tcp fromPort=443,toPort=443,protocol=tcp
```

접속 확인: `ssh -i $KEY $NEW 'cat /etc/os-release | head -2; free -m'`

## 3. 서버 구축 (bootstrap)

```bash
scp -i $KEY -r infra $NEW:/tmp/infra-src
ssh -i $KEY $NEW 'sudo bash /tmp/infra-src/server/bootstrap.sh'
```

`bootstrap.sh` 가 하는 일: docker + compose 플러그인, 데몬 설정(로그 상한, live-restore), 스왑 1GB + `vm.swappiness=20`,
`/srv/apps/ai-planner`, `/srv/infra`, `/var/www/certbot`, `/srv/backups` 생성, `proxy-net` 네트워크, 타이머 3종(certbot 하루 2회, DB 백업 매일, dangling 이미지 주 1회) 활성화.
여러 번 실행해도 안전하며 `.env`/`secrets`/인증서는 건드리지 않는다.

실행 후 로그아웃/로그인(docker 그룹 적용). 확인:
```bash
ssh -i $KEY $NEW 'docker info --format "{{.LiveRestoreEnabled}}"; systemctl list-timers --no-pager | grep -E "certbot|pg-backup|docker-prune"; swapon --show; cat /proc/sys/vm/swappiness'
```

## 4. 설정·비밀·인증서 복사

### 4-1. `.env` (필요한 키만, 값은 출력하지 않는다)

옛 `.env` 의 죽은 키(NestJS 시절 `NEXT_PUBLIC_POSTHOG_*`, `POSTHOG_API_KEY` 등)는 옮기지 않는다. 키 목록은 `infra/env/*.env.example` 이다.

```bash
KEYS=$(grep -hoE '^[A-Z0-9_]+=' infra/env/*.env.example | tr -d '=' | sort -u | paste -sd'|' -)
ssh -i $KEY $OLD 'sudo cat /srv/apps/ai-planner/.env' | grep -E "^(${KEYS})=" \
  | ssh -i $KEY $NEW 'umask 077; cat > /srv/apps/ai-planner/.env'
# 키 이름만 비교(값 미출력): 새 서버에 빠진 키가 있는지
ssh -i $KEY $NEW "sed 's/=.*//' /srv/apps/ai-planner/.env | sort" > /tmp/new-keys.txt
grep -hoE '^[A-Z0-9_]+=' infra/env/*.env.example | tr -d '=' | sort -u | comm -13 /tmp/new-keys.txt -   # 출력된 키는 옛 .env 에도 없던 것(필요 여부 확인)
rm /tmp/new-keys.txt
```

- `DATABASE_URL` 의 호스트는 `postgres`(compose 서비스 이름)여야 한다. 옛 서버와 같은 값이면 그대로 쓴다.
- GA4 서비스 계정 키: `ssh $OLD 'sudo cat /srv/apps/ai-planner/secrets/ga4-sa.json' | ssh $NEW 'umask 077; cat > /srv/apps/ai-planner/secrets/ga4-sa.json'`

### 4-2. 인증서

```bash
ssh -i $KEY $OLD 'sudo tar czf - -C /etc letsencrypt' | ssh -i $KEY $NEW 'sudo tar xzf - -C /etc'
ssh -i $KEY $NEW 'sudo ls /etc/letsencrypt/live/'
```
`live/` 안의 심볼릭 링크가 tar 로 보존된다. 갱신 설정(`renewal/*.conf`)도 함께 온다.

### 4-3. compose 와 nginx

```bash
# prod compose 는 deploy.yml 이 하는 일과 같게 compose.yml 로 둔다
ssh -i $KEY $NEW 'cp /srv/infra/compose/prod.yml /srv/apps/ai-planner/compose.yml'
ssh -i $KEY $NEW 'docker compose -f /srv/infra/compose/edge.yml config -q && echo edge-ok'
```

## 5. 이미지 선 pull

0단계에서 적어 둔 sha 태그를 쓴다(옛 서버가 쓰는 것과 같은 이미지).

```bash
# GHCR 읽기 권한 PAT(read:packages)를 환경변수로 준비: export GHCR_TOKEN=...  (출력 금지)
printf '%s' "$GHCR_TOKEN" | ssh -i $KEY $NEW 'docker login ghcr.io -u jaylenyu --password-stdin'   # 토큰은 stdin 으로만 전달
ssh -i $KEY $NEW 'docker pull ghcr.io/jaylenyu/ai-planner-backend:<sha> && docker pull ghcr.io/jaylenyu/ai-planner-frontend:<sha>'
ssh -i $KEY $NEW 'docker logout ghcr.io'     # 토큰을 서버에 남기지 않는다
```

## 6. DB 덤프 -> 복원 (리허설용 1차)

```bash
# 옛 서버: 덤프(서비스는 계속 운영 중)
ssh -i $KEY $OLD 'docker exec ai-planner-postgres sh -c '"'"'pg_dump -U "$POSTGRES_USER" -d "${PGDB:-aiplanner}"'"'"' | gzip' > /tmp/aiplanner.sql.gz
gzip -t /tmp/aiplanner.sql.gz && ls -l /tmp/aiplanner.sql.gz

# 새 서버: postgres 만 기동 후 복원
ssh -i $KEY $NEW 'cd /srv/apps/ai-planner && docker compose --env-file .env up -d postgres'
ssh -i $KEY $NEW 'docker inspect --format "{{.State.Health.Status}}" ai-planner-postgres'      # healthy 확인
gunzip -c /tmp/aiplanner.sql.gz | ssh -i $KEY $NEW \
  'docker exec -i ai-planner-postgres sh -c '"'"'psql -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB"'"'"''
```

복원 후 앱 스택 기동(이미지 sha 는 5단계와 같게):
```bash
ssh -i $KEY $NEW 'cd /srv/apps/ai-planner && \
  BACKEND_IMAGE=ghcr.io/jaylenyu/ai-planner-backend:<sha> FRONTEND_IMAGE=ghcr.io/jaylenyu/ai-planner-frontend:<sha> \
  docker compose --env-file .env up -d --no-build --pull never'
ssh -i $KEY $NEW 'docker ps --format "table {{.Names}}\t{{.Status}}"'
# nginx(엣지)
ssh -i $KEY $NEW 'docker compose -f /srv/infra/compose/edge.yml up -d nginx && docker exec infra-nginx nginx -t'
```

> 새 서버 백엔드가 옛 서버와 **같은 외부 서비스**(이메일 발송, Toss, OAuth 콜백)를 쓰므로, 리허설 동안 스케줄러가 중복 실행될 수 있다.
> 리허설 중에는 필요하면 새 서버 `.env` 에 `SCHEDULER_ENABLED=false` 를 임시로 두고 전환 직전에 지운다(컨테이너 재생성 필요).

## 7. 리허설 (도메인 영향 없음: `curl --resolve`)

```bash
IP=<새 고정 IP>
R="--resolve date-planner.us:443:$IP"
curl -s $R https://date-planner.us/health                         # healthy
curl -s $R https://date-planner.us/api/version                    # java 포함
```

체크리스트(전부 통과해야 전환한다)

| 항목 | 확인 |
| --- | --- |
| 보안 헤더 중복 없음 | `curl -sI $R https://date-planner.us/ \| grep -ci '^strict-transport'` 가 **1**, `x-content-type-options`, `referrer-policy` 도 각각 1. CSP/XFO/Permissions-Policy 는 Next 값 1개씩 |
| HSTS 값 | `max-age=31536000; includeSubDomains` (preload 없음) |
| 캐시 헤더 단일 | `curl -sI $R https://date-planner.us/_next/static/<아무 파일>` 의 `cache-control` 이 1개(`public, max-age=31536000, immutable`). 이미지/폰트는 `max-age=604800` |
| CORS 프리플라이트 | `curl -si $R -X OPTIONS https://date-planner.us/api/auth/login -H 'Origin: https://date-planner.us' -H 'Access-Control-Request-Method: POST'` 가 정상(2xx). 브라우저 로그인이 실제로 되는지 확인(동일 출처라 nginx CORS 없이도 동작해야 함) |
| 레이트 리밋 429 | 로그인 엔드포인트를 빠르게 30회 POST 하면 일부 429. 같은 IP 로 `/api/auth/refresh` 는 429 가 아님 |
| 로그인 잠금 | 틀린 비밀번호 반복 시 기존과 같은 잠금 동작 |
| 공개 admin 마스킹 | `ADMIN_PUBLIC_LOGIN_ENABLED` 설정에 맞는 동작(켜진 경우 마스킹 확인) |
| admin 화면 | 관리자로 로그인해 대시보드가 429 없이 로드된다(`/api/admin/*` 동시 호출) |
| 일정 생성 smoke | 로그인 후 일정 1건 생성(`/api/plan/generate`). 6회/분 제한 안에서 정상 |
| 결제 위젯/지도 | Toss 위젯과 네이버 지도 로드(프론트 env 최소화로 누락된 변수가 없는지 전 흐름 확인) |
| 프론트 env 누락 | `docker logs ai-planner-frontend 2>&1 \| grep -iE 'undefined\|missing\|error'` |
| 데이터 대조 | 양쪽 서버에서 `docker exec ai-planner-postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "select relname, n_live_tup from pg_stat_user_tables order by 1"'` 결과를 diff(사용자 수 포함) |
| 인증서 갱신 | 도메인이 아직 옛 서버를 가리키므로 `certbot --dry-run` 은 전환 **후** 12단계에서 한다 |
| 리소스 | `docker stats --no-stream`, `free -m`, `docker inspect -f '{{.State.OOMKilled}} {{.RestartCount}}' ai-planner-backend` |
| 로그 | `docker exec infra-nginx tail -n 5 /var/log/nginx/access.log` 에 `rt=`/`urt=` 가 찍힌다 |

문제가 있는 nginx 블록만 `infra/nginx/` 에서 고쳐 `/srv/infra/nginx` 에 다시 복사하고 `docker exec infra-nginx nginx -s reload` 한다.

## 8. 전환 (리허설 통과 직후, 중단 약 5~10분)

1. 옛 서버 서비스 정지(쓰기 중단): `ssh -i $KEY $OLD 'docker stop ai-planner-frontend ai-planner-backend'`
2. **최종 덤프**를 옛 postgres 에서 다시 받는다(6단계의 덤프 명령).
3. 새 서버 DB 를 비우고 복원:
   ```bash
   ssh -i $KEY $NEW 'cd /srv/apps/ai-planner && docker compose --env-file .env stop backend frontend'
   ssh -i $KEY $NEW 'docker exec ai-planner-postgres sh -c '"'"'dropdb -U "$POSTGRES_USER" "$POSTGRES_DB" && createdb -U "$POSTGRES_USER" "$POSTGRES_DB"'"'"''
   gunzip -c /tmp/aiplanner.sql.gz | ssh -i $KEY $NEW \
     'docker exec -i ai-planner-postgres sh -c '"'"'psql -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB"'"'"''
   ssh -i $KEY $NEW 'cd /srv/apps/ai-planner && BACKEND_IMAGE=... FRONTEND_IMAGE=... docker compose --env-file .env up -d --no-build --pull never'
   ```
   (리허설 중 `SCHEDULER_ENABLED=false` 를 넣었다면 지우고 백엔드를 재생성한다.)
4. 새 서버에서 `curl --resolve` 로 `/health`, `/api/version` 재확인.
5. **Cloudflare A 레코드 변경**: `date-planner.us`, `www` 를 새 고정 IP 로(프록시는 현재처럼 DNS only). 대시보드 또는 API:
   ```bash
   # 레코드 ID 조회 후 PATCH. 토큰/존 ID 는 환경변수로, 출력 금지
   curl -s -X PATCH "https://api.cloudflare.com/client/v4/zones/$CF_ZONE/dns_records/$RECORD_ID" \
     -H "Authorization: Bearer $CF_TOKEN" -H 'Content-Type: application/json' \
     --data '{"content":"<새 고정 IP>","ttl":60}'
   ```
6. 전파 확인: `dig +short date-planner.us @1.1.1.1` 이 새 IP. 브라우저로 로그인/일정 생성 확인.
7. **GitHub 시크릿 교체**(환경 `production` 시크릿이면 `--env production` 을 붙인다. 어디에 있는지 Settings > Secrets 에서 확인):
   ```bash
   gh secret set EC2_HOST --body "<새 고정 IP>"
   # 새 서버 호스트 키 지문(appleboy 가 쓰는 형식)
   ssh-keyscan -t ed25519 <새 고정 IP> 2>/dev/null | ssh-keygen -lf - | awk '{print $2}'
   gh secret set EC2_HOST_FINGERPRINT --body "<위 출력의 SHA256:...>"
   ```
   `EC2_SSH_KEY`(같은 키 쌍을 가져왔으므로)와 `EC2_USERNAME`(`ec2-user`)은 그대로다.
   test 배포(`deploy-test.yml`)도 같은 시크릿을 쓰므로 함께 새 서버를 가리킨다.
8. **같은 PR 흐름을 main 까지 병합**(develop -> canary -> main). main push 가 `deploy.yml` 을 실행해 새 서버로 첫 배포를 하며 파이프라인(compose 동기화, 이미지 pull, 스모크, 보존 정책)이 검증된다. 병합 전에는 prod 에 영향이 없다(경로 변경은 deploy.yml 과 함께 병합되므로 새 서버 전환 후에 병합한다).

## 9. 전환 후 확인 (24시간)

- [ ] `certbot` 드라이런(이제 도메인이 새 서버): `ssh $NEW 'cd /srv/infra && docker compose -f compose/edge.yml --profile ops run --rm certbot certbot renew --dry-run --webroot -w /var/www/certbot'`
- [ ] `systemctl list-timers` 에 `certbot-renew`, `pg-backup`, `docker-prune` 가 보이고, 백업 첫 실행 후 `ls -l /srv/backups`
- [ ] `docker stats --no-stream`, `free -m`, `swapon --show`, `docker inspect -f '{{.RestartCount}}' ai-planner-backend ai-planner-frontend`(재시작 0)
- [ ] `docker logs --since 24h ai-planner-backend 2>&1 | grep -E 'WARN|ERROR' | tail`
- [ ] Toss/Naver 콜백, OAuth 로그인(Google/Kakao/Naver) 실제 동작
- [ ] 다음 달 Cost Explorer 에서 EC2·VPC 비용 소멸, Lightsail 월 $7 확인

## 10. 옛 서버 정리 (1주 관찰 후)

옛 EC2 는 **정지 상태로 1주 보관**한다(`aws ec2 stop-instances`). 이상 없으면:
EC2 종료 -> **Elastic IP 해제**(공인 IPv4 는 연결과 무관하게 과금되므로 필수) -> EBS 삭제 -> 필요 없는 보안그룹/키 정리. 겹치는 기간 추가 비용은 약 $2~3.

## 롤백

전환 후 문제가 생기면(1주 이내):
1. (새 서버에 쓰기가 있었다면) 새 서버에서 덤프를 받아 둔다: `ssh $NEW '/srv/infra/backup/pg-backup.sh'`
2. 옛 EC2 시작: `aws ec2 start-instances ...`, 컨테이너 상태 확인(`restart: unless-stopped` 라 보통 자동 기동, 정지시켰다면 `docker start ai-planner-backend ai-planner-frontend`).
3. 새 서버에서 쓰기가 있었다면 그 덤프를 옛 DB 에 복원(8단계 3번과 같은 방식).
4. Cloudflare A 레코드를 옛 IP 로 되돌린다(TTL 60초라 빠르게 반영).
5. GitHub 시크릿 `EC2_HOST`, `EC2_HOST_FINGERPRINT` 를 옛 값으로 되돌린다.
6. 되돌린 뒤에는 main 에 병합된 deploy.yml 이 새 경로(`infra/compose/prod.yml`)를 쓰므로, 옛 서버에도 `compose.yml` 이 이미 있어 배포는 동작한다. 단 nginx/systemd 개선은 옛 서버에 적용되지 않은 상태다.

## 사용자 확인·행동이 필요한 것

- Toss·Naver 개발자센터 **서버 IP 허용 목록**에 새 고정 IP 추가
- Cloudflare DNS A 레코드 변경(대시보드 또는 API 토큰 제공)
- GitHub 시크릿 `EC2_HOST`, `EC2_HOST_FINGERPRINT` 교체
- `canary.yml` 삭제 여부 결정(실행하는 곳이 없는 `:canary` 이미지 빌드. 이번 PR 은 경로/캐시 참조만 수정)
