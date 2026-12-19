package vn.oks.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Where the OTLP endpoints are configured: only the profiles that export telemetry may reference the OTEL_* variables,
 * so every other profile (tests, tools) starts without them.
 * <p>
 * Reads the real application*.yml files without starting the application.
 */
class OtelProfileConfigurationTests {

    private static final String TRACES_ENDPOINT = "management.opentelemetry.tracing.export.otlp.endpoint";
    private static final String METRICS_URL = "management.otlp.metrics.export.url";
    private static final String SAMPLING = "management.tracing.sampling.probability";

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void roleProfilesDoNotConfigureAnEndpoint() {
        runner.withPropertyValues("spring.profiles.active=api").run(context -> {
            assertThat(context.getEnvironment().getProperty(TRACES_ENDPOINT)).isNull();
            assertThat(context.getEnvironment().getProperty(METRICS_URL)).isNull();
        });
    }

    @Test
    void sampleOneRequestInTenByDefault() {
        runner.withPropertyValues("spring.profiles.active=api")
                .run(context -> assertThat(context.getEnvironment().getProperty(SAMPLING, Float.class))
                        .isEqualTo(0.1f));
    }

    @Test
    void localProfileExportsToTheDevCollectorAndSamplesEverything() {
        runner.withPropertyValues("spring.profiles.active=local").run(context -> {
            assertThat(context.getEnvironment().getProperty(TRACES_ENDPOINT))
                    .isEqualTo("http://localhost:4318/v1/traces");
            assertThat(context.getEnvironment().getProperty(METRICS_URL)).isEqualTo("http://localhost:4318/v1/metrics");
            assertThat(context.getEnvironment().getProperty(SAMPLING, Float.class))
                    .isEqualTo(1.0f);
        });
    }

    @Test
    void localEndpointsCanBeOverriddenFromTheEnvironment() {
        runner.withPropertyValues("spring.profiles.active=local", "OTEL_TRACES_URL=http://collector:4318/v1/traces")
                .run(context -> assertThat(context.getEnvironment().getProperty(TRACES_ENDPOINT))
                        .isEqualTo("http://collector:4318/v1/traces"));
    }

    @Test
    void prodProfileHasNoDefaultEndpoints() {
        runner.withPropertyValues("spring.profiles.active=prod").run(context -> {
            assertThatThrownBy(() -> context.getEnvironment().getProperty(TRACES_ENDPOINT))
                    .hasMessageContaining("OTEL_TRACES_URL");
            assertThatThrownBy(() -> context.getEnvironment().getProperty(METRICS_URL))
                    .hasMessageContaining("OTEL_METRICS_URL");
        });
    }

    @Test
    void prodProfileTakesTheEndpointsFromTheEnvironment() {
        runner.withPropertyValues(
                        "spring.profiles.active=prod",
                        "OTEL_TRACES_URL=https://otel.example/v1/traces",
                        "OTEL_METRICS_URL=https://otel.example/v1/metrics")
                .run(context -> {
                    assertThat(context.getEnvironment().getProperty(TRACES_ENDPOINT))
                            .isEqualTo("https://otel.example/v1/traces");
                    assertThat(context.getEnvironment().getProperty(METRICS_URL))
                            .isEqualTo("https://otel.example/v1/metrics");
                    assertThat(context.getEnvironment().getProperty(SAMPLING, Float.class))
                            .isEqualTo(0.1f);
                });
    }
}
