# ---------------------------------------------------------------------------
# MPP Guard — reproducible container image.
#
# Build:  docker build -t mpp-guard .
# Run:    docker run --rm -p 8080:8080 \
#           -e DB_URL=jdbc:postgresql://host.docker.internal:5432/mppguard \
#           mpp-guard
#
# The build stage uses the committed Maven Wrapper, so the Maven version is the
# one the project pins rather than whatever the base image happens to ship.
# ---------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk AS build

WORKDIR /workspace

COPY .mvn .mvn
COPY mvnw mvnw
COPY pom.xml pom.xml
RUN chmod +x mvnw && ./mvnw -B -q -DskipTests dependency:go-offline

COPY src src
RUN ./mvnw -B -q -DskipTests package

FROM eclipse-temurin:21-jre

RUN groupadd --system mppguard && useradd --system --gid mppguard mppguard
WORKDIR /app

COPY --from=build /workspace/target/mpp-guard-*.jar /app/mpp-guard.jar

USER mppguard
EXPOSE 8080

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/mpp-guard.jar"]
