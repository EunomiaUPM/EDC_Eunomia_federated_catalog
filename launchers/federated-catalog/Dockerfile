# syntax=docker/dockerfile:1.7
# The Federated Catalog with its web console, built from the repository root:
#   docker build -f launchers/federated-catalog/Dockerfile -t federated-catalog .
# 1. gui/ is built with Node; 2. Gradle puts it into the shaded jar (extensions/catalog-gui, under catalog-gui/);
# 3. the jar runs on a JRE. CI builds the same file (.github/workflows/container.yml).

FROM node:22-alpine AS gui
WORKDIR /src/gui
COPY gui/package.json gui/package-lock.json ./
COPY gui/vendor ./vendor
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY gui/ ./
RUN npm run build

FROM eclipse-temurin:21-jdk AS jar
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon --version >/dev/null
COPY spi ./spi
COPY extensions ./extensions
COPY launchers ./launchers
COPY --from=gui /src/gui/dist ./gui/dist
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon -q :launchers:federated-catalog:shadowJar \
 && (jar tf launchers/federated-catalog/build/libs/federated-catalog.jar | grep -qx catalog-gui/index.html \
    || (echo "the console is missing from the jar" >&2; exit 1))

FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache curl
WORKDIR /app
COPY --from=jar /src/launchers/federated-catalog/build/libs/federated-catalog.jar /app/federated-catalog.jar

USER 10001:0
# 8080 web console, 8181 management, 8282 protocol, 8383 public GNAP context (gate, verifier, federated reads, callback)
EXPOSE 8080 8181 8282 8383
ENTRYPOINT ["java", "-jar", "/app/federated-catalog.jar"]
