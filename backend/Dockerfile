# syntax=docker/dockerfile:1
#
# 빌드 컨텍스트는 저장소 루트를 가정한다:
#   docker build -f backend/Dockerfile -t ai-planner-backend .
# 마이그레이션은 앱 기동 시 Flyway가 수행하므로 별도 단계가 없다.

# Stage 1: Build
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /workspace

# 의존성 레이어 캐시: 빌드 스크립트/래퍼만 먼저 복사해 의존성을 받는다
COPY backend/gradlew ./gradlew
COPY backend/gradle ./gradle
COPY backend/settings.gradle.kts backend/build.gradle.kts ./
RUN --mount=type=cache,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon dependencies >/dev/null

COPY backend/src ./src

# 테스트는 CI(ci.yml 의 Backend CI)에서 수행하므로 이미지 빌드에서는 생략
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon bootJar -x test \
 && cp "$(ls build/libs/*.jar | grep -v -- '-plain.jar' | head -n1)" app.jar \
 && java -Djarmode=tools -jar app.jar extract --destination /workspace/extracted

# Stage 2: Runtime
FROM eclipse-temurin:21-jre-alpine AS runner
LABEL org.opencontainers.image.source="https://github.com/jaylenyu/ai-planner"
WORKDIR /app

RUN addgroup -g 1001 -S app && adduser -S app -u 1001 -G app \
 && chown app:app /app

# 중첩 JAR 대신 풀어낸(app.jar + lib/) 레이아웃: AppCDS 가 클래스패스 JAR 를 요구하고, 중첩 JAR 로더 오버헤드도 없다.
# lib/(의존성, 변경이 드묾)와 app.jar(앱 코드, 매 배포 변경)를 별도 레이어로 나눈다. 의존성이 그대로면 lib 레이어는
# 레지스트리/서버에서 재사용되어 pull 이 앱 jar + CDS 레이어만큼으로 줄어든다. COPY 는 파일 크기/mtime 을 보존하므로
# CDS 아카이브의 클래스패스 검증(크기/mtime)은 그대로 통과한다.
COPY --from=builder --chown=app:app /workspace/extracted/lib ./lib
COPY --from=builder --chown=app:app /workspace/extracted/app.jar ./app.jar
USER app

# AppCDS: 컨텍스트를 refresh 까지만 올려(DB/외부 호출 없음) 로드된 클래스를 동적 아카이브로 저장한다.
# 아카이브 클래스의 메타데이터는 mmap 된 파일(회수 가능한 file 페이지)에 있어 anon 메타스페이스가 줄고 기동도 빨라진다.
# 아카이브가 없거나 맞지 않으면 JVM 이 경고 없이 일반 로딩으로 폴백한다(-Xshare:auto).
RUN JWT_SECRET=cds-training-only-0123456789abcdef0123456789abcdef \
    java -XX:ArchiveClassesAtExit=/app/app.jsa -XX:+UseSerialGC -Xlog:cds=off -Xlog:cds+dynamic=off -Dspring.context.exit=onRefresh \
      -Dspring.main.banner-mode=off -Dspring.flyway.enabled=false -Dspring.jpa.hibernate.ddl-auto=none \
      -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
      -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
      -Dspring.datasource.hikari.initialization-fail-timeout=-1 -jar app.jar \
 && ls -l /app/app.jsa

# 소형 인스턴스(t3.micro, 컨테이너 한도 약 288~320MB) 기본값. 환경변수 JAVA_OPTS로 통째로 덮어쓸 수 있다.
# 근거와 실측 수치는 backend/MEMORY.md.
#  - SharedArchiveFile + ArchiveRelocationMode=0: AppCDS 를 재배치 없이 매핑(깨끗한 file 페이지, anon 약 50MB 절감)
#  - MaxRAMPercentage=45: 한도 288m -> 힙 약 130MB, 320m -> 약 144MB (한도에 비례해 늘어난다)
#  - Xmn24m: 요청 단위 임시 객체를 young 에서 정리해 old 승격/Full GC 를 줄인다
#  - TieredStopAtLevel=1: C1 만 사용 (코드캐시 -15MB, 기동 CPU -35%)
ENV PORT=4000
ENV JAVA_OPTS="-XX:SharedArchiveFile=/app/app.jsa -XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0 \
 -XX:+UseSerialGC -XX:MaxRAMPercentage=45 -Xms32m -Xmn24m -Xss512k \
 -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -XX:MaxDirectMemorySize=32m -XX:TieredStopAtLevel=1 \
 -XX:+ExitOnOutOfMemoryError"

EXPOSE 4000
# 헬스체크는 compose(infra/compose/*.yml)가 단일 출처로 정의한다.

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
