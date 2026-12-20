package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import vn.oks.TestcontainersConfiguration;

/**
 * Valkey is down before the limiter has ever reached it. It has a Valkey of its own, stopped once the application is up:
 * the indexed session repository will not start without one, whatever the limiter does.
 */
@SpringBootTest(
        properties = {"oks.platform.rate-limit.enabled=true", "spring.session.data.redis.configure-action=none"})
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
// The context would keep trying to reach the stopped server.
@DirtiesContext
// One instance for the class, so that @BeforeAll runs after the application has started.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RateLimitValkeyDownTests {

    /** Far below the client's own defaults (60 s), and roomy enough for a busy build machine. */
    private static final Duration FAST = Duration.ofSeconds(2);

    private static final GenericContainer<?> VALKEY =
            new GenericContainer<>(DockerImageName.parse("valkey/valkey:9.2-alpine")).withExposedPorts(6379);

    @DynamicPropertySource
    static void ownValkey(DynamicPropertyRegistry registry) {
        VALKEY.start();
        TestcontainersConfiguration.registerAllButValkey(registry);
        registry.add(
                "spring.data.redis.url", () -> "redis://%s:%d".formatted(VALKEY.getHost(), VALKEY.getMappedPort(6379)));
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private ConfigurableListableBeanFactory beans;

    @BeforeAll
    void stopValkey() {
        // Starting the application must not have connected the limiter: the image build starts it without Valkey.
        assertThat(beans.containsSingleton("rateLimitProxyManager")).isFalse();
        VALKEY.stop();
    }

    @AfterAll
    void removeValkey() {
        VALKEY.stop();
    }

    @Test
    void failsOpenForPublicReadWhenValkeyDown() throws Exception {
        double before = backendErrors("public-read");

        fast(get("/api/v1/_fixtures/public-versioned"))
                .andExpect(status().isOk())
                // Nothing is known about the bucket, so nothing is claimed.
                .andExpect(header().doesNotExist("RateLimit"));

        assertThat(backendErrors("public-read") - before).isEqualTo(1);
    }

    /** With a valid CSRF token, so the request gets as far as the limiter. */
    @Test
    void failsClosedForLoginWhenValkeyDown() throws Exception {
        double before = backendErrors("login");

        for (int attempt = 0; attempt < 2; attempt++) {
            fast(post("/api/v1/auth/login").with(csrf()))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("platform.service-unavailable"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        }

        assertThat(backendErrors("login") - before).isEqualTo(2);
    }

    private ResultActions fast(MockHttpServletRequestBuilder request) throws Exception {
        long started = System.nanoTime();
        ResultActions result = mvc.perform(request);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(FAST);
        return result;
    }

    private double backendErrors(String group) {
        Counter counter =
                meters.find("oks.ratelimit.backend-errors").tag("group", group).counter();
        return counter == null ? 0 : counter.count();
    }
}
