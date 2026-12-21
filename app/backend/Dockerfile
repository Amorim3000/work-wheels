FROM maven:3.9.11-eclipse-temurin-21 AS builder
WORKDIR /src
COPY pom.xml .
COPY src ./src
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-alpine
# Alpine base avoids Ubuntu 26.04's bundled /usr/bin/pebble Go CVEs; bash is kept for app/compose.yml's /dev/tcp healthcheck.
RUN apk upgrade --no-cache && apk add --no-cache bash
WORKDIR /app
COPY --from=builder /src/target/work-wheels-backend-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8080
USER 10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
