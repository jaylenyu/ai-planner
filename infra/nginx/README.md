# nginx 보안 스니펫 (예시)

실제 서버의 nginx 설정은 저장소 밖(`/srv/infra/nginx/conf.d/`, 스니펫은 `/etc/nginx/snippets/`)에 있다. 이 디렉터리는 **적용 후보 설정**이며, 서버에 그대로 반영되지 않는다. 적용은 사용자가 서버에서 직접 한다(`nginx -t` 후 reload).

| 파일 | 위치(서버) | 내용 |
|---|---|---|
| `rate-limit.conf` | `conf.d/` (http 컨텍스트) | `limit_req_zone` 정의 |
| `proxy-common.conf` | `/etc/nginx/snippets/proxy-common.conf` 교체/병합 | `X-Forwarded-For` 를 `$remote_addr` 로 덮어쓰기(클라이언트 값 신뢰 금지) |
| `security-headers.conf` | `/etc/nginx/snippets/security-headers.conf` 병합 | HSTS 등 (CSP 는 프론트가 담당) |
| `server-locations.conf.example` | prod server 블록 안에 include 또는 참고 | 로그인/admin/`/api/plan/generate` 에 `limit_req` 적용, `client_max_body_size`, `server_tokens off` |

## 적용 순서

1. 서버에서 현재 설정 백업: `cp -a /srv/infra/nginx /srv/infra/nginx.bak-$(date +%F)`
2. 파일 반영 후 `docker exec <nginx> nginx -t`
3. `docker exec <nginx> nginx -s reload`
4. 확인: `curl -sI https://date-planner.us | grep -i strict-transport`, 로그인 엔드포인트를 짧은 시간에 반복 호출해 429/503 응답 확인.

주의:
- `limit_req_status 429;` 로 상태 코드를 지정한다(기본 503).
- `X-Forwarded-For` 덮어쓰기는 백엔드의 `server.forward-headers-strategy=native`(S1/S2 작업)와 짝이다. nginx 앞에 CDN/LB 가 없을 때만 `$remote_addr` 로 덮어쓴다. LB 가 생기면 `real_ip_header`/`set_real_ip_from` 으로 바꾼다.
- HSTS `preload` 는 되돌리기 어려우므로 처음에는 `max-age=300` 으로 시작해 점진적으로 늘린다.
