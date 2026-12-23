package vn.oks.platform.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** A key that expires at once would let every duplicate through, so a useless lifetime stops the application. */
class IdempotencyPropertiesTests {

    private static final String PROPERTY = "oks.platform.idempotency.ttl";

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(IdempotencyProperties.class)
    static class Properties {}

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(Properties.class);

    @Test
    void keysAreKeptForADayByDefault() {
        runner.run(context ->
                assertThat(context.getBean(IdempotencyProperties.class).ttl()).isEqualTo(Duration.ofHours(24)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1h", "59s"})
    void refusesALifetimeUnderAMinute(String value) {
        runner.withPropertyValues(PROPERTY + "=" + value)
                .run(context -> assertThat(context).hasFailed());
    }
}
