package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableWebApplicationContext;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.testsupport.TestContainers;

/**
 * The key of the storefront, {@code OKS_INTERNAL_KEY}, through the filter the application registers, with the
 * application.yml that ships and a real Valkey.
 */
@ExtendWith(OutputCaptureExtension.class)
class TrustedCallerTests {

    private static final String KEY = "kX7v2-storefront-key-of-the-tests-Qp9";
    private static final String OTHER_KEY = "kX7v2-storefront-key-of-the-tests-Qp8";
    private static final String PRODUCT = "/api/v1/products/plc-s7-200";
    private static final int PUBLIC_READ_CAPACITY = 300;

    private final WebApplicationContextRunner application = new WebApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withInitializer(
                    context -> context.getEnvironment().setConversionService(new ApplicationConversionService()))
            // Not classpath:/config/ of the tests, which switches the limiter off.
            .withPropertyValues(
                    "spring.config.location=classpath:/",
                    "spring.profiles.active=prod,api",
                    "spring.data.redis.url=redis://%s:%d"
                            .formatted(TestContainers.VALKEY.getHost(), TestContainers.VALKEY.getMappedPort(6379)))
            .withUserConfiguration(RateLimitConfiguration.class)
            .withBean(
                    ClientResources.class,
                    DefaultClientResources::create,
                    definition -> definition.setDestroyMethodName("shutdown"))
            .withBean(ProblemResponses.class, () -> mock(ProblemResponses.class))
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new);

    /** A bucket of its own for every test. */
    private final String client = "client-" + UUID.randomUUID();

    @Test
    void theRightKeyIsNotHeldAgainstThePublicReadLimit() {
        slowRefill(KEY).run(context -> {
            for (int i = 0; i <= PUBLIC_READ_CAPACITY; i++) {
                assertThat(passes(context, "GET", PRODUCT, KEY)).isTrue();
            }
            // Nothing was counted either.
            assertThat(send(context, "GET", PRODUCT, null).getHeader("RateLimit"))
                    .contains("remaining=" + (PUBLIC_READ_CAPACITY - 1));
        });
    }

    /** The first column is what the server is given, the second what the client sends; no value means none at all. */
    @ParameterizedTest
    @CsvSource(
            emptyValue = "",
            value = {
                KEY + ", " + OTHER_KEY,
                KEY + ", kX7v2",
                KEY + ", ''",
                KEY + ", ",
                "'', ''",
                "'', " + KEY,
                "'', ",
                ", ''",
                ", " + KEY
            })
    void anyOtherRequestIsCountedAsUsual(@Nullable String configured, @Nullable String sent) {
        slowRefill(configured).run(context -> {
            for (int i = 0; i < PUBLIC_READ_CAPACITY; i++) {
                assertThat(passes(context, "GET", PRODUCT, sent)).isTrue();
            }
            assertThat(passes(context, "GET", PRODUCT, sent)).isFalse();
        });
    }

    @Test
    void theRightKeyDoesNotLiftTheLoginLimit() {
        configured(KEY).run(context -> {
            for (int i = 0; i < 20; i++) {
                assertThat(passes(context, "POST", "/api/v1/auth/login", KEY)).isTrue();
            }
            assertThat(passes(context, "POST", "/api/v1/auth/login", KEY)).isFalse();
        });
    }

    /** With the groups that ship: public-read is the only one that lets the storefront off. */
    @ParameterizedTest
    @CsvSource({
        "GET, /api/v1/products/plc-s7-200, false",
        "HEAD, /api/v1/routes/plc-s7-200, false",
        "POST, /api/v1/auth/login, true",
        "POST, /api/v1/auth/password, true",
        "GET, /api/v1/search/suggest, true",
        "GET, /api/v1/admin/products/1, true"
    })
    void onlyPublicReadsAreLeftUncounted(String method, String path, boolean counted) {
        configured(KEY)
                .run(context -> assertThat(send(context, method, path, KEY).containsHeader("RateLimit"))
                        .isEqualTo(counted));
    }

    /** Too short to resist guessing, or something no header can carry unchanged, so that it would never match. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "short-secret",
                "31-characters-are-one-too-few-x",
                "a key with spaces is not one a header keeps",
                "khóa-tiếng-việt-không-gửi-được-qua-header"
            })
    void anUnusableKeyStopsStartupWithoutBeingShown(String key, CapturedOutput output) {
        configured(key).run(context -> {
            assertThat(startupFailure(context)).contains("OKS_INTERNAL_KEY").doesNotContain(key);
        });
        assertThat(output).doesNotContain(key);
    }

    @Test
    void theShortestKeyAllowedHas32Characters() {
        String key = "x".repeat(32);

        configured(key).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(send(context, "GET", PRODUCT, key).containsHeader("RateLimit"))
                    .isFalse();
        });
    }

    /** A mistake elsewhere in the same settings must not print the key with them. */
    @Test
    void theKeyIsNotShownWhenAnotherSettingIsWrong(CapturedOutput output) {
        configured(KEY)
                .withPropertyValues("oks.platform.rate-limit.enabled=flase")
                .run(context -> {
                    assertThat(startupFailure(context)).contains("flase").doesNotContain(KEY);
                });
        assertThat(output).doesNotContain(KEY);
    }

    @Test
    void theKeyIsNotPartOfTheTextOfTheSettings() {
        configured(KEY)
                .run(context -> assertThat(
                                context.getBean(RateLimitProperties.class).toString())
                        .contains("internalKey=hidden")
                        .doesNotContain(KEY));
        configured(null)
                .run(context -> assertThat(
                                context.getBean(RateLimitProperties.class).toString())
                        .contains("internalKey=not set"));
    }

    private WebApplicationContextRunner configured(@Nullable String key) {
        return key == null ? application : application.withPropertyValues("OKS_INTERNAL_KEY=" + key);
    }

    /** The shipped public-read group gives a token back every 200 ms, too fast to say which request is refused. */
    private WebApplicationContextRunner slowRefill(@Nullable String key) {
        String group = "oks.platform.rate-limit.groups[0].";
        return configured(key)
                .withPropertyValues(
                        group + "name=public-read",
                        group + "capacity=" + PUBLIC_READ_CAPACITY,
                        group + "period=10h",
                        group + "key=ip",
                        group + "patterns=GET /api/v1/**",
                        group + "fail-open=false");
    }

    /** As it is logged, with every cause. */
    private static String startupFailure(AssertableWebApplicationContext context) {
        assertThat(context).hasFailed();
        StringWriter report = new StringWriter();
        Objects.requireNonNull(context.getStartupFailure()).printStackTrace(new PrintWriter(report));
        return report.toString();
    }

    private boolean passes(AssertableWebApplicationContext context, String method, String path, @Nullable String key)
            throws ServletException, IOException {
        MockFilterChain chain = new MockFilterChain();
        send(context, method, path, key, chain);
        return chain.getRequest() != null;
    }

    private MockHttpServletResponse send(
            AssertableWebApplicationContext context, String method, String path, @Nullable String key)
            throws ServletException, IOException {
        return send(context, method, path, key, new MockFilterChain());
    }

    private MockHttpServletResponse send(
            AssertableWebApplicationContext context,
            String method,
            String path,
            @Nullable String key,
            MockFilterChain chain)
            throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(client);
        if (key != null) {
            request.addHeader("X-OKS-Internal-Key", key);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        Filter filter = Objects.requireNonNull(
                context.getBean(FilterRegistrationBean.class).getFilter());
        filter.doFilter(request, response, chain);
        return response;
    }
}
