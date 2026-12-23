# The image holds the jar that was built and tested outside it: the jOOQ code generation and the tests need Docker, and a
# build has none. Build the jar first, then the image:
#   ./mvnw package        (CI: the jar that passed ./mvnw verify)
#   docker build -t oks-backend .
# Works with both the classic builder and BuildKit.
#
# Both stages use the same base image, pinned by the digest of its multi-architecture index (the tag alone moves whenever
# the publisher rebuilds it, so two builds of one commit could differ). Dependabot (docker ecosystem, .github/dependabot.yml)
# moves the tag and the digest together. By hand: docker pull eclipse-temurin:25-jre, and take the "Digest:" line it prints.

# Stage 1: split the jar into layers (dependencies change rarely, the application's own code on every commit).
FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a AS extract
WORKDIR /build
COPY target/backend-*.jar application.jar
# No --launcher: the JVM's AOT cache can only describe classes it loads from jar files on the class path, and Spring Boot's
# launcher loads them from nested jars through its own class loader. Without it the extracted application.jar lists its
# libraries (lib/*.jar) in its manifest and starts with a plain "java -jar", which is what the cache needs.
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# Stage 2: JRE only, non-root user.
FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
# The pinned base is as old as its last rebuild, and the distribution publishes fixes (libc, shadow, ...) between rebuilds, so
# the runtime stage upgrades the operating system packages it already has: no new package is installed, and the apt lists are
# removed again. (The extract stage only runs the JDK tool and ships nothing, so it is left alone.)
# This makes a build depend on the day it was made: the same commit built on two days can hold different package versions
# (the base image itself stays the pinned one). A cached layer would keep the packages of the day it was built, so the value
# below is part of the cache key: CI passes a value that changes every day (--build-arg), a local build leaves it empty and
# keeps the cache until the base moves. The ARG must stay immediately before the RUN it is meant to invalidate, and the RUN
# must name it (the echo also prints it in the build log): a build argument that no command reads may not reach the cache key.
ARG PACKAGE_UPGRADE_STAMP=
RUN echo "Upgrading the operating system packages, stamp: '${PACKAGE_UPGRADE_STAMP}'" \
    && apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get -y --no-install-recommends -o Dpkg::Options::=--force-confold upgrade \
    && rm -rf /var/lib/apt/lists/*
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
# Least-changing layer first. The files stay owned by root and read-only to the application. (The spring-boot-loader layer
# is empty without --launcher, so it is not copied.)
COPY --from=extract /build/extracted/dependencies/ ./
COPY --from=extract /build/extracted/snapshot-dependencies/ ./
COPY --from=extract /build/extracted/application/ ./

# Training run for the JVM's AOT cache (Java 25): the application starts once, Spring stops it when the context has been
# created, and the JVM writes what it loaded and linked to app.aot. The next start reads that instead of doing it again,
# which is what makes a new instance ready sooner when the service scales out.
# The aot-training profile gives the application everything it needs and connects to nothing (no PostgreSQL or Valkey
# exists during a build); it is listed last because the profile listed last wins over the worker role's settings.
# The cache is only valid for these jars, at these paths, on this JVM: it is made here, in the stage that runs.
# The builder may add variables of its own to the environment of a RUN step, and BuildKit does (v0.35 on a GitHub runner; a
# local build may not): OTEL_TRACES_EXPORTER=otlp, OTEL_EXPORTER_OTLP_TRACES_PROTOCOL=grpc and
# OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=unix:///dev/otel-grpc.sock. Spring Boot maps OTEL_* variables onto its properties with
# priority over every file, so they would switch the trace export back on here, and the OTLP gRPC exporter refuses a unix:
# endpoint, so the context would never be created. This run therefore starts without any OTEL_* variable (they are removed
# from the shell of this RUN only: ENV is untouched, and the container started from the image reads what its operator sets).
RUN for name in $(env | sed -n 's/^\(OTEL_[A-Za-z0-9_]*\)=.*/\1/p'); do unset "$name"; done \
    && java -XX:AOTCacheOutput=/app/app.aot -Dspring.context.exit=onRefresh \
    -Dspring.profiles.active=api,worker,aot-training -jar application.jar

USER app
# 8080: application, 8081: management (health, metrics), internal only.
EXPOSE 8080 8081
# Size the heap from the container memory limit; fail fast on OOM so Docker restarts the container.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -XX:AOTCache=/app/app.aot"
# Select the role at runtime: SPRING_PROFILES_ACTIVE=prod,api or prod,worker (prod,migrate for the migration step).
ENTRYPOINT ["java", "-jar", "application.jar"]
