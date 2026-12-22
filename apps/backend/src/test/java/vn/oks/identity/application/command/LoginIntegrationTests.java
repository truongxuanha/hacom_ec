package vn.oks.identity.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;
import static vn.oks.jooq.identity.Tables.USERS;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.command.LoginResult.InvalidCredentials;
import vn.oks.identity.application.command.LoginResult.Success;
import vn.oks.identity.application.command.LoginResult.Throttled;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.RoleCode;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/** The use case on the real adapters: Argon2, jOOQ and the Valkey of the test run. */
@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class LoginIntegrationTests {

    private static final String PASSWORD = "correct horse battery";
    private static final String IP = "203.0.113.7";

    private final List<UserId> created = new ArrayList<>();

    @Autowired
    private Login login;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordHasher hasher;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private DSLContext dsl;

    @AfterEach
    void removeTheUsers() {
        transaction.executeWithoutResult(status -> created.forEach(
                id -> dsl.deleteFrom(USERS).where(USERS.ID.eq(id.value())).execute()));
    }

    @Test
    void signsInAndRecordsItWithoutTouchingTheVersion() {
        User user = userWith(address(), true);

        LoginResult result = login.execute(" " + user.email().value().toUpperCase() + " ", PASSWORD, IP);

        assertThat(result).isEqualTo(new Success(user.id()));
        User stored = users.findById(user.id()).orElseThrow();
        assertThat(stored.lastLoginAt()).isBetween(Instant.now().minusSeconds(60), Instant.now());
        assertThat(stored.version()).isZero();
        var rows = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ENTITY_ID.eq(user.id().value().toString()))
                .fetch();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getAction()).isEqualTo("identity.login-succeeded");
        assertThat(rows.getFirst().getActorType()).isEqualTo("USER");
        assertThat(rows.getFirst().getActorId()).isEqualTo(user.id().value());
    }

    @Test
    void fiveWrongPasswordsFromOnePlaceBlockThatPlaceEvenForTheRightOne() {
        User user = userWith(address(), true);
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(login.execute(user.email().value(), "wrong horse battery", IP))
                    .isEqualTo(new InvalidCredentials());
        }

        LoginResult sixth = login.execute(user.email().value(), PASSWORD, IP);

        assertThat(sixth)
                .isInstanceOfSatisfying(
                        Throttled.class,
                        throttled -> assertThat(throttled.retryAfter())
                                .isPositive()
                                .isLessThanOrEqualTo(Duration.ofMinutes(15)));
        assertThat(login.execute(user.email().value(), PASSWORD, "198.51.100.9"))
                .isEqualTo(new Success(user.id()));
        assertThat(dsl.fetchCount(
                        AUDIT_LOG,
                        AUDIT_LOG
                                .ACTION
                                .eq("identity.login-failed")
                                .and(AUDIT_LOG.ENTITY_ID.eq(user.id().value().toString()))))
                .isEqualTo(5);
    }

    /**
     * Guesses that arrive in the same moment are not all checked: the limit holds whatever the number of requests that
     * are in flight, or a burst from many places would get through before the first failure was counted.
     */
    @Test
    void aBurstOfGuessesCannotPassTheLimit() throws Exception {
        User user = userWith(address(), true);
        CountDownLatch start = new CountDownLatch(1);

        List<LoginResult> results = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<LoginResult>> all = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                all.add(pool.submit(() -> {
                    start.await();
                    return login.execute(user.email().value(), "wrong horse battery", IP);
                }));
            }
            start.countDown();
            for (Future<LoginResult> one : all) {
                results.add(one.get());
            }
        }

        assertThat(results.stream().filter(InvalidCredentials.class::isInstance).count())
                .isEqualTo(5);
        assertThat(results.stream().filter(Throttled.class::isInstance).count()).isEqualTo(35);
        assertThat(dsl.fetchCount(
                        AUDIT_LOG,
                        AUDIT_LOG
                                .ACTION
                                .eq("identity.login-failed")
                                .and(AUDIT_LOG.ENTITY_ID.eq(user.id().value().toString()))))
                .isEqualTo(5);
    }

    @Test
    void aDisabledUserCannotSignInWithTheRightPassword() {
        User user = userWith(address(), false);

        assertThat(login.execute(user.email().value(), PASSWORD, IP)).isEqualTo(new InvalidCredentials());
        assertThat(users.findById(user.id()).orElseThrow().lastLoginAt()).isNull();
    }

    @Test
    void anUnknownAddressGetsTheSameAnswerAsAWrongPassword() {
        assertThat(login.execute(address(), PASSWORD, IP)).isEqualTo(new InvalidCredentials());
        assertThat(login.execute("not an address", PASSWORD, IP)).isEqualTo(new InvalidCredentials());
    }

    private static String address() {
        return "login-" + UUID.randomUUID() + "@oks.vn";
    }

    private User userWith(String address, boolean enabled) {
        User user = User.restore(
                UserId.newId(),
                Email.of(address),
                "Someone",
                hasher.hash(PASSWORD),
                false,
                enabled,
                Set.of(RoleCode.ADMINISTRATOR),
                null,
                0);
        transaction.executeWithoutResult(status -> users.insert(user));
        created.add(user.id());
        return user;
    }
}
