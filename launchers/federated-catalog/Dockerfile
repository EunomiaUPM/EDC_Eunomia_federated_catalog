# Built from the repository root:
#   ./gradlew :launchers:federated-catalog:shadowJar
#   docker build -f launchers/federated-catalog/Dockerfile -t heimdall-federated-catalog .
FROM eclipse-temurin:21-jre-alpine

RUN apk add --no-cache curl
WORKDIR /app
COPY launchers/federated-catalog/build/libs/federated-catalog.jar /app/federated-catalog.jar

USER 10001:0
# 8181 management, 8282 protocol, 8383 Heimdall webhook
EXPOSE 8181 8282 8383
ENTRYPOINT ["java", "-jar", "/app/federated-catalog.jar"]
