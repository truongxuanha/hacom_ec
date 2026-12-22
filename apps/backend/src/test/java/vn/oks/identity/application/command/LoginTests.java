package vn.oks.identity.application.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import vn.oks.identity.application.command.LoginResult.InvalidCredentials;
import vn.oks.identity.application.command.LoginResult.Success;
import vn.oks.identity.application.command.LoginResult.Throttled;
import vn.oks.identity.application.command.LoginResult.Unavailable;
import vn.oks.identity.application.command.RecordingAudit.Recorded;
import vn.oks.identity.application.port.out.LoginAttemptGuard;
import vn.oks.identity.application.port.out.LoginGuardUnavailableException;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.PasswordPolicy;
import vn.oks.identity.domain.RoleCode;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/** The ports are small fakes written for these tests: the use case is what is under test, not the storage. */
class LoginTests {

    private static final String IP = "203.0.113.7";
    private static final String PASSWORD = "correct horse battery";
    private static final Instant NOW = Instant.parse("2026-12-22T03:04:05Z");
    private static final Email EMAIL = Email.of("admin@oks.vn");

    private final Transaction transaction = new Transaction();
    private final FakeUsers users = new FakeUsers(transaction);
    private final FakeHasher hasher = new FakeHasher(transaction);
    private final FakeGuard guard = new FakeGuard(transaction);
    private final RecordingAudit audit = new RecordingAudit(() -> transaction.open);
    private final Login login = new Login(users, hasher, guard, audit, Clock.fixed(NOW, ZoneOffset.UTC), transaction);

    private final User admin = users.add(EMAIL, true);

