# SplitGrid backend multi-stage build (Java 21 + Maven 3.9.9)
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
RUN groupadd -r splitgrid && useradd -r -g splitgrid -u 10001 splitgrid
WORKDIR /app
COPY --from=build /workspace/target/splitgrid-backend-*.jar /app/app.jar
RUN mkdir -p /var/run/splitgrid-chaos && chown -R splitgrid:splitgrid /app /var/run/splitgrid-chaos
USER splitgrid
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
