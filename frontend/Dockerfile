# syntax=docker/dockerfile:1
# Stage 1: Builder
FROM node:22-alpine AS builder
WORKDIR /app
COPY package*.json ./
# npm 다운로드 캐시를 BuildKit 캐시 마운트에 보관한다(레이어에는 남지 않는다).
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
ARG NEXT_PUBLIC_API_URL
ARG NEXT_PUBLIC_NAVER_MAP_CLIENT_ID
ARG NEXT_PUBLIC_TOSS_CLIENT_KEY
ARG NEXT_PUBLIC_SENTRY_DSN
ARG NEXT_PUBLIC_ADMIN_PUBLIC_LOGIN_ENABLED
ARG NEXT_PUBLIC_GA_MEASUREMENT_ID
ARG NEXT_PUBLIC_TURNSTILE_SITE_KEY
ARG NEXT_PUBLIC_SITE_URL
ARG REQUIRE_PUBLIC_ENV=0
ARG SENTRY_ORG
ARG SENTRY_PROJECT
ENV NEXT_TELEMETRY_DISABLED=1
ENV NEXT_PUBLIC_API_URL=$NEXT_PUBLIC_API_URL
ENV NEXT_PUBLIC_NAVER_MAP_CLIENT_ID=$NEXT_PUBLIC_NAVER_MAP_CLIENT_ID
ENV NEXT_PUBLIC_TOSS_CLIENT_KEY=$NEXT_PUBLIC_TOSS_CLIENT_KEY
ENV NEXT_PUBLIC_SENTRY_DSN=$NEXT_PUBLIC_SENTRY_DSN
ENV NEXT_PUBLIC_ADMIN_PUBLIC_LOGIN_ENABLED=$NEXT_PUBLIC_ADMIN_PUBLIC_LOGIN_ENABLED
ENV NEXT_PUBLIC_GA_MEASUREMENT_ID=$NEXT_PUBLIC_GA_MEASUREMENT_ID
ENV NEXT_PUBLIC_TURNSTILE_SITE_KEY=$NEXT_PUBLIC_TURNSTILE_SITE_KEY
ENV NEXT_PUBLIC_SITE_URL=$NEXT_PUBLIC_SITE_URL
# 기본 꺼짐. Turnstile 사이트키를 만든 뒤 워크플로 변수(build-arg)로 REQUIRE_PUBLIC_ENV=1 을 넘겨 켜면,
# 필수 공개 변수(Turnstile 사이트키, 사이트 URL)가 없을 때 빌드가 실패한다.
ENV REQUIRE_PUBLIC_ENV=$REQUIRE_PUBLIC_ENV
ENV SENTRY_ORG=$SENTRY_ORG
ENV SENTRY_PROJECT=$SENTRY_PROJECT
# SENTRY_AUTH_TOKEN(소스맵 업로드)은 ARG/ENV 가 아니라 BuildKit secret 으로만 받아 이미지 히스토리/레이어에 남기지 않는다.
# secret 이 없으면(CI dry-run 등) 환경변수가 설정되지 않고 Sentry 업로드만 건너뛴다.
#   docker build --secret id=sentry_auth_token,env=SENTRY_AUTH_TOKEN ...
RUN --mount=type=secret,id=sentry_auth_token,env=SENTRY_AUTH_TOKEN \
    npm run build

# Stage 2: Production runner
FROM node:22-alpine AS runner
LABEL org.opencontainers.image.source="https://github.com/jaylenyu/ai-planner"
WORKDIR /app
ARG NEXT_PUBLIC_TOSS_CLIENT_KEY
ARG NEXT_PUBLIC_SENTRY_DSN
ENV NODE_ENV=production
ENV HOSTNAME="0.0.0.0"
ENV NEXT_TELEMETRY_DISABLED=1
ENV NEXT_PUBLIC_TOSS_CLIENT_KEY=$NEXT_PUBLIC_TOSS_CLIENT_KEY
ENV NEXT_PUBLIC_SENTRY_DSN=$NEXT_PUBLIC_SENTRY_DSN

RUN addgroup -g 1001 -S nodejs \
 && adduser -S nextjs -u 1001

COPY --from=builder --chown=nextjs:nodejs /app/.next/standalone ./
COPY --from=builder --chown=nextjs:nodejs /app/.next/static ./.next/static
COPY --from=builder --chown=nextjs:nodejs /app/public ./public

USER nextjs

EXPOSE 3000
# 헬스체크와 NODE_OPTIONS(--max-old-space-size)는 compose(infra/compose/*.yml)가 단일 출처로 정의한다.

CMD ["node", "server.js"]
