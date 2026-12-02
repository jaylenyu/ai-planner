# 인증·세션·남용 방어 (백엔드)

대상: `backend/` (Spring). 상태는 전부 **단일 인스턴스 인메모리**(재시작 시 초기화)이고, 모든 구조는 최대 항목 수와 TTL 이 있다.
Redis 를 쓰는 환경(REDIS_HOST 설정)에서는 `RedisService` 가 Redis 를 그대로 쓰고, 없거나 연결 실패 시에만 인메모리로 대체한다.
설정은 `application.yml` 의 `app.security.*` (근거 주석 포함).

## 방어 요약

| 방어 | 동작 | 기본값 |
|---|---|---|
| 인메모리 폴백 | `RedisService` 가 Redis 없이도 TTL·최대 키 수가 있는 저장소로 동작 (잠금, 쿨다운, 시도 횟수) | 최대 20,000 키, 항목당 TTL(미지정 시 24h 상한) |
| 로그인 잠금 | 이메일+IP 쌍 5회 실패 → 10분 잠금, 같은 쌍이 다시 잠기면 2배(최대 2시간). 이메일 단독 20회/10분, IP 단독 30회/10분도 잠금 | 문구는 기존과 동일 |
| 응답 시간 균일화 | 없는 이메일/소셜 전용 계정도 더미 BCrypt 비교, 잠금도 없는 이메일에 동일 적용 | - |
| 레이트 리밋 | 엔드포인트별 고정 창(IP / 이메일 / 전체), 초과 시 429 + `Retry-After` | 아래 표 |
| Turnstile | `app.security.turnstile.required=true` 면 키 없이 기동 실패, 토큰 누락·실패 거부 | `false` |
| 클라이언트 IP | `ClientIpResolver` 하나로 통일. 사설 peer 일 때만 XFF 의 오른쪽 hop 사용 | `trust-forwarded-for=true` |
| AI 일일 한도 | 인증 뒤 userId 로 원자적 카운트(비로그인은 IP) | `DAILY_API_LIMIT`(500) |
| 비밀번호 재설정 | 토큰 원자적 1회 소비, 완료 시 refresh 전체 폐기, 비밀번호 8~32자 | - |
| 이메일 변경 | 이메일이 있는 계정은 현재 비밀번호(소셜 전용은 password-setup 인증 토큰) 재확인, 이메일 없는 계정의 등록은 인증 코드만, refresh 전체 폐기 | - |
| 인증 코드 | `INCR` 결과로 판정, 상수 시간 비교, 이메일당 일일 20회, 재전송이 시도 횟수를 초기화하지 않음 | 코드당 5회 |
| JWT | 목적 토큰(`purpose`/`typ`)은 액세스로 거부, 시작 시 비밀키 32바이트 미만 거부 | - |
| 링크 쿠키 | `Secure` (app.url 이 https 면 자동) | `app.security.secure-cookies` 로 강제 |

## 레이트 리밋 기본값

고정 창, 0 은 해당 차원 비활성. IP 는 공유기/학교 NAT 를, 이메일은 사람이 재시도하는 횟수를, 전체는 SMTP 비용·토큰 추측 상한을 기준으로 잡았다.

| 규칙 | 창 | IP | 이메일 | 전체 |
|---|---|---|---|---|
| login | 60s | 20 | 10 | - |
| admin-login | 60s | 10 | 5 | - |
| request-code | 1h | 20 | 5 | 300 |
| verify-code | 10m | 30 | 15 | - |
| forgot-password | 1h | 10 | 3 | 100 |
| reset-password | 10m | 10 | - | - |
| register | 1h | 10 | - | - |
| email-check | 60s | 30 | - | - |
| oauth-exchange | 60s | 30 | - | - |

필터는 보안 체인 안(CORS 뒤, JWT 필터 앞)에서 `POST` 만 검사한다. 이메일 한도가 있는 규칙은 요청 본문(8KB 상한)에서 `email` 만 읽고 본문을 그대로 컨트롤러에 넘긴다.

## 클라이언트 IP 와 nginx

