package vn.oks.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;

/** Session and Valkey settings of the real application*.yml files, read without starting the application. */
class SecurityProfileConfigurationTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            // Turns "2s" and "1s" into durations, as a Spring Boot application does.
            .withInitializer(
                    context -> context.getEnvironment().setConversionService(new ApplicationConversionService()));

    @Test
    void sessionCookieIsSecureInProd() {
        runner.withPropertyValues("spring.profiles.active=prod")
                .run(context -> assertThat(context.getEnvironment()
                                .getProperty("server.servlet.session.cookie.secure", Boolean.class))
                        .isTrue());
    }

    /** A dev machine serves plain HTTP, where a browser drops a Secure cookie. */
    @Test
    void sessionCookieIsNotForcedSecureLocally() {
        runner.withPropertyValues("spring.profiles.active=local")
                .run(context -> assertThat(context.getEnvironment().getProperty("server.servlet.session.cookie.secure"))
                        .isNull());
    }

    /** With Valkey down, a request has to fail or go on quickly instead of waiting for the client's 60s default. */
    @Test
    void valkeyTimeoutsAreShort() {
        runner.withPropertyValues("spring.profiles.active=prod").run(context -> {
            Environment environment = context.getEnvironment();
            assertThat(environment.getProperty("spring.data.redis.timeout", Duration.class))
                    .isEqualTo(Duration.ofSeconds(2));
            assertThat(environment.getProperty("spring.data.redis.connect-timeout", Duration.class))
                    .isEqualTo(Duration.ofSeconds(1));
        });
    }
}
