package vn.oks.identity.adapter.in.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;
import static vn.oks.jooq.identity.Tables.USERS;

import com.jayway.jsonpath.JsonPath;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/**
 * What the browser really receives when someone signs in. A real server, because MockMvc does not show what the session
 * filter does with the response.
 */
// The prod setting of the Secure flag, to see that it reaches the cookie. The test client sends the cookie by hand.
@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "server.servlet.session.cookie.secure=true")
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class SessionCookieTests {

    private static final String PASSWORD = "correct horse battery";

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordHasher hasher;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private StringRedisTemplate valkey;

    @Autowired
    private ApplicationContext context;

    private User admin;

    @BeforeEach
    void createTheAdmin() {
        admin = User.createBootstrapAdmin(
                UserId.newId(), Email.of("cookie-" + UUID.randomUUID() + "@oks.vn"), "Admin", hasher.hash(PASSWORD));
        transaction.executeWithoutResult(status -> users.insert(admin));
    }

    @AfterEach
    void removeTheAdmin() {
        transaction.executeWithoutResult(status ->
                dsl.deleteFrom(USERS).where(USERS.ID.eq(admin.id().value())).execute());
    }

    @Test
    void sessionCookieHasHardenedAttributes() {
        ResponseEntity<String> response = login();

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        List<String> cookies = cookies(response, "OKS_SESSION=");
        assertThat(cookies)
                .singleElement()
                .asString()
                .contains("Path=/;", "Secure", "HttpOnly", "SameSite=Lax")
                // It ends with the browser session, and for the app by the idle time: no lifetime for the browser to
                // keep.
                .doesNotContain("Max-Age", "Expires", "Domain");

        // The cookie names a session that is in Valkey, and belongs to the user.
        String sessionId =
                new String(Base64.getDecoder().decode(cookies.getFirst().split("[=;]")[1]), UTF_8);
        assertThat(valkey.hasKey("oks:session:sessions:" + sessionId)).isTrue();
        assertThat(valkey.keys("oks:session:sessions:*")).isNotEmpty();
        assertThat(sessions().findByPrincipalName(admin.id().value().toString()))
                .containsOnlyKeys(sessionId);
    }

    /**
     * The token the visitor held is taken back and a new one is given in the same answer, readable by the script, while
     * the session cookie is not.
     */
    @Test
    void loginTakesBackTheCsrfCookieAndGivesANewReadableOne() {
        String before = csrfToken();

        ResponseEntity<String> response = post(before, admin.email().value(), PASSWORD);

        assertThat(cookies(response, "XSRF-TOKEN="))
                .hasSize(2)
                .satisfiesExactly(
                        taken -> assertThat(taken).startsWith("XSRF-TOKEN=;"),
                        given -> assertThat(given)
                                .doesNotStartWith("XSRF-TOKEN=;")
                                .doesNotContain(before, "HttpOnly", "Max-Age", "Domain")
                                .contains("Path=/"));
    }

    @Test
    void refusedLoginSetsNoSessionCookie() {
        String token = csrfToken();

        ResponseEntity<String> response = post(token, admin.email().value(), "wrong horse battery");

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(cookies(response, "OKS_SESSION=")).isEmpty();
    }

    private ResponseEntity<String> login() {
        return post(csrfToken(), admin.email().value(), PASSWORD);
    }

    private String csrfToken() {
        ResponseEntity<String> response =
                client().get().uri("/api/v1/auth/csrf").retrieve().toEntity(String.class);
        return Objects.requireNonNull(JsonPath.<String>read(Objects.requireNonNull(response.getBody()), "$.token"));
    }

    private ResponseEntity<String> post(String token, String email, String password) {
        return client().method(HttpMethod.POST)
                .uri("/api/v1/auth/login")
                .header(HttpHeaders.COOKIE, "XSRF-TOKEN=" + token)
                .header("X-XSRF-TOKEN", token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))
                .exchange((sent, response) -> ResponseEntity.status(response.getStatusCode())
                        .headers(response.getHeaders())
                        .body(response.bodyTo(String.class)));
    }

    private static List<String> cookies(ResponseEntity<String> response, String prefix) {
        return response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE).stream()
                .filter(cookie -> cookie.startsWith(prefix))
                .toList();
    }

    private RestClient client() {
        return RestClient.create("http://localhost:" + port);
    }

    @SuppressWarnings("unchecked")
    private FindByIndexNameSessionRepository<Session> sessions() {
        return context.getBean(FindByIndexNameSessionRepository.class);
    }
}
