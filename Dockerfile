# Stage 1: build the jar (tests run in CI and locally, not while building the image).
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -Dmaven.test.skip=true package

# Stage 2: run on a Java 21 JRE, as a non-root user.
FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home --uid 10001 sds
WORKDIR /app
COPY --from=build /build/target/sensitive-data-service-*.jar /app/app.jar
USER sds
EXPOSE 8080
# The heap follows the memory given to the container (3/4 of it): uploads stay in memory, and measured with four
# simultaneous uploads of 45 MB, 768 MB of heap was not enough and 1 GB was (see the README).
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
