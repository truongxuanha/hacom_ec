package vn.oks.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.registry.otlp.OtlpMeterRegistry;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.logging.LoggingSystemProperty;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import vn.oks.TestcontainersConfiguration;

/**
 * Observability wiring of a running api instance: trace ids in structured logs, health groups and the Prometheus
 * endpoint, all served from the management port.
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
            "logging.structured.format.console=ecs",
            // Only the local and prod profiles set a traces endpoint, and without one no span exporter is ever built.
            // With it, telemetryIsNotExportedInTests can tell whether the export switch-off really works.
            "management.opentelemetry.tracing.export.otlp.endpoint=http://localhost:4318/v1/traces"
        })
// @SpringBootTest switches metrics export off; the Prometheus endpoint needs it on.
@AutoConfigureMetrics
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityTests {

    /**
     * Logging is configured once per JVM, by the first Spring context that starts, and later contexts keep that format.
     * Other test classes run first in the full suite and leave plain-text logging behind, so mark logging as not
     * configured and let this class's context apply the ECS format. Without this, the test only passes when it runs alone.
     */
    @BeforeAll
    static void reconfigureLoggingFromThisContext() {
        resetLogging();
    }

    /** Hand logging back, so the next context to start applies its own (plain text) format again. */
    @AfterAll
    static void releaseLoggingConfiguration() {
        resetLogging();
    }

    /**
     * Spring Boot copies the structured format into a system property that it never overwrites, so clearing it is part of
     * letting the next context choose its own format.
     */
    private static void resetLogging() {
        LoggingSystem.get(ObservabilityTests.class.getClassLoader()).cleanUp();
        System.clearProperty(LoggingSystemProperty.CONSOLE_STRUCTURED_FORMAT.getEnvironmentVariableName());
    }

    @Autowired
    private TraceIds traceIds;

    @Autowired
    private ObservationRegistry observations;

    @Autowired
    private ApplicationContext context;

    @LocalServerPort
    private int port;

    @LocalManagementPort
    private int managementPort;

    @Test
    void requestLogsCarryTraceId(CapturedOutput out) {
        RestClient.create("http://localhost:" + port)
                .get()
                .uri("/api/v1/_fixtures/log")
                .retrieve()
                .toBodilessEntity();

        String line = out.getOut()
                .lines()
                .filter(l -> l.contains("fixture-log"))
                .findFirst()
                .orElseThrow();
        assertThat(line).containsPattern("\"trace\\.id\":\"[0-9a-f]{32}\"");
    }

    @Test
    void readinessIncludesDatabaseAndValkey() {
        assertThat(managementGet("/actuator/health/readiness"))
                .contains("\"db\"")
                .contains("\"redis\"")
                .contains("\"UP\"");
    }

    @Test
    void livenessDoesNotDependOnDatabase() {
        String liveness = managementGet("/actuator/health/liveness");

        assertThat(liveness).contains("\"UP\"").doesNotContain("\"db\"");
    }

    @Test
    void prometheusEndpointIsExposedOnManagementPort() {
        assertThat(managementGet("/actuator/prometheus")).contains("jvm_memory_used_bytes");
    }

    @Test
    void traceIdIsAvailableInsideAnObservation() {
        Optional<String> inside =
                Observation.createNotStarted("test.observation", observations).observe(() -> traceIds.current());

        assertThat(inside).hasValueSatisfying(id -> assertThat(id).matches("[0-9a-f]{32}"));
    }

    @Test
    void traceIdIsEmptyOutsideATracedScope() {
        assertThat(traceIds.current()).isEmpty();
    }

    /** Test-wide configuration (src/test/resources/config/application.yml) keeps every OTLP exporter from being built. */
    @Test
    void telemetryIsNotExportedInTests() {
        assertThat(context.getBeansOfType(SpanExporter.class)).isEmpty();
        assertThat(context.getBeansOfType(OtlpMeterRegistry.class)).isEmpty();
    }

    private String managementGet(String path) {
        String body = RestClient.create("http://localhost:" + managementPort)
                .get()
                .uri(path)
                .retrieve()
                .body(String.class);
        return Objects.requireNonNull(body, path);
    }
}
