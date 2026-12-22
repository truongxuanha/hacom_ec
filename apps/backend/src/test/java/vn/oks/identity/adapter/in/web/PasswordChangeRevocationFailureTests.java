package vn.oks.identity.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;
import static vn.oks.jooq.identity.Tables.USERS;

import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.session.data.redis.RedisIndexedSessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/**
 * A new password under which an old session still lives is worse than no new password: when the sessions cannot be ended
 * (the store is down) the password stays as it was and the person is told to try again.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class PasswordChangeRevocationFailureTests {

    private static final String PASSWORD = "correct horse battery";
    private static final String NEW_PASSWORD = "a brand new passphrase";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordHasher hasher;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private DSLContext dsl;

    @MockitoSpyBean
    private RedisIndexedSessionRepository sessionRepository;

    private String address = "";
    private User admin;

    @BeforeEach
    void createTheAdmin() {
        address = "admin-" + UUID.randomUUID() + "@oks.vn";
        admin = User.createBootstrapAdmin(UserId.newId(), Email.of(address), "Site Admin", hasher.hash(PASSWORD));
        transaction.executeWithoutResult(status -> users.insert(admin));
    }

    @AfterEach
    void removeTheAdmin() {
        doCallRealMethod().when(sessionRepository).findByPrincipalName(anyString());
        transaction.executeWithoutResult(status ->
                dsl.deleteFrom(USERS).where(USERS.ID.eq(admin.id().value())).execute());
    }

    @Test
    void sessionsThatCannotBeEndedLeaveThePasswordAsItWas() throws Exception {
        TestBrowser browser = new TestBrowser(mvc, "203.0.113.7");
        browser.login(address, PASSWORD).andExpect(status().isOk());
        doThrow(new RedisConnectionFailureException("the store went away"))
                .when(sessionRepository)
                .findByPrincipalName(anyString());

        browser.write(
                        "/api/v1/auth/password",
                        "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(PASSWORD, NEW_PASSWORD))
                .andExpect(status().isServiceUnavailable());

        User stored = users.findById(admin.id()).orElseThrow();
        assertThat(hasher.matches(PASSWORD, stored.passwordHash())).isTrue();
        assertThat(stored.passwordChangeRequired()).isTrue();
        assertThat(stored.version()).isEqualTo(admin.version());
        assertThat(dsl.fetchCount(
                        AUDIT_LOG,
                        AUDIT_LOG
                                .ENTITY_ID
                                .eq(admin.id().value().toString())
                                .and(AUDIT_LOG.ACTION.eq("identity.password-changed"))))
                .isZero();
    }
}