기본값(`TRUST_FORWARDED_FOR=true`, `TRUSTED_PROXY_HOPS=1`)은 켜져 있다. prod 는 항상 nginx 뒤라서 꺼 두면 모든 사용자가 nginx 컨테이너 IP 하나로 보여
IP 기준 한도·잠금을 전원이 공유하기 때문이다. `.env` 설정을 빠뜨려도 장애가 나지 않는다.

- 소켓 상대가 사설/루프백 주소일 때만 `X-Forwarded-For` 를 본다. 공인 IP 가 컨테이너에 직접 붙으면 헤더를 무시한다(위조 방지).
- 맨 앞(클라이언트가 임의로 넣을 수 있는) 항목이 아니라 오른쪽에서 `TRUSTED_PROXY_HOPS` 번째 항목을 쓴다.
  nginx 가 `$proxy_add_x_forwarded_for` 로 이어붙이든 `$remote_addr` 로 덮어쓰든 오른쪽 끝이 nginx 가 본 실제 클라이언트다.
- 헤더가 없거나 비정상이면 소켓 주소를 쓴다. 로컬 개발(루프백 직접 호출)도 그대로 동작한다.
- 끄려면 `TRUST_FORWARDED_FOR=false`. Spring 의 `server.forward-headers-strategy` 는 쓰지 않는다(요청 스킴/주소 전체를 바꾸므로 범위가 넓다).

배포 전 확인(1순위): nginx 가 프록시 헤더를 **이어붙이거나 덮어쓰는지** 확인한다 (`proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;` 또는 `$remote_addr`).
`X-Forwarded-For` 를 아예 전달하지 않으면 소켓(nginx) 주소가 쓰여 IP 한도가 공용이 되고,
nginx 앞에 CDN/로드밸런서가 하나 더 있으면 `TRUSTED_PROXY_HOPS=2` 로 올린다.

## Turnstile 켜는 순서

1. `.env` 에 `TURNSTILE_SECRET_KEY` 를 설정하고 배포한다 (`request-code` 는 이미 토큰을 보낸다).
2. 프론트가 `forgot-password` 요청에 `captchaToken` 을 보내도록 배포한다 (로그인 실패 후 CAPTCHA 를 쓰려면 `login` 에도).
3. `.env` 에 `TURNSTILE_REQUIRED=true`. 키가 없으면 앱이 시작되지 않고 오류 메시지에 이유가 나온다.
4. (선택) 로그인 실패 누적 후 CAPTCHA: `app.security.login-lock.captcha-after-fails` 를 1 이상으로. 프론트가 `LoginRequest.captchaToken` 을 보낼 때만 켠다.

`required=false` 이면 이전과 같다(키 없으면 우회, 있으면 `request-code` 만 검증).

## 한계

- 단일 인스턴스 전제. 인스턴스를 늘리면 잠금·한도가 인스턴스별로 따로 센다(그때는 Redis 사용). 재시작하면 초기화된다.
- 잠금 상태는 메모리 상한(키 수)을 넘으면 Caffeine 이 덜 쓰이는 항목부터 제거한다. 한도는 키 폭주 공격을 IP 한도가 먼저 막도록 잡았다.
- 인증 코드 시도 횟수는 재전송으로 초기화되지 않는다: 5번 틀린 사용자는 시도 카운터(10분)가 끝나야 새 코드로 다시 시도할 수 있다.

## 사용자에게 보이는 변화 (프론트 영향)

- 이메일 변경(`PATCH /api/auth/email`): 이메일이 이미 있는 계정은 비밀번호 계정이면 `currentPassword`, 소셜 전용이면 `verifyToken`(password-setup 흐름)이 필요하다. 이메일이 아직 없는 소셜 전용 계정의 '이메일 등록'은 기존대로 새 이메일의 인증 코드 통과만으로 가능하다(코드 일일 한도·레이트 리밋은 적용). 어느 경우든 성공 시 새 토큰 쌍이 오고 다른 세션은 로그아웃된다.
- 비밀번호 재설정 최소 길이 6 → 8, 최대 32. 완료 시 모든 기기에서 로그아웃.
- 429 응답에 `Retry-After` 헤더.
- `forgot-password` 는 `captchaToken` 선택 필드가 생겼다(`TURNSTILE_REQUIRED=true` 일 때 필수).
