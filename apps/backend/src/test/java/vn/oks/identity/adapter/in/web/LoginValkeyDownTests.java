package vn.oks.identity.adapter.in.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/**
 * Valkey goes away after the application is up. It holds the sessions and the counters of failed sign-ins, so for the
 * admin paths this is an outage, and it must show as one (503), never as a server fault (500) and never as a way in.
 * <p>
 * The Valkey is the test's own and is stopped once the context has started: the indexed session repository will not
 * start without one. The rate limiter is off here, as in every test, so the answer comes from the sign-in itself; the
 * limiter's own answer is checked in {@code RateLimitValkeyDownTests}.
 */
@SpringBootTest(properties = "spring.session.data.redis.configure-action=none")
@AutoConfigureMockMvc
@ActiveProfiles("api")
// The context would keep trying to reach the stopped server.
@DirtiesContext
// One instance for the class, so that @BeforeAll runs after the application has started.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LoginValkeyDownTests {

    /** Far below the client's own defaults (60 s), and roomy enough for a busy build machine. */
    private static final Duration FAST = Duration.ofSeconds(5);

    private static final String PASSWORD = "correct horse battery";

    /** Not {@code OKS_SESSION}: without a servlet container the name of Spring Session's cookie keeps its default. */
    private static final String SESSION_COOKIE = "SESSION";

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
    private ApplicationContext context;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordHasher hasher;

    @Autowired
    private TransactionTemplate transaction;

    private String address = "";
    private String sessionCookie = "";

    @BeforeAll
    void stopValkey() {
        address = "down-" + UUID.randomUUID() + "@oks.vn";
        User user = User.createBootstrapAdmin(UserId.newId(), Email.of(address), "Admin", hasher.hash(PASSWORD));
        transaction.executeWithoutResult(status -> users.insert(user));
        // A session that was made while there was a Valkey, as the one of an admin who is already signed in.
        Session session = sessions().createSession();
        sessions().save(session);
        sessionCookie = Base64.getEncoder().encodeToString(session.getId().getBytes(UTF_8));
        VALKEY.stop();
    }

    @AfterAll
    void removeValkey() {
        VALKEY.stop();
    }

    /** The token needs no Valkey, so the app can get as far as the sign-in; and the right password does not get in. */
    @Test
    void loginReturns503WhenValkeyDown() throws Exception {
        String token = csrfToken();

        MockHttpServletResponse response = fast(post("/api/v1/auth/login")
                        .cookie(new Cookie("XSRF-TOKEN", token))
                        .header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(address, PASSWORD)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("identity.login-unavailable"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn()
                .getResponse();

        assertThat(response.getCookie(SESSION_COOKIE)).isNull();
    }

    /** The session cannot be read, which is the store being down and not a fault in the request. */
    @Test
    void adminRequestWithASessionCookieReturns503WhenValkeyDown() throws Exception {
        fast(get("/api/v1/auth/me").cookie(new Cookie(SESSION_COOKIE, sessionCookie)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("platform.service-unavailable"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    /** No cookie, no session to read: asking for a token or being refused as a stranger still works. */
    @Test
    void requestsWithoutASessionStillAnswerWhenValkeyDown() throws Exception {
        fast(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        csrfToken();
    }

    private String csrfToken() throws Exception {
        String body = fast(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return Objects.requireNonNull(JsonPath.<String>read(body, "$.token"));
    }

    private ResultActions fast(MockHttpServletRequestBuilder request) throws Exception {
        long started = System.nanoTime();
        ResultActions result = mvc.perform(request);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(FAST);
        return result;
    }

    @SuppressWarnings("unchecked")
    private FindByIndexNameSessionRepository<Session> sessions() {
        return context.getBean(FindByIndexNameSessionRepository.class);
    }
}
