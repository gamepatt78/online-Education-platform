FROM maven:3.9.12-eclipse-temurin-21 AS build

WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2/repository mvn -B -DskipTests package

FROM eclipse-temurin:21-jre AS runtime

WORKDIR /app
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]

# Use a verified host-built JAR for isolated local rehearsals.
FROM runtime AS local-artifact
COPY --from=local_jar /learnspace-backend.jar /app/app.jar

FROM runtime AS release
COPY --from=build /workspace/target/learnspace-backend.jar /app/app.jar