    @Test
    void successResetsPairCounterAndAudits() {
        LoginResult result = login.execute("admin@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new Success(admin.id()));
        assertThat(guard.successes).containsExactly(EMAIL.value() + "@" + IP);
        assertThat(guard.failures).isEmpty();
        assertThat(users.loggedIn).containsExactly(Map.entry(admin.id(), NOW));
        assertThat(audit.recorded).hasSize(1);
        Recorded recorded = audit.recorded.getFirst();
        assertThat(recorded.actor()).isEqualTo(admin.id().value());
        assertThat(recorded.entry().action()).isEqualTo("identity.login-succeeded");
        assertThat(recorded.entry().entityType()).isEqualTo("user");
        assertThat(recorded.entry().entityId()).isEqualTo(admin.id().value().toString());
    }

    @Test
    void emailIsNormalisedLikeEverywhereElse() {
        LoginResult result = login.execute("  ADMIN@oks.VN ", PASSWORD, IP);

        assertThat(result).isEqualTo(new Success(admin.id()));
        assertThat(guard.blockChecks).containsExactly(EMAIL.value() + "@" + IP);
    }

    @Test
    void wrongPasswordRecordsFailureAndAudits() {
        LoginResult result = login.execute("Admin@OKS.vn", "wrong horse battery", IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        assertThat(guard.failures).containsExactly(EMAIL.value() + "@" + IP);
        assertThat(guard.successes).isEmpty();
        assertThat(users.loggedIn).isEmpty();
        assertThat(audit.recorded).hasSize(1);
        Recorded recorded = audit.recorded.getFirst();
        // Nobody is signed in: the failure is the system's to record, whatever session the request came with.
        assertThat(recorded.actor()).isNull();
        assertThat(recorded.entry().action()).isEqualTo("identity.login-failed");
        assertThat(recorded.entry().entityId()).isEqualTo(admin.id().value().toString());
        assertThat(recorded.entry().changes())
                .containsExactlyInAnyOrderEntriesOf(Map.of("email", EMAIL.value(), "reason", "wrong-password"));
        assertThat(recorded.toString()).doesNotContain("wrong horse battery");
    }

    @Test
    void unknownEmailBurnsTimeAndReturnsInvalidCredentials() {
        LoginResult result = login.execute("nobody@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        assertThat(hasher.burned).hasSize(1);
        assertThat(hasher.matched).isEmpty();
        assertThat(guard.failures).containsExactly("nobody@oks.vn@" + IP);
        Recorded recorded = audit.recorded.getFirst();
        assertThat(recorded.entry().action()).isEqualTo("identity.login-failed");
        assertThat(recorded.entry().entityId()).isNull();
        assertThat(recorded.entry().changes())
                .containsExactlyInAnyOrderEntriesOf(Map.of("email", "nobody@oks.vn", "reason", "unknown-user"));
    }

    @Test
    void disabledUserIsInvalidCredentials() {
        User disabled = users.add(Email.of("gone@oks.vn"), false);

        LoginResult result = login.execute("gone@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        // The password is not looked at, so a right one is not a way to find out that the account exists.
        assertThat(hasher.matched).isEmpty();
        assertThat(hasher.burned).hasSize(1);
        assertThat(guard.failures).containsExactly("gone@oks.vn@" + IP);
        assertThat(audit.recorded.getFirst().entry().changes()).containsEntry("reason", "disabled");
        assertThat(audit.recorded.getFirst().entry().entityId())
                .isEqualTo(disabled.id().value().toString());
        assertThat(users.loggedIn).isEmpty();
    }

    /** Only the address is wrong, so the answer is the one a wrong password gets, and the work is the same. */
    @Test
    void malformedEmailIsInvalidCredentials() {
        LoginResult result = login.execute("not an address", PASSWORD, IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        assertThat(hasher.burned).hasSize(1);
        assertThat(users.lookups).isZero();
        assertThat(guard.blockChecks).isEmpty();
        assertThat(guard.failures).isEmpty();
        // What was typed in the address field may well be a password: it is not kept.
        assertThat(audit.recorded).isEmpty();
    }

    @Test
    void throttledSkipsPasswordCheck() {
        guard.blockedFor = Duration.ofMinutes(7);

        LoginResult result = login.execute("admin@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new Throttled(Duration.ofMinutes(7)));
        assertThat(hasher.matched).isEmpty();
        assertThat(hasher.burned).isEmpty();
        assertThat(users.lookups).isZero();
        assertThat(guard.failures).isEmpty();
        // Every refused attempt would be a row the person behind it asked for; the failures that led here are kept.
        assertThat(audit.recorded).isEmpty();
    }

    @Test
    void aPasswordNoOneCouldHaveIsNotHashed() {
        String huge = "x".repeat(PasswordPolicy.MAX_INPUT_CHARS + 1);

        LoginResult known = login.execute("admin@oks.vn", huge, IP);
        LoginResult unknown = login.execute("nobody@oks.vn", huge, IP);

        assertThat(known).isEqualTo(new InvalidCredentials());
        assertThat(unknown).isEqualTo(new InvalidCredentials());
        assertThat(hasher.matched).isEmpty();
        assertThat(hasher.burned).isEmpty();
        assertThat(guard.failures).containsExactly(EMAIL.value() + "@" + IP, "nobody@oks.vn@" + IP);
        assertThat(audit.recorded).hasSize(2);
    }

    @Test
    void whenTheGuardCannotBeAskedThePasswordIsNotChecked() {
        guard.unavailable = true;

        LoginResult result = login.execute("admin@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new Unavailable());
        assertThat(hasher.matched).isEmpty();
        assertThat(users.loggedIn).isEmpty();
        assertThat(audit.recorded).isEmpty();
    }

    /** A sign-in that could not be counted is not reported as one that went through. */
    @Test
    void successIsNotReportedWhenTheGuardCannotBeUpdated() {
        guard.unavailableOnRecord = true;

        LoginResult result = login.execute("admin@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new Unavailable());
        assertThat(users.loggedIn).isEmpty();
        assertThat(audit.recorded).isEmpty();
    }

    /** The attempt happened whether or not it could be counted: the audit has it. */
    @Test
    void aFailureThatCannotBeCountedIsStillAudited() {
        guard.unavailableOnRecord = true;

        LoginResult result = login.execute("admin@oks.vn", "wrong horse battery", IP);

        assertThat(result).isEqualTo(new Unavailable());
        assertThat(audit.recorded).hasSize(1);
        assertThat(audit.recorded.getFirst().entry().action()).isEqualTo("identity.login-failed");
    }

    /** Hashing takes tens of milliseconds and Valkey may take seconds: neither may hold a database connection. */
    @Test
    void onlyTheWritesRunInTheTransaction() {
        login.execute("admin@oks.vn", PASSWORD, IP);
        login.execute("admin@oks.vn", "wrong horse battery", IP);

        assertThat(users.writesInTransaction).isEqualTo(users.writes).isPositive();
        assertThat(transaction.runs).isEqualTo(2);
        assertThat(transaction.outsideViolations).isEmpty();
        assertThat(audit.outsideTransaction).isZero();
        assertThat(audit.recorded).hasSize(2);
    }

    // ---- fakes -----------------------------------------------------------------------------------------------------

    /** Knows whether a transaction is open, so fakes can tell which calls ran inside it. */
    private static final class Transaction implements TransactionOperations {
        boolean open;
        int runs;
        final List<String> outsideViolations = new ArrayList<>();

        @Override
        public <T extends @Nullable Object> T execute(TransactionCallback<T> action) {
            TransactionStatus status = new SimpleTransactionStatus();
            open = true;
            runs++;
            try {
                return action.doInTransaction(status);
            } finally {
                open = false;
            }
        }

        void mustBeOutside(String what) {
            if (open) {
                outsideViolations.add(what);
            }
        }
    }

    private static final class FakeUsers implements UserRepository {
        private final Transaction transaction;
        private final Map<String, User> byEmail = new HashMap<>();
        final List<Map.Entry<UserId, Instant>> loggedIn = new ArrayList<>();
        int lookups;
        int writes;
        int writesInTransaction;

        FakeUsers(Transaction transaction) {
            this.transaction = transaction;
        }

        User add(Email email, boolean enabled) {
            User user = User.restore(
                    UserId.newId(),
                    email,
                    "Someone",
                    "hash:" + PASSWORD,
                    false,
                    enabled,
                    Set.of(RoleCode.ADMINISTRATOR),
                    null,
                    3);
            byEmail.put(email.value(), user);
            return user;
        }

        @Override
        public Optional<User> findByEmail(Email email) {
            transaction.mustBeOutside("findByEmail");
            lookups++;
            return Optional.ofNullable(byEmail.get(email.value()));
        }

        @Override
        public void recordLogin(UserId id, Instant at) {
            writes++;
            if (transaction.open) {
                writesInTransaction++;
            }
            loggedIn.add(Map.entry(id, at));
        }

        @Override
        public Optional<User> findById(UserId id) {
            throw new AssertionError("not used by a sign-in");
        }

        @Override
        public boolean anyUserExists() {
            throw new AssertionError("not used by a sign-in");
        }

        @Override
        public void lockBootstrap() {
            throw new AssertionError("not used by a sign-in");
        }

        @Override
        public void insert(User user) {
            throw new AssertionError("not used by a sign-in");
        }

        @Override
        public void update(User user) {
            throw new AssertionError("A sign-in must not change the user as an edit: it would raise the version");
        }
    }

    private static final class FakeHasher implements PasswordHasher {
        private final Transaction transaction;
        final List<String> matched = new ArrayList<>();
        final List<String> burned = new ArrayList<>();

        FakeHasher(Transaction transaction) {
            this.transaction = transaction;
        }

        @Override
        public String hash(String raw) {
            return "hash:" + raw;
        }

        @Override
        public boolean matches(String raw, String hash) {
            transaction.mustBeOutside("matches");
            matched.add(raw);
            return hash.equals("hash:" + raw);
        }

        @Override
        public void burnTimeForUnknownUser(String raw) {
            transaction.mustBeOutside("burnTimeForUnknownUser");
            burned.add(raw);
        }
    }

    private static final class FakeGuard implements LoginAttemptGuard {
        private final Transaction transaction;
        final List<String> blockChecks = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final List<String> successes = new ArrayList<>();

        @Nullable
        Duration blockedFor;

        boolean unavailable;
        boolean unavailableOnRecord;

        FakeGuard(Transaction transaction) {
            this.transaction = transaction;
        }

        @Override
        public Optional<Duration> blockedFor(Email email, String ip) {
            transaction.mustBeOutside("blockedFor");
            blockChecks.add(email.value() + "@" + ip);
            if (unavailable) {
                throw new LoginGuardUnavailableException(new IllegalStateException("down"));
            }
            return Optional.ofNullable(blockedFor);
        }

        @Override
        public void recordFailure(Email email, String ip) {
            transaction.mustBeOutside("recordFailure");
            if (unavailableOnRecord) {
                throw new LoginGuardUnavailableException(new IllegalStateException("down"));
            }
            failures.add(email.value() + "@" + ip);
        }

        @Override
        public void recordSuccess(Email email, String ip) {
            transaction.mustBeOutside("recordSuccess");
            if (unavailableOnRecord) {
                throw new LoginGuardUnavailableException(new IllegalStateException("down"));
            }
            successes.add(email.value() + "@" + ip);
        }
    }
}
