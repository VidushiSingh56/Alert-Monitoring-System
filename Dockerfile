# ---- Build stage: compile + assemble installDist (needs JDK) ----
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY gradlew gradlew.bat settings.gradle build.gradle ./
COPY gradle ./gradle
COPY src ./src
COPY simulator ./simulator
RUN chmod +x gradlew && ./gradlew :installDist --no-daemon

# ---- Run stage: lightweight JRE only ----
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/build/install/alertMonitoring/ ./
EXPOSE 7070
HEALTHCHECK --interval=30s --timeout=3s --start-period=30s --retries=3 \
    CMD curl -fsS http://localhost:7070/health || exit 1
CMD ["./bin/alertMonitoring"]
