# syntax=docker/dockerfile:1.7

FROM maven:3.9.15-eclipse-temurin-21 AS builder
WORKDIR /build

# 先仅拷贝 pom.xml 拉取依赖层，最大化 Docker 构建缓存命中率
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app

RUN groupadd --system --gid 1001 lotflow \
    && useradd --system --uid 1001 --gid lotflow --home /app --shell /sbin/nologin lotflow \
    && mkdir -p /data/media \
    && chown -R lotflow:lotflow /app /data/media

COPY --from=builder --chown=lotflow:lotflow /build/target/lotflow-backend-*.jar /app/app.jar

USER lotflow

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC -Djava.security.egd=file:/dev/./urandom" \
    MEDIA_ROOT="/data/media" \
    SPRING_PROFILES_ACTIVE="prod"

EXPOSE 8080

HEALTHCHECK --interval=20s --timeout=5s --start-period=35s --retries=5 \
    CMD ["sh", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3 && grep -q 'UP' <&3"]

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
