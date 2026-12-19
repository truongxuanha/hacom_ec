package vn.oks.platform.security;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import vn.oks.TestcontainersConfiguration;

/**
 * Sessions as they really travel: stored in Valkey, named by the cookie, used by the admin and auth paths only. A real
 * server, because MockMvc does not show what the session filter does with the request.
 */
// The prod setting of the Secure flag, to see that it reaches the cookie. The test client sends the cookie by hand.
@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "server.servlet.session.cookie.secure=true")
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class SessionSecurityTests {

    private static final String VERSIONED = "/api/v1/admin/_fixtures/versioned/1";
    private static final String PUBLIC = "/api/v1/_fixtures/public-versioned";
    private static final String PUBLIC_SUBMIT = "/api/v1/_fixtures/public-submit";

    @LocalServerPort
    private int port;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private StringRedisTemplate valkey;

    @Test
    void sessionCookieAuthenticatesAdminRequests() {
        String sessionId = signedInSession(sessions(), "alice");

        assertThat(send(HttpMethod.GET, VERSIONED, cookie(sessionId))
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
    }

    @Test
    void unknownSessionCookieIsUnauthenticated() {
        ResponseEntity<String> response =
                send(HttpMethod.GET, VERSIONED, cookie("00000000-0000-0000-0000-000000000000"));

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(sessionCookies(response)).isEmpty();
    }

    @Test
    void sessionCookieIsHardened() {
        String sessionId = signedInSession(sessions(), "dave");

        ResponseEntity<String> response =
                send(HttpMethod.GET, "/api/v1/admin/_fixtures/security/rotate-session", cookie(sessionId));

        assertThat(response.getStatusCode().value()).isEqualTo(204);
        assertThat(sessionCookies(response))
                .singleElement()
                .asString()
                .doesNotStartWith(cookie(sessionId) + ";")
                .contains("Path=/;", "Secure", "HttpOnly", "SameSite=Lax")
                .doesNotContain("Max-Age", "Expires", "Domain");
    }

    /**
     * The SPA reads this cookie to send the token back, so it is the one cookie scripts may see. {@code Secure} follows
     * the request: absent here over plain HTTP, whatever the setting of the session cookie says.
     */
    @Test
    void csrfCookieIsReadableByTheSpa() {
        ResponseEntity<String> response = send(HttpMethod.GET, "/api/v1/auth/csrf", null);

        assertThat(response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE))
                .singleElement()
                .asString()
                .startsWith("XSRF-TOKEN=")
                .contains("Path=/")
                .doesNotContain("HttpOnly", "Secure", "Max-Age", "Expires", "Domain");
    }

    /** What makes "end every session of this user" possible. */
    @Test
    void sessionsAreIndexedByUserName() {
        String sessionId = signedInSession(sessions(), "indexed-user");

        assertThat(sessions().findByPrincipalName("indexed-user")).containsOnlyKeys(sessionId);
        assertThat(valkey.keys("oks:session:*")).isNotEmpty();
    }

    @Test
    void adminWriteNeedsTheCsrfTokenFromTheCookie() {
        String session = cookie(signedInSession(sessions(), "bob"));

        assertThat(put(session, null)).isEqualTo(403);
        assertThat(put(session + "; XSRF-TOKEN=token", "other")).isEqualTo(403);
        assertThat(put(session, "token")).isEqualTo(403);
        assertThat(put(session + "; XSRF-TOKEN=token", "token")).isEqualTo(200);
    }

    /**
     * Public endpoints do not use the session: the cookie an admin's browser also sends to the storefront is ignored,
     * so those reads cost no Valkey round trip and keep working without Valkey.
     */
    @Test
    void publicRequestsNeverTouchTheSession() throws InterruptedException {
        String sessionId = signedInSession(sessions(), "carol");
        Instant before = lastAccess(sessionId);
        Thread.sleep(20);

        ResponseEntity<String> response = send(HttpMethod.GET, PUBLIC, cookie(sessionId));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
        assertThat(lastAccess(sessionId)).isEqualTo(before);

        // The same check does see an access from a path that uses the session.
        send(HttpMethod.GET, VERSIONED, cookie(sessionId));
        assertThat(lastAccess(sessionId)).isAfter(before);
    }

    @Test
    void cacheablePublicReadsSetNoCookie() {
        ResponseEntity<String> response = send(HttpMethod.GET, PUBLIC, null);

        assertThat(response.getHeaders().get(HttpHeaders.CACHE_CONTROL)).containsExactly("public, max-age=60");
        assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    }

    /** Otherwise anyone could fill Valkey by sending requests that are refused. */
    @Test
    void refusedRequestsStartNoSession() {
        Set<String> before = keys();

        for (String path : List.of(VERSIONED, "/api/v1/auth/me", "/nowhere")) {
            assertThat(sessionCookies(send(HttpMethod.GET, path, null)))
                    .as(path)
                    .isEmpty();
        }
        send(HttpMethod.POST, "/api/v1/nothing", null);

        assertThat(before).containsAll(keys());
    }

    /**
     * A session started on a public path gets no cookie, so no response would show it: it would sit in Valkey as an
     * orphan until it expires. Only the keys tell.
     */
    @Test
    void allowedPublicRequestsStartNoSession() {
        String adminCookie = cookie(signedInSession(sessions(), "erin"));
        Set<String> before = keys();

        assertThat(statusOf(HttpMethod.GET, PUBLIC, null)).isEqualTo(200);
        assertThat(statusOf(HttpMethod.GET, PUBLIC, adminCookie)).isEqualTo(200);
        assertThat(statusOf(HttpMethod.POST, PUBLIC_SUBMIT, null)).isEqualTo(204);
        assertThat(statusOf(HttpMethod.POST, PUBLIC_SUBMIT, adminCookie)).isEqualTo(204);

        assertThat(before).containsAll(keys());
    }

    private int statusOf(HttpMethod method, String path, @Nullable String cookies) {
        return send(method, path, cookies).getStatusCode().value();
    }

    private static List<String> sessionCookies(ResponseEntity<String> response) {
        return response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE).stream()
                .filter(cookie -> cookie.startsWith("OKS_SESSION="))
                .toList();
    }

    private Set<String> keys() {
        return Objects.requireNonNull(valkey.keys("oks:session:*"));
    }

    private Instant lastAccess(String sessionId) {
        return Objects.requireNonNull(sessions().findById(sessionId)).getLastAccessedTime();
    }

    @SuppressWarnings("unchecked")
    private FindByIndexNameSessionRepository<Session> sessions() {
        return context.getBean(FindByIndexNameSessionRepository.class);
    }

    private static String signedInSession(FindByIndexNameSessionRepository<Session> sessions, String userName) {
        Session session = sessions.createSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(
                        userName, null, AuthorityUtils.NO_AUTHORITIES)));
        sessions.save(session);
        return session.getId();
    }

    private static String cookie(String sessionId) {
        return "OKS_SESSION=" + Base64.getEncoder().encodeToString(sessionId.getBytes(UTF_8));
    }

    private int put(String cookies, @Nullable String csrfHeader) {
        var request = client().put()
                .uri(VERSIONED)
                .header(HttpHeaders.COOKIE, cookies)
                .header("If-Match", "\"3\"");
        if (csrfHeader != null) {
            request.header("X-XSRF-TOKEN", csrfHeader);
        }
        return request.exchange((sent, response) -> response.getStatusCode().value());
    }

    private ResponseEntity<String> send(HttpMethod method, String path, @Nullable String cookies) {
        var request = client().method(method).uri(path);
        if (cookies != null) {
            request.header(HttpHeaders.COOKIE, cookies);
        }
        return request.exchange((sent, response) -> ResponseEntity.status(response.getStatusCode())
                .headers(response.getHeaders())
                .body(response.bodyTo(String.class)));
    }

    private RestClient client() {
        return RestClient.create("http://localhost:" + port);
    }
}
