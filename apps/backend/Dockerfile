# Build stage: tests run in CI, so the image build only packages the application.
# Works with both the classic builder and BuildKit.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
# Separate layer: dependencies are downloaded again only when pom.xml changes.
RUN ./mvnw -B -q dependency:go-offline
COPY src/ src/
# Not offline: dependency:go-offline does not resolve the compiler's annotationProcessorPaths (Error Prone, NullAway).
RUN ./mvnw -B -q package -DskipTests \
 && java -Djarmode=tools -jar target/backend-*.jar extract --layers --launcher --destination /extracted

# Runtime stage: JRE only, non-root user, layered for better Docker cache reuse.
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER app
# 8080: application, 8081: management (health, metrics), internal only.
EXPOSE 8080 8081
# Size the heap from the container memory limit; fail fast on OOM so Docker restarts the container.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
# Select the role at runtime: SPRING_PROFILES_ACTIVE=prod,api or prod,worker.
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
