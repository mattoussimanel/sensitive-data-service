# Stage 1: build the jar (tests run in CI and locally, not while building the image).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -Dmaven.test.skip=true package

# Stage 2: run on a Java 21 JRE, as a non-root user.
FROM eclipse-temurin:25-jre
RUN useradd --system --no-create-home --uid 10001 sds
WORKDIR /app
COPY --from=build /build/target/sensitive-data-service-*.jar /app/app.jar
USER sds
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
