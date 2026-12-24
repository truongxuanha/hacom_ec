package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableWebApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import vn.oks.platform.web.ProblemResponses;

/**
 * The kill switch, {@code oks.platform.rate-limit.enabled}. Read against the application*.yml files that ship: only
 * {@code classpath:/}, not the {@code classpath:/config/} of the tests, which switches the limiter off.
 */
@ExtendWith(OutputCaptureExtension.class)
class RateLimitSwitchTests {

    private static final String PROPERTY = "oks.platform.rate-limit.enabled";
    private static final String SWITCHED_OFF = "Rate limiting is switched off";
    private static final String MISSING_KEY = "OKS_INTERNAL_KEY";

    private final WebApplicationContextRunner shipped = new WebApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withInitializer(
                    context -> context.getEnvironment().setConversionService(new ApplicationConversionService()))
            // Nothing listens on port 1. The address is also set as the property itself, not only through VALKEY_URL:
            // the local profile sets spring.data.redis.url (the Valkey of docker-compose, port 6380), which wins over
            // the placeholder and lets the login attempt through whenever that Valkey is running.
            .withPropertyValues(
                    "spring.config.location=classpath:/",
                    "VALKEY_URL=redis://localhost:1",
                    "spring.data.redis.url=redis://localhost:1")
            .withUserConfiguration(RateLimitConfiguration.class)
            .withBean(
                    ClientResources.class,
                    DefaultClientResources::create,
                    definition -> definition.setDestroyMethodName("shutdown"))
            .withBean(ProblemResponses.class, () -> mock(ProblemResponses.class))
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new);

    @ParameterizedTest
    @ValueSource(strings = {"spring.profiles.active=local,api,worker", "spring.profiles.active=prod,api"})
    void shippedConfigurationHasLimitingOn(String profiles, CapturedOutput output) {
        shipped.withPropertyValues(profiles).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(loginIsLimited(context)).isTrue();
        });

        assertThat(output).doesNotContain(SWITCHED_OFF);
    }

    /** Without the key all visitors of the storefront share the limit of one address. */
    @Test
    void aProductionApiWithoutTheKeyOfTheStorefrontSaysSoOnce(CapturedOutput output) {
        shipped.withPropertyValues("spring.profiles.active=prod,api")
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(output).containsOnlyOnce(MISSING_KEY).containsPattern("WARN.*" + MISSING_KEY);
    }

    @ParameterizedTest
    @CsvSource({
        "'prod,api', kX7v2-storefront-key-of-the-tests-Qp9",
        "'prod,worker', ''",
        "'local,api,worker', ''",
    })
    void nobodyElseIsToldAboutTheKey(String profiles, String key, CapturedOutput output) {
        shipped.withPropertyValues("spring.profiles.active=" + profiles, "OKS_INTERNAL_KEY=" + key)
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(output).doesNotContain(MISSING_KEY);
        if (!key.isEmpty()) {
            assertThat(output).doesNotContain(key);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "FALSE"})
    void falseSwitchesLimitingOffAndSaysSo(String value, CapturedOutput output) {
        shipped.withPropertyValues(PROPERTY + "=" + value).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(loginIsLimited(context)).isFalse();
        });

        // One line, as text or as JSON: the layout depends on which classes ran before in this JVM.
        assertThat(output).containsPattern("WARN.*" + SWITCHED_OFF);
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "TRUE"})
    void trueKeepsLimitingOn(String value) {
        shipped.withPropertyValues(PROPERTY + "=" + value)
                .run(context -> assertThat(loginIsLimited(context)).isTrue());
    }

    /** An empty value or a slip must stop the application, not take the limits away. */
    @ParameterizedTest
    @ValueSource(strings = {"", "yes", "1", "on", "off", "no", "0", "flase"})
    void anyOtherValueStopsStartup(String value) {
        shipped.withPropertyValues(PROPERTY + "=" + value)
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasStackTraceContaining("oks.platform.rate-limit"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RateLimitProperties.class)
    static class Properties {}

    @Test
    void limitingIsOnWhenNothingSaysOtherwise() {
        new ApplicationContextRunner()
                .withUserConfiguration(Properties.class)
                .run(context -> assertThat(context.getBean(RateLimitProperties.class))
                        .hasToString("RateLimitProperties[enabled=true, internalKey=not set, groups=[]]"));
    }

    /**
     * Whether a login attempt is held against a limit. Valkey cannot be reached here, so a limiter that is on refuses the
     * attempt (login fails closed), and one that is off lets it through.
     */
    private static boolean loginIsLimited(AssertableWebApplicationContext context) {
        MockFilterChain chain = new MockFilterChain();
        for (Object registration :
                context.getBeansOfType(FilterRegistrationBean.class).values()) {
            try {
                Objects.requireNonNull(((FilterRegistrationBean<?>) registration).getFilter())
                        .doFilter(
                                new MockHttpServletRequest("POST", "/api/v1/auth/login"),
                                new MockHttpServletResponse(),
                                chain);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (ServletException e) {
                throw new IllegalStateException(e);
            }
            return chain.getRequest() == null;
        }
        return false;
    }
}
