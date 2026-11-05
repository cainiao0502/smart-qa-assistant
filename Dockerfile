# ---- 构建阶段：Maven + JDK 21 ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app

# 先拷贝 pom 利用 Docker 层缓存下载依赖（依赖不变时跳过下载）
COPY pom.xml .
COPY ragent-framework/pom.xml ragent-framework/
COPY ragent-infra-ai/pom.xml ragent-infra-ai/
COPY ragent-bootstrap/pom.xml ragent-bootstrap/
RUN mvn -B -q -pl ragent-bootstrap -am dependency:go-offline || true

# 再拷贝源码构建
COPY ragent-framework/src ragent-framework/src
COPY ragent-infra-ai/src ragent-infra-ai/src
COPY ragent-bootstrap/src ragent-bootstrap/src
RUN mvn -B -q -pl ragent-bootstrap -am package -DskipTests

# ---- 运行阶段：JRE 21 ----
FROM eclipse-temurin:21-jre
WORKDIR /app

# 健康检查依赖 curl（JRE 基础镜像默认不带）。装完清理 apt 缓存，避免镜像膨胀。
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# 非 root 运行。目录必须在降权之前创建并 chown：
# 否则 USER ragent 之后再 mkdir 会因 /app 属主为 root 而失败。
RUN useradd --system --create-home ragent \
    && mkdir -p /app/uploads /app/data \
    && chown -R ragent:ragent /app/uploads /app/data

COPY --chown=ragent:ragent data/ data/
USER ragent

# 上传文件目录（挂载卷持久化）
VOLUME ["/app/uploads", "/app/data"]

COPY --from=build /app/ragent-bootstrap/target/ragent-bootstrap-*.jar app.jar

EXPOSE 8080

# liveness 探针不依赖外部服务（DB/Redis）：容器调度应看 liveness，
# 依赖健康由 readiness（/actuator/health/readiness）单独表达。
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS http://localhost:8080/actuator/health/liveness || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
