package vn.oks.identity.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;
import static vn.oks.jooq.identity.Tables.USERS;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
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
                                .isLessThanOrEqualTo(Duration.ofMinutes(30))
                                .isGreaterThan(Duration.ofMinutes(29)));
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

    /** Refused before anything is looked at, and still kept: who asked, from the address that was entered. */
    @Test
    void aThrottledAttemptIsKeptInTheTrailWithTheAddressAndNoUser() {
        User user = userWith(address(), true);
        for (int attempt = 0; attempt < 5; attempt++) {
            login.execute(user.email().value(), "wrong horse battery", IP);
        }

        assertThat(login.execute(" " + user.email().value().toUpperCase() + " ", PASSWORD, IP))
                .isInstanceOf(Throttled.class);

        var rows = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ACTION.eq("identity.login-failed"))
                .and(DSL.condition(
                        "{0} ->> 'email' = {1}", AUDIT_LOG.CHANGES, user.email().value()))
                .and(DSL.condition("{0} ->> 'reason' = 'throttled'", AUDIT_LOG.CHANGES))
                .fetch();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getActorType()).isEqualTo("SYSTEM");
        assertThat(rows.getFirst().getActorId()).isNull();
        assertThat(rows.getFirst().getEntityType()).isEqualTo("user");
        assertThat(rows.getFirst().getEntityId()).isNull();
        assertThat(String.valueOf(rows.getFirst().getChanges())).doesNotContain(PASSWORD);
        // The five before it are the failures of the user, as they were.
        assertThat(dsl.fetchCount(
                        AUDIT_LOG,
                        AUDIT_LOG
                                .ACTION
                                .eq("identity.login-failed")
                                .and(AUDIT_LOG.ENTITY_ID.eq(user.id().value().toString()))))
                .isEqualTo(5);
    }

    /**
     * Whatever is in the address field is stored, shortened and cleaned, in a column that cannot hold some characters
     * (U+0000, a half of a surrogate pair): the sign-in is refused like any other, not failed.
     */
    @Test
    void aHostileAddressIsKeptShortAndCleanAndAnswersLikeAWrongPassword() {
        String marker = "marker-" + UUID.randomUUID();
        String hostile = marker + "\n\r\t\u0000\u001b[31m\uD800\u202e\u2028 " + "z".repeat(1_000_000);

        assertThat(login.execute(hostile, PASSWORD, IP)).isEqualTo(new InvalidCredentials());

        var rows = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ACTION.eq("identity.login-failed"))
                .and(DSL.condition("{0} ->> 'email' like {1}", AUDIT_LOG.CHANGES, marker + "%"))
                .fetch();
        assertThat(rows).hasSize(1);
        String changes = String.valueOf(rows.getFirst().getChanges());
        // A short row, whatever the size of the request: the marker, a few characters, the reason.
        assertThat(changes.length()).isLessThan(300);
        assertThat(changes).contains("malformed-email").doesNotContain(PASSWORD);
        String kept = dsl.select(DSL.field("{0} ->> 'email'", String.class, AUDIT_LOG.CHANGES))
                .from(AUDIT_LOG)
                .where(AUDIT_LOG.ID.eq(rows.getFirst().getId()))
                .fetchOne(0, String.class);
        String shown = Objects.requireNonNull(kept);
        assertThat(shown).startsWith(marker);
        assertThat(shown.codePointCount(0, shown.length())).isLessThanOrEqualTo(64);
        assertThat(shown.codePoints())
                .noneMatch(codePoint ->
                        Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.SURROGATE);
        assertThat(rows.getFirst().getActorType()).isEqualTo("SYSTEM");
        assertThat(rows.getFirst().getEntityId()).isNull();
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
