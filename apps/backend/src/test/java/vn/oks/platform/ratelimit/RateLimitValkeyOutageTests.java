package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
 * Valkey fails while the limiter is connected to it: first it stops answering, then it goes away. Neither may hold up
 * requests: a command times out, and while disconnected the client refuses commands instead of queueing them.
 */
@SpringBootTest(properties = "oks.platform.rate-limit.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
// The context would keep trying to reach the stopped server.
@DirtiesContext
class RateLimitValkeyOutageTests {

    private static final Duration FAST = Duration.ofSeconds(2);
    private static final String PUBLIC = "/api/v1/_fixtures/public-versioned";
    private static final String LOGIN = "/api/v1/auth/login";

    /** Of its own: this test stops it. */
    private static final GenericContainer<?> VALKEY =
            new GenericContainer<>(DockerImageName.parse("valkey/valkey:9.2-alpine")).withExposedPorts(6379);

    @DynamicPropertySource
    static void ownValkey(DynamicPropertyRegistry registry) {
        VALKEY.start();
        TestcontainersConfiguration.registerAllButValkey(registry);
        registry.add(
                "spring.data.redis.url", () -> "redis://%s:%d".formatted(VALKEY.getHost(), VALKEY.getMappedPort(6379)));
    }

    @AfterAll
    static void stopValkey() {
        VALKEY.stop();
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void decidesQuicklyWhenValkeyHangsAndWhenItGoesAway() throws Exception {
        mvc.perform(get(PUBLIC)).andExpect(header().exists("RateLimit"));
        mvc.perform(post(LOGIN).with(csrf())).andExpect(header().exists("RateLimit"));

        // The server keeps the connection and answers nothing: only a command timeout gets a request out.
        assertThat(VALKEY.execInContainer("valkey-cli", "client", "pause", "60000")
                        .getStdout())
                .contains("OK");
        fast(get(PUBLIC)).andExpect(status().isOk()).andExpect(header().doesNotExist("RateLimit"));
        fast(post(LOGIN).with(csrf())).andExpect(status().isServiceUnavailable());

        VALKEY.stop();

        // All of them together: a client that queued commands would spend its whole timeout on each.
        long started = System.nanoTime();
        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(get(PUBLIC)).andExpect(status().isOk());
            mvc.perform(post(LOGIN).with(csrf())).andExpect(status().isServiceUnavailable());
        }
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(FAST);
    }

    private ResultActions fast(MockHttpServletRequestBuilder request) throws Exception {
        long started = System.nanoTime();
        ResultActions result = mvc.perform(request);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(FAST);
        return result;
    }
}
