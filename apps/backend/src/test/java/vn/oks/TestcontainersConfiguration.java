package vn.oks;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import vn.oks.testsupport.TestContainers;

/**
 * Points the application at the shared test containers and supplies the settings that production
 * requires from the environment, so tests run without any environment variables.
 * <p>
 * The app connects as {@code oks_app} (DML only) and Flyway as {@code oks_migrator}, like in production.
 * <p>
 * Settings that switch auto-configuration on or off do not belong here: this registrar runs after {@code @ConditionalOnProperty}
 * is evaluated, so they would have no effect. Those go in {@code src/test/resources/config/application.yml}
 * (OTLP export is turned off there).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    DynamicPropertyRegistrar oksTestProperties() {
        return registry -> {
            registry.add("spring.datasource.url", TestContainers.POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", () -> "oks_app");
            registry.add("spring.datasource.password", () -> "oks_app");
            registry.add("spring.flyway.user", () -> "oks_migrator");
            registry.add("spring.flyway.password", () -> "oks_migrator");
            registry.add(
                    "spring.data.redis.url",
                    () -> "redis://%s:%d"
                            .formatted(TestContainers.VALKEY.getHost(), TestContainers.VALKEY.getMappedPort(6379)));
            // Tests apply the schema themselves; production api/worker only validate.
            registry.add("oks.platform.flyway.mode", () -> "migrate");
            // Required by the JobRunr dashboard (worker role); the values are irrelevant in tests.
            registry.add("jobrunr.dashboard.username", () -> "test");
            registry.add("jobrunr.dashboard.password", () -> "test");
        };
    }
}
