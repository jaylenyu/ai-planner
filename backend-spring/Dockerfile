# syntax=docker/dockerfile:1
#
# 빌드 컨텍스트는 저장소 루트를 가정한다:
#   docker build -f backend-spring/Dockerfile -t ai-planner-backend-spring .
# 마이그레이션은 앱 기동 시 Flyway가 수행하므로 별도 단계가 없다.

# Stage 1: Build
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /workspace

# 의존성 레이어 캐시: 빌드 스크립트/래퍼만 먼저 복사해 의존성을 받는다
COPY backend-spring/gradlew ./gradlew
COPY backend-spring/gradle ./gradle
COPY backend-spring/settings.gradle.kts backend-spring/build.gradle.kts ./
RUN --mount=type=cache,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon dependencies >/dev/null

COPY backend-spring/src ./src

# TODO: regions.json이 backend-spring/src/main/resources 로 이관되면 아래 COPY와 주석을 제거한다.
#       이관 전에는 기존 NestJS 쪽 파일을 클래스패스 리소스로 복사한다(경로는 RegionService 로더와 맞출 것).
COPY backend/src/shared/region/regions.json ./src/main/resources/regions.json

# 테스트는 CI(ci-spring.yml)에서 수행하므로 이미지 빌드에서는 생략
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon bootJar -x test \
 && cp "$(ls build/libs/*.jar | grep -v -- '-plain.jar' | head -n1)" app.jar

# Stage 2: Runtime
FROM eclipse-temurin:21-jre-alpine AS runner
WORKDIR /app

RUN addgroup -g 1001 -S app && adduser -S app -u 1001 -G app \
 && chown app:app /app

COPY --from=builder --chown=app:app /workspace/app.jar ./app.jar
USER app

# 소형 인스턴스 기본값. 환경변수 JAVA_OPTS로 통째로 덮어쓸 수 있다.
ENV PORT=4000
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError"

EXPOSE 4000
# interval/timeout/retries는 기존과 동일. JVM 기동이 Node보다 느려 start-period만 늘렸다.
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=3 \
  CMD wget --no-verbose --tries=1 --spider http://localhost:4000/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
