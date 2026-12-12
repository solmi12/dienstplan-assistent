# Backend image: build with Maven inside Docker, run on a small Java 21 runtime.
# Same image for every home (also on a home's own server); everything installation-specific comes from env vars:
#   DB_URL                       jdbc:postgresql://<host>:5432/<db>
#   DB_USER / DB_PASSWORD        table owner, used only by Flyway (migrations)
#   DB_APP_USER / DB_APP_PASSWORD the app itself (row-level security applies; created by Flyway V2)
#   KEYCLOAK_ISSUER_URI          e.g. https://login.example.org/realms/dienstplan
#   CORS_ALLOWED_ORIGINS         browser origin(s) of the Angular app
#   PLANNER_TIME_LIMIT           optional, default 30s
# No profile is active: the dev data (db/devdata) is never loaded in this image.
#
# Build:  docker build -t dienstplan-backend backend/
# Run:    docker run --env-file <file> -p 8080:8080 dienstplan-backend

# ---- build stage ----
FROM eclipse-temurin:24-jdk AS build
WORKDIR /src
# Maven wrapper and pom first: dependencies are cached as a layer until pom.xml changes
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
# Retried: a short network hiccup on the build machine (seen in CI: Maven download failed after 0.2 s) must not fail
# the whole build
RUN for try in 1 2 3; do ./mvnw -q -B dependency:go-offline && exit 0; echo "Download failed, retry in 10 s"; sleep 10; done; exit 1
COPY src/ src/
# Tests run in CI (they need Docker for Testcontainers), not in the image build
RUN ./mvnw -q -B package -DskipTests && cp target/dienstplan-backend-*.jar /app.jar

# ---- run stage ----
FROM eclipse-temurin:24-jre
# The base image lags behind Ubuntu's security fixes (openssl, libc, ...): install them at build time
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/*
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /app.jar app.jar
USER app
EXPOSE 8080
# Use up to 75 % of the container's memory limit for the heap
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
