# Build the Vue frontend with a Node version supported by Vite 6 / Vitest 4.
FROM node:20-alpine AS frontend
WORKDIR /workspace/frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# Build the Spring Boot fat jar with the project's Gradle wrapper on Java 17.
FROM gradle:7.6.4-jdk17 AS backend
WORKDIR /workspace
COPY . .
COPY --from=frontend /workspace/frontend/dist ./frontend/dist
# 多模块后 fat jar 产自 rulelog-platform 子模块（不是根目录 build/libs）
RUN chmod +x ./gradlew \
    && ./gradlew :rulelog-platform:bootJar --no-daemon \
    && find rulelog-platform/build/libs -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' -exec cp {} /workspace/app.jar \;

# Keep the runtime image small; Java 17 runs this Java 17-targeted application.
FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S rulelog && adduser -S -G rulelog rulelog
WORKDIR /app
RUN mkdir -p /data && chown rulelog:rulelog /data
COPY --from=backend --chown=rulelog:rulelog /workspace/app.jar ./app.jar
# 按容器内存限制设置堆上限，避免容器 OOM 前 JVM 自己缩小；UTF-8 保证日志/参数中文
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Dfile.encoding=UTF-8"
USER rulelog
EXPOSE 8080
# Actuator health（仅暴露 /actuator/health）供编排系统探针；wget 来自 busybox
HEALTHCHECK --interval=30s --timeout=3s --start-period=30s --retries=3 \
    CMD wget -qO- "http://127.0.0.1:${PORT:-8080}/actuator/health" >/dev/null || exit 1
CMD ["sh", "-c", "exec java -Dserver.port=${PORT:-8080} -jar /app/app.jar"]
