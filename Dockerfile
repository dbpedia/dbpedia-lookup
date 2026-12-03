# syntax=docker/dockerfile:1

# The jar is built once, on the native build platform (no QEMU). It is plain Java bytecode,
# so the same jar runs in the amd64 and the arm64 image.
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
# The tests check the example configurations
COPY examples examples
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q package && \
    cp target/lookup-*-jar-with-dependencies.jar /lookup.jar

# Only the jar, used by the release workflow:
#   docker buildx build --target jar --output type=local,dest=dist .
FROM scratch AS jar
COPY --from=build /lookup.jar /lookup.jar

FROM eclipse-temurin:21-jre
EXPOSE 8082
COPY --from=build /lookup.jar /opt/app/lookup.jar
# Lookup keeps its configuration (config.yml) and the index in /data: mount a directory there.
# Without a config.yml it starts empty; configure it over the API (GET /api describes it) or
# put a config.yml into the directory, e.g. a copy of one of the examples.
CMD [ "java", "-jar", "/opt/app/lookup.jar", "--data", "/data" ]
