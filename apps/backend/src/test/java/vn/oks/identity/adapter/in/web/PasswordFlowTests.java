package vn.oks.identity.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.identity.adapter.in.web.TestBrowser.CSRF_COOKIE;
import static vn.oks.identity.adapter.in.web.TestBrowser.CSRF_HEADER;
import static vn.oks.identity.adapter.in.web.TestBrowser.SESSION_COOKIE;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;
import static vn.oks.jooq.identity.Tables.USERS;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.RoleCode;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/**
 * The first administrator signs in with a password that was handed out, and can do nothing but change it. Changing it
 * opens the admin API in the same session and ends every other one.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class PasswordFlowTests {

    private static final String PASSWORD = "correct horse battery";
    private static final String NEW_PASSWORD = "a brand new passphrase";
    private static final String ADMIN_API = "/api/v1/admin/_fixtures/versioned/1";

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
    void adminApiBlockedUntilPasswordChanged() throws Exception {
        TestBrowser browser = signedIn();

        browser.read(ADMIN_API)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("identity.password-change-required"));
        // A write is refused for the same reason (its CSRF token is fine).
        browser.send(put(ADMIN_API).header("If-Match", "\"3\"").header(CSRF_HEADER, browser.csrfToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("identity.password-change-required"));
        browser.read("/api/v1/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordChangeRequired").value(true));
    }

    /** Without a valid token a write is refused as a request, not as a user who must change the password. */
    @Test
    void aWriteWithoutTheCsrfTokenIsForbiddenForTheUsualReason() throws Exception {
        TestBrowser browser = signedIn();

        browser.send(put(ADMIN_API).header("If-Match", "\"3\""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("platform.forbidden"));
    }

    @Test
    void logoutIsNotBlockedWhileTheChangeIsPending() throws Exception {
        TestBrowser browser = signedIn();

        browser.write("/api/v1/auth/logout", null).andExpect(status().isNoContent());
    }

    @Test
    void changePasswordUnblocksAdminApiInSameSession() throws Exception {
        TestBrowser browser = signedIn();

        changePassword(browser, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

        browser.read(ADMIN_API).andExpect(status().isOk());
        browser.read("/api/v1/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordChangeRequired").value(false));
        // The new password signs in, and the old one does not.
        new TestBrowser(mvc, "203.0.113.9").login(address, NEW_PASSWORD).andExpect(status().isOk());
        new TestBrowser(mvc, "203.0.113.9").login(address, PASSWORD).andExpect(status().isUnauthorized());
        assertThat(users.findById(admin.id()).orElseThrow().passwordChangeRequired())
                .isFalse();
    }

    /** Whoever holds a copy of the cookie of this session is out when the owner changes the password. */
    @Test
    void changePasswordSignsTheSessionInAgainUnderNewIds() throws Exception {
        TestBrowser browser = signedIn();
        String oldSession = Objects.requireNonNull(browser.sessionId());
        String oldSessionCookie = Objects.requireNonNull(browser.cookies.get(SESSION_COOKIE));
        String oldCsrf = Objects.requireNonNull(browser.cookies.get(CSRF_COOKIE));

        changePassword(browser, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

        assertThat(browser.sessionId()).isNotNull().isNotEqualTo(oldSession);
        assertThat(browser.cookies.get(CSRF_COOKIE)).isNotNull().isNotEqualTo(oldCsrf);
        assertThat(sessions().findById(oldSession)).isNull();
        assertThat(sessions().findByPrincipalName(admin.id().value().toString()))
                .containsOnlyKeys(Objects.requireNonNull(browser.sessionId()));
        TestBrowser holderOfACopy = new TestBrowser(mvc, "203.0.113.8");
        holderOfACopy.cookies.put(SESSION_COOKIE, oldSessionCookie);
        holderOfACopy.read("/api/v1/auth/me").andExpect(status().isUnauthorized());
        // The session that changed the password works on, with the token it was given.
        browser.write("/api/v1/auth/logout", null).andExpect(status().isNoContent());
    }

    @Test
    void changePasswordRevokesOtherSessions() throws Exception {
        TestBrowser a = signedIn("203.0.113.7");
        TestBrowser b = signedIn("203.0.113.8");
        b.read("/api/v1/auth/me").andExpect(status().isOk());

        changePassword(a, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

        b.read("/api/v1/auth/me")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
        a.read("/api/v1/auth/me").andExpect(status().isOk());
    }

    @Test
    void wrongCurrentPasswordReturns400() throws Exception {
        TestBrowser browser = signedIn();

        changePassword(browser, "wrong horse battery", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("identity.wrong-current-password"));

        // Nothing changed: the password is the old one and the gate is still shut.
        browser.read(ADMIN_API).andExpect(status().isForbidden());
        new TestBrowser(mvc, "203.0.113.9").login(address, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void weakNewPasswordReturns400() throws Exception {
        TestBrowser browser = signedIn();

        changePassword(browser, PASSWORD, "too short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("identity.weak-password"));
        changePassword(browser, PASSWORD, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("identity.weak-password"));

        browser.read(ADMIN_API).andExpect(status().isForbidden());
    }

    @Test
    void blankFieldsAreRejectedAsInvalid() throws Exception {
        TestBrowser browser = signedIn();

        browser.write(
                        "/api/v1/auth/password",
                        "{\"currentPassword\":\"\",\"newPassword\":\"%s\"}".formatted(NEW_PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("platform.validation-failed"));
        browser.write("/api/v1/auth/password", "{\"currentPassword\":\"%s\"}".formatted(PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("platform.validation-failed"));
    }

    @Test
    void changePasswordNeedsASignIn() throws Exception {
        changePassword(new TestBrowser(mvc, "203.0.113.7"), PASSWORD, NEW_PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
    }

    @Test
    void changePasswordNeedsTheCsrfToken() throws Exception {
        TestBrowser browser = signedIn();

        browser.send(post("/api/v1/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(passwords(PASSWORD, NEW_PASSWORD)))
                .andExpect(status().isForbidden());

        browser.read(ADMIN_API).andExpect(status().isForbidden());
    }

    /** An account that never had to change its password has the admin API from the start, and may change it too. */
    @Test
    void anAccountWithNoChangePendingHasTheAdminApiAndMayChangeItsPassword() throws Exception {
        String other = "other-" + UUID.randomUUID() + "@oks.vn";
        User settled = User.restore(
                UserId.newId(),
                Email.of(other),
                "Settled",
                hasher.hash(PASSWORD),
                false,
                true,
                Set.of(RoleCode.ADMINISTRATOR),
                null,
                0);
        transaction.executeWithoutResult(status -> users.insert(settled));
        try {
            TestBrowser browser = new TestBrowser(mvc, "203.0.113.7");
            browser.login(other, PASSWORD).andExpect(status().isOk());

            browser.read(ADMIN_API).andExpect(status().isOk());
            changePassword(browser, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
            browser.read(ADMIN_API).andExpect(status().isOk());
        } finally {
            transaction.executeWithoutResult(status -> dsl.deleteFrom(USERS)
                    .where(USERS.ID.eq(settled.id().value()))
                    .execute());
        }
    }

    @Test
    void passwordChangeIsAudited() throws Exception {
        TestBrowser browser = signedIn();
        changePassword(browser, "wrong horse battery", NEW_PASSWORD).andExpect(status().isBadRequest());
        changePassword(browser, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

        var rows = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ENTITY_ID.eq(admin.id().value().toString()))
                .orderBy(AUDIT_LOG.OCCURRED_AT, AUDIT_LOG.ID)
                .fetch();
        // Only the change that happened is in the trail.
        assertThat(rows)
                .extracting(row -> row.getAction())
                .containsExactly("identity.login-succeeded", "identity.password-changed");
        assertThat(rows.get(1).getActorId()).isEqualTo(admin.id().value());
        assertThat(rows).noneMatch(row -> String.valueOf(row).contains(PASSWORD));
        assertThat(rows).noneMatch(row -> String.valueOf(row).contains(NEW_PASSWORD));
    }

    private TestBrowser signedIn() throws Exception {
        return signedIn("203.0.113.7");
    }

    private TestBrowser signedIn(String remoteAddress) throws Exception {
        TestBrowser browser = new TestBrowser(mvc, remoteAddress);
        browser.login(address, PASSWORD).andExpect(status().isOk());
        return browser;
    }

    private static ResultActions changePassword(TestBrowser browser, String current, String next) throws Exception {
        return browser.write("/api/v1/auth/password", passwords(current, next));
    }

    private static String passwords(String current, String next) {
        return "{\"currentPassword\":%s,\"newPassword\":%s}"
                .formatted(TestBrowser.quote(current), TestBrowser.quote(next));
    }

    @SuppressWarnings("unchecked")
    private FindByIndexNameSessionRepository<Session> sessions() {
        return context.getBean(FindByIndexNameSessionRepository.class);
    }
}
