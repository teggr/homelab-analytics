FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY tracker tracker
COPY backend backend
RUN ./mvnw -B -q -DskipTests package

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl \
  && rm -rf /var/lib/apt/lists/* \
  && useradd --system --uid 10001 --home-dir /data homelab \
  && mkdir -p /data && chown homelab /data
COPY --from=build /src/backend/target/backend-0.1.0-SNAPSHOT.jar /app/app.jar
USER 10001
ENV HOMELAB_DATA_DIR=/data \
    HOMELAB_SECURE_COOKIE=true
VOLUME /data
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
