package vn.oks.identity.adapter.in.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.identity.adapter.in.web.TestBrowser.body;
import static vn.oks.identity.adapter.in.web.TestBrowser.credentials;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;
import static vn.oks.jooq.identity.Tables.USERS;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/**
 * Sign-in, as the single-page app does it: the CSRF token from {@code GET /csrf} in a cookie and a header, the session
 * in a cookie. The session filter is in the chain, so the cookie jar below behaves like a browser's.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class AuthFlowTests {

    private static final String PASSWORD = "correct horse battery";
    private static final String SESSION_COOKIE = TestBrowser.SESSION_COOKIE;
    private static final String CSRF_COOKIE = TestBrowser.CSRF_COOKIE;
    private static final String CSRF_HEADER = TestBrowser.CSRF_HEADER;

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

    @Autowired
    private DSLContext dsl;

    @Autowired
    private StringRedisTemplate valkey;

    private String address = "";
    private User admin;

    /** A fresh address for each test: the counters of failed sign-ins are kept per address and never reset in between. */
    @BeforeEach
    void createTheAdmin() {
        address = "admin-" + UUID.randomUUID() + "@oks.vn";
        admin = User.createBootstrapAdmin(UserId.newId(), Email.of(address), "Site Admin", hasher.hash(PASSWORD));
        transaction.executeWithoutResult(status -> users.insert(admin));
    }

    @AfterEach
    void removeTheAdmin() {
        transaction.executeWithoutResult(status ->
                dsl.deleteFrom(USERS).where(USERS.ID.eq(admin.id().value())).execute());
    }

    @Test
    void loginReturnsCurrentUserAndEstablishesSession() throws Exception {
        Browser browser = new Browser();

        browser.login(address, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(admin.id().value().toString()))
                .andExpect(jsonPath("$.email").value(address))
                .andExpect(jsonPath("$.displayName").value("Site Admin"))
                .andExpect(jsonPath("$.passwordChangeRequired").value(true))
                .andExpect(jsonPath("$.roles[0]").value("ADMINISTRATOR"))
                .andExpect(jsonPath("$.permissions[0]").value("catalog:read"))
                // A sign-in must not be kept by a cache.
                .andExpect(header().string("Cache-Control", "no-store"));

        browser.read("/api/v1/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(address))
                .andExpect(jsonPath("$.passwordChangeRequired").value(true));
    }

    @Test
    void loginNormalizesEmail() throws Exception {
        new Browser().login("  " + address.toUpperCase() + " ", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordReturns401() throws Exception {
        Browser browser = new Browser();

        browser.login(address, "wrong horse battery")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("identity.invalid-credentials"))
                .andExpect(header().doesNotExist("Retry-After"));

        // Nothing was started by the refusal.
        assertThat(browser.sessionId()).isNull();
        browser.read("/api/v1/auth/me").andExpect(status().isUnauthorized());
    }

    /** Whoever asks cannot tell a wrong password from an address with no account. */
    @Test
    void unknownEmailReturnsSame401() throws Exception {
        String wrongPassword = body(new Browser().login(address, "wrong horse battery"));
        String unknownAddress = body(new Browser().login("nobody-" + UUID.randomUUID() + "@oks.vn", PASSWORD));
        String notAnAddress = body(new Browser().login("not an address", PASSWORD));

        for (String body : List.of(unknownAddress, notAnAddress)) {
            for (String field : List.of("status", "code", "title", "detail", "type")) {
                assertThat(valueOf(body, field))
                        .as(field)
                        .isEqualTo(valueOf(wrongPassword, field))
                        .isNotNull();
            }
        }
    }

    @Test
    void disabledAccountReturnsSame401() throws Exception {
        transaction.executeWithoutResult(status -> dsl.update(USERS)
                .set(USERS.ENABLED, false)
                .where(USERS.ID.eq(admin.id().value()))
                .execute());

        new Browser()
                .login(address, PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("identity.invalid-credentials"));
    }

    @Test
    void sixthAttemptAfterFiveFailuresIsThrottledEvenWithCorrectPassword() throws Exception {
        Browser browser = new Browser();
        for (int attempt = 0; attempt < 5; attempt++) {
            browser.login(address, "wrong horse battery").andExpect(status().isUnauthorized());
        }

        MockHttpServletResponse response = browser.login(address, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("identity.too-many-attempts"))
                .andReturn()
                .getResponse();

        // Whole seconds, rounded up, and never past the window of 30 minutes (the five failures were a moment ago).
        assertThat(Long.parseLong(Objects.requireNonNull(response.getHeader("Retry-After"))))
                .isBetween(1700L, 1800L);
        assertThat(browser.sessionId()).isNull();
    }

    /** The ninth failure of an address, from nine places, does not lock it; the tenth does, and so for every place. */
    @Test
    void theTenthFailureFromAnywhereLocksTheAddressButTheNinthDoesNot() throws Exception {
        for (int place = 1; place <= 9; place++) {
            new Browser("198.51.100." + place)
                    .login(address, "wrong horse battery")
                    .andExpect(status().isUnauthorized());
        }

        // Nine failures: nobody is turned away yet, the answer for the tenth is the one of a wrong password.
        new Browser("198.51.100.10")
                .login(address, "wrong horse battery")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("identity.invalid-credentials"));

        // Ten: a place that never tried, with the right password, is refused.
        new Browser("198.51.100.11")
                .login(address, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("identity.too-many-attempts"));
    }

    /** What the client is told does not depend on the trail: a refused attempt gets what it always got. */
    @Test
    void aThrottledAttemptIsAuditedAndTheClientIsToldNothingMore() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            new Browser().login(address, "wrong horse battery").andExpect(status().isUnauthorized());
        }

        MockHttpServletResponse response = new Browser()
                .login(address, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("identity.too-many-attempts"))
                .andReturn()
                .getResponse();

        // The same fields as ever, and nothing of the trail in them.
        assertThat(JsonPath.<java.util.Map<String, Object>>read(response.getContentAsString(UTF_8), "$")
                        .keySet())
                .containsExactlyInAnyOrder("type", "title", "status", "detail", "code", "instance", "traceId");
        assertThat(response.getContentAsString(UTF_8)).doesNotContain(address).doesNotContain("audit");
        assertThat(response.getHeader("Set-Cookie")).isNull();
        var rows = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ACTION.eq("identity.login-failed"))
                .and(DSL.condition("{0} ->> 'email' = {1}", AUDIT_LOG.CHANGES, address))
                .and(DSL.condition("{0} ->> 'reason' = 'throttled'", AUDIT_LOG.CHANGES))
                .fetch();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getActorType()).isEqualTo("SYSTEM");
        assertThat(rows.getFirst().getEntityId()).isNull();
        assertThat(String.valueOf(rows.getFirst())).doesNotContain(PASSWORD);
    }

    @Test
    void anAddressThatIsNoAddressIsAuditedAndAnswersLikeAWrongPassword() throws Exception {
        String typed = "not-an-address-" + UUID.randomUUID();

        String refused = body(new Browser().login(typed, PASSWORD).andExpect(status().isUnauthorized()));

        assertThat(valueOf(refused, "code")).isEqualTo("identity.invalid-credentials");
        var rows = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ACTION.eq("identity.login-failed"))
                .and(DSL.condition("{0} ->> 'email' = {1}", AUDIT_LOG.CHANGES, typed))
                .fetch();
        assertThat(rows).hasSize(1);
        assertThat(String.valueOf(rows.getFirst().getChanges()))
                .contains("malformed-email")
                .doesNotContain(PASSWORD);
        assertThat(rows.getFirst().getActorType()).isEqualTo("SYSTEM");
        assertThat(rows.getFirst().getEntityId()).isNull();
    }

    /** One subscriber holds a whole /64 of IPv6 and can pick an address in it for each try; that must not buy more tries. */
    @Test
    void failuresFromOneIpv6NetworkCountTogether() throws Exception {
        for (int attempt = 1; attempt <= 5; attempt++) {
            Browser browser = new Browser("2001:db8:1:2::" + attempt);
            browser.login(address, "wrong horse battery").andExpect(status().isUnauthorized());
        }

        new Browser("2001:db8:1:2:ffff::1")
                .login(address, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("identity.too-many-attempts"));
        // Another network is another client.
        new Browser("2001:db8:1:3::1").login(address, PASSWORD).andExpect(status().isOk());
    }

    /** The same session id that an attacker may know must not be the one that holds the sign-in. */
    @Test
    void loginRotatesSessionId() throws Exception {
        String planted = anonymousSession();
        Browser browser = new Browser();
        browser.cookies.put(SESSION_COOKIE, encode(planted));

        browser.login(address, PASSWORD).andExpect(status().isOk());

        String after = Objects.requireNonNull(browser.sessionId());
        assertThat(after).isNotEqualTo(planted);
        assertThat(sessions().findById(planted)).isNull();
        // The new session is the one found by the user, which is what ending all of their sessions relies on.
        assertThat(sessions().findByPrincipalName(admin.id().value().toString()))
                .containsOnlyKeys(after);
        // The old id gets nothing.
        browser.cookies.put(SESSION_COOKIE, encode(planted));
        browser.read("/api/v1/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void loginWithoutAnySessionStartsOne() throws Exception {
        Browser browser = new Browser();

        browser.login(address, PASSWORD).andExpect(status().isOk());

        assertThat(sessions().findByPrincipalName(admin.id().value().toString()))
                .containsOnlyKeys(Objects.requireNonNull(browser.sessionId()));
    }

    /** A token that was known before the sign-in is no use after it. */
    @Test
    void loginRotatesCsrfToken() throws Exception {
        Browser browser = new Browser();
        String before = browser.csrfToken();

        MockHttpServletResponse response = browser.login(address, PASSWORD)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        // The answer carries the new one, so the app need not ask again.
        String after = Objects.requireNonNull(browser.cookies.get(CSRF_COOKIE));
        assertThat(after).isNotEmpty().isNotEqualTo(before);
        assertThat(response.getHeaders("Set-Cookie")).anyMatch(cookie -> cookie.startsWith(CSRF_COOKIE + "=" + after));
        browser.send(post("/api/v1/auth/logout").header(CSRF_HEADER, before)).andExpect(status().isForbidden());
        browser.send(post("/api/v1/auth/logout").header(CSRF_HEADER, after)).andExpect(status().isNoContent());
    }

    @Test
    void loginWithoutCsrfIsForbidden() throws Exception {
        Browser browser = new Browser();
        browser.csrfToken();

        // No header.
        browser.send(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(address, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("platform.forbidden"));
        // A header that is not the cookie.
        browser.send(post("/api/v1/auth/login")
                        .header(CSRF_HEADER, "not-the-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(address, PASSWORD)))
                .andExpect(status().isForbidden());
        assertThat(browser.sessionId()).isNull();
    }

    @Test
    void loginWithBlankFieldsIsRejectedAsInvalid() throws Exception {
        Browser browser = new Browser();

        browser.write("/api/v1/auth/login", credentials("", PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("platform.validation-failed"));
        browser.write("/api/v1/auth/login", credentials(address, ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("platform.validation-failed"));
        browser.write("/api/v1/auth/login", "{}").andExpect(status().isBadRequest());
        // The refusals above are not failed sign-ins: none of them is counted against the address.
        for (int attempt = 0; attempt < 5; attempt++) {
            browser.login(address, "wrong horse battery").andExpect(status().isUnauthorized());
        }
    }

    @Test
    void csrfEndpointReturnsTheTokenOfTheCookie() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value(CSRF_HEADER))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn()
                .getResponse();

        Cookie cookie = Objects.requireNonNull(response.getCookie(CSRF_COOKIE));
        assertThat(cookie.isHttpOnly()).isFalse();
        // The script that sends the header reads the same value from the body or from the cookie.
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.token"))
                .isNotEmpty()
                .isEqualTo(cookie.getValue());
        // No session starts for a client that has only asked for a token.
        assertThat(response.getCookie(SESSION_COOKIE)).isNull();
    }

    @Test
    void meWithoutSessionReturns401() throws Exception {
        mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
    }

    /** A session that holds some other kind of sign-in (the fixtures of other tests do) is not one of ours. */
    @Test
    void meWithASessionOfAnotherKindOfPrincipalReturns401() throws Exception {
        Session session = sessions().createSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(
                        "alice", null, AuthorityUtils.NO_AUTHORITIES)));
        sessions().save(session);
        Browser browser = new Browser();
        browser.cookies.put(SESSION_COOKIE, encode(session.getId()));

        browser.read("/api/v1/auth/me")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
    }

    /**
     * What a stored session holds is a Java object, and a change to the class (or to Spring Security's) leaves old
     * sessions that no longer read. The browser holds the cookie and cannot drop it (HttpOnly), so such a session must
     * be no session, not a fault on every request until it expires.
     */
    @Test
    void aStoredSessionThatCannotBeReadIsNoSessionAndSignInStillWorks() throws Exception {
        Session session = sessions().createSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(
                        "alice", null, AuthorityUtils.NO_AUTHORITIES)));
        sessions().save(session);
        valkey.opsForHash()
                .put(
                        "oks:session:sessions:" + session.getId(),
                        "sessionAttr:" + HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                        "bytes that are no serialized object");
        Browser browser = new Browser();
        browser.cookies.put(SESSION_COOKIE, encode(session.getId()));

        browser.read("/api/v1/auth/me")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
        browser.read("/api/v1/auth/csrf").andExpect(status().isOk());
        browser.login(address, PASSWORD).andExpect(status().isOk());
        browser.read("/api/v1/auth/me").andExpect(status().isOk());
    }

    @Test
    void meOfAnAccountThatNoLongerExistsReturns401() throws Exception {
        Browser browser = new Browser();
        browser.login(address, PASSWORD).andExpect(status().isOk());
        transaction.executeWithoutResult(status ->
                dsl.deleteFrom(USERS).where(USERS.ID.eq(admin.id().value())).execute());

        browser.read("/api/v1/auth/me")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
    }

    /** Switching an account off ends what it can do through the session at the next look at who is signed in. */
    @Test
    void meOfAnAccountThatWasSwitchedOffReturns401() throws Exception {
        Browser browser = new Browser();
        browser.login(address, PASSWORD).andExpect(status().isOk());
        transaction.executeWithoutResult(status -> dsl.update(USERS)
                .set(USERS.ENABLED, false)
                .where(USERS.ID.eq(admin.id().value()))
                .execute());

        browser.read("/api/v1/auth/me")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
    }

    @Test
    void logoutInvalidatesSession() throws Exception {
        Browser browser = new Browser();
        browser.login(address, PASSWORD).andExpect(status().isOk());
        String sessionId = Objects.requireNonNull(browser.sessionId());
        String sessionCookie = Objects.requireNonNull(browser.cookies.get(SESSION_COOKIE));

        MockHttpServletResponse response = browser.write("/api/v1/auth/logout", null)
                .andExpect(status().isNoContent())
                .andReturn()
                .getResponse();

        assertThat(sessions().findById(sessionId)).isNull();
        // The browser is told to drop both cookies.
        assertThat(response.getHeaders("Set-Cookie"))
                .anyMatch(cookie -> cookie.startsWith(SESSION_COOKIE + "=;") && cookie.contains("Max-Age=0"))
                .anyMatch(cookie -> cookie.startsWith(CSRF_COOKIE + "=;") && cookie.contains("Max-Age=0"));
        // A copy of the old cookie, as someone who took it would hold, leads nowhere.
        Browser thief = new Browser();
        thief.cookies.put(SESSION_COOKIE, sessionCookie);
        thief.read("/api/v1/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void logoutWithoutSessionReturns401() throws Exception {
        Browser browser = new Browser();

        browser.write("/api/v1/auth/logout", null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
    }

    @Test
    void logoutNeedsTheCsrfToken() throws Exception {
        Browser browser = new Browser();
        browser.login(address, PASSWORD).andExpect(status().isOk());

        browser.send(post("/api/v1/auth/logout")).andExpect(status().isForbidden());

        browser.read("/api/v1/auth/me").andExpect(status().isOk());
    }

    @Test
    void loginAndFailureAreAudited() throws Exception {
        Browser browser = new Browser();
        browser.login(address, "wrong horse battery").andExpect(status().isUnauthorized());
        browser.login(address, PASSWORD).andExpect(status().isOk());
        browser.write("/api/v1/auth/logout", null).andExpect(status().isNoContent());

        var rows = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ENTITY_ID.eq(admin.id().value().toString()))
                .orderBy(AUDIT_LOG.OCCURRED_AT, AUDIT_LOG.ID)
                .fetch();
        assertThat(rows)
                .extracting(row -> row.getAction())
                .containsExactly("identity.login-failed", "identity.login-succeeded", "identity.logout");
        assertThat(rows.get(1).getActorId()).isEqualTo(admin.id().value());
        // The password is in no row.
        assertThat(rows).noneMatch(row -> String.valueOf(row).contains(PASSWORD));
    }

    private String anonymousSession() {
        Session session = sessions().createSession();
        sessions().save(session);
        return session.getId();
    }

    @SuppressWarnings("unchecked")
    private FindByIndexNameSessionRepository<Session> sessions() {
        return context.getBean(FindByIndexNameSessionRepository.class);
    }

    private static String encode(String sessionId) {
        return Base64.getEncoder().encodeToString(sessionId.getBytes(UTF_8));
    }

    private static @Nullable Object valueOf(String body, String field) {
        return JsonPath.read(body, "$." + field);
    }

    /** A browser of the test: its requests come from one address. */
    private final class Browser extends TestBrowser {

        Browser() {
            this("203.0.113.7");
        }

        Browser(String remoteAddress) {
            super(mvc, remoteAddress);
        }
    }
}
