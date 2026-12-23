package vn.oks.identity.adapter.in.web.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The idle timeout must be a real duration: Spring Session reads zero or less as "never expire". */
class AdminSessionPropertiesTests {

    private static final String PROPERTY = "oks.identity.session.idle-timeout";

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(AdminSessionConfiguration.class);

    @Test
    void defaultsToTwoHours() {
        runner.run(context -> assertThat(
                        context.getBean(AdminSessionProperties.class).idleTimeout())
                .isEqualTo(Duration.ofHours(2)));
    }

    /** A bare number means seconds, as it does for {@code spring.session.timeout}, which gets the same text. */
    @Test
    void readsABareNumberAsSeconds() {
        runner.withPropertyValues(PROPERTY + "=900")
                .run(context -> assertThat(
                                context.getBean(AdminSessionProperties.class).idleTimeout())
                        .isEqualTo(Duration.ofMinutes(15)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1s", "59s"})
    void refusesATimeoutUnderAMinute(String value) {
        runner.withPropertyValues(PROPERTY + "=" + value)
                .run(context -> assertThat(context).hasFailed());
    }
}
