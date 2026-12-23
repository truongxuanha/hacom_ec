package vn.oks.identity.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        assertThat(guard.admitted).containsExactly(EMAIL.value() + "@" + IP);
        assertThat(guard.successes).containsExactly(EMAIL.value() + "@" + IP);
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
        assertThat(guard.admitted).containsExactly(EMAIL.value() + "@" + IP);
    }

    @Test
    void wrongPasswordIsCountedAndAudited() {
        LoginResult result = login.execute("Admin@OKS.vn", "wrong horse battery", IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        // The attempt took its place in the count before the password was looked at, and nothing gave it back.
        assertThat(guard.admitted).containsExactly(EMAIL.value() + "@" + IP);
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
        assertThat(guard.admitted).containsExactly("nobody@oks.vn@" + IP);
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
        assertThat(guard.admitted).containsExactly("gone@oks.vn@" + IP);
        assertThat(audit.recorded.getFirst().entry().changes()).containsEntry("reason", "disabled");
        assertThat(audit.recorded.getFirst().entry().entityId())
                .isEqualTo(disabled.id().value().toString());
        assertThat(users.loggedIn).isEmpty();
    }

    /** Only the address is wrong, so the answer is the one a wrong password gets, and the work is the same. */
    @Test
    void malformedEmailIsInvalidCredentialsAndAudited() {
        LoginResult result = login.execute("not an address", PASSWORD, IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        assertThat(hasher.burned).hasSize(1);
        assertThat(users.lookups).isZero();
        assertThat(guard.admitted).isEmpty();
        // The address that was typed is kept, as it is for every failed sign-in; nobody is known, so nothing is named.
        assertThat(audit.recorded).hasSize(1);
        Recorded recorded = audit.recorded.getFirst();
        assertThat(recorded.actor()).isNull();
        assertThat(recorded.entry().action()).isEqualTo("identity.login-failed");
        assertThat(recorded.entry().entityType()).isEqualTo("user");
        assertThat(recorded.entry().entityId()).isNull();
        assertThat(recorded.entry().changes())
                .containsExactlyInAnyOrderEntriesOf(Map.of("email", "not an address", "reason", "malformed-email"));
        assertThat(recorded.toString()).doesNotContain(PASSWORD);
    }

    /** What sits in the field is the client's to choose: how much of it is kept, and of what kind, is not. */
    @Test
    void aMalformedValueIsKeptShortAndWithoutControlCharacters() {
        String hostile = "line one\nline two\r\t\u0000\u001b[31m\u202e\u2028\uD800 end " + "x".repeat(10_000);

        LoginResult result = login.execute(hostile, PASSWORD, IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        assertThat(audit.recorded).hasSize(1);
        Map<String, @Nullable Object> changes = changesOfTheOnlyRow();
        assertThat(changes).containsEntry("reason", "malformed-email").containsEntry("truncated", true);
        String kept = String.valueOf(changes.get("email"));
        assertThat(kept.codePointCount(0, kept.length())).isLessThanOrEqualTo(64);
        assertThat(kept).startsWith("line one");
        assertThat(kept.codePoints())
                .noneMatch(codePoint -> Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT
                        || Character.getType(codePoint) == Character.SURROGATE
                        || Character.getType(codePoint) == Character.LINE_SEPARATOR
                        || Character.getType(codePoint) == Character.PARAGRAPH_SEPARATOR);
        // The hashing is of one password's worth, whatever the request held.
        assertThat(hasher.burned).hasSize(1);
    }

    /** Several characters that need two chars each are not cut in the middle. */
    @Test
    void aMalformedValueIsCutBetweenCharactersNotInsideOne() {
        String emojis = "\uD83D\uDE00".repeat(100);

        login.execute(emojis, PASSWORD, IP);

        assertThat(changesOfTheOnlyRow().get("email")).isEqualTo("\uD83D\uDE00".repeat(64));
    }

    /** A password typed into the address field as well is the one thing the trail must not hold. */
    @Test
    void aMalformedValueThatIsThePasswordIsNotKept() {
        LoginResult result = login.execute("  " + PASSWORD + " ", PASSWORD, IP);

        assertThat(result).isEqualTo(new InvalidCredentials());
        assertThat(audit.recorded).hasSize(1);
        assertThat(audit.recorded.getFirst().toString()).doesNotContain(PASSWORD);
        assertThat(audit.recorded.getFirst().entry().changes())
                .containsEntry("reason", "malformed-email")
                .containsEntry("email", "[the password]");
    }

    @Test
    void anAddressThatIsTooLongToBeOneIsKeptShort() {
        String tooLong = "a".repeat(300) + "@oks.vn";

        assertThat(login.execute(tooLong, PASSWORD, IP)).isEqualTo(new InvalidCredentials());

        assertThat(String.valueOf(changesOfTheOnlyRow().get("email"))).hasSize(64);
        assertThat(changesOfTheOnlyRow()).containsEntry("truncated", true);
    }

    @Test
    void throttledSkipsPasswordCheckAndIsAudited() {
        guard.refuseFor = Duration.ofMinutes(7);

        LoginResult result = login.execute("admin@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new Throttled(Duration.ofMinutes(7)));
        assertThat(hasher.matched).isEmpty();
        assertThat(hasher.burned).isEmpty();
        assertThat(users.lookups).isZero();
        // A refused attempt takes no place in the count: it would extend the block for as long as it was repeated.
        assertThat(guard.admitted).isEmpty();
        // It is a failed sign-in like the others and is kept with the address that was entered (never the password).
        // No user is looked up for it, so none is named.
        assertThat(audit.recorded).hasSize(1);
        Recorded recorded = audit.recorded.getFirst();
        assertThat(recorded.actor()).isNull();
        assertThat(recorded.entry().action()).isEqualTo("identity.login-failed");
        assertThat(recorded.entry().entityType()).isEqualTo("user");
        assertThat(recorded.entry().entityId()).isNull();
        assertThat(recorded.entry().changes())
                .containsExactlyInAnyOrderEntriesOf(Map.of("email", EMAIL.value(), "reason", "throttled"));
        assertThat(recorded.toString()).doesNotContain(PASSWORD);
    }

    /** The audit is a write like the one of any other failure: when it fails the attempt fails the same way. */
    @Test
    void aRefusedAttemptFailsLikeAnyOtherFailureWhenTheAuditCannotBeWritten() {
        audit.failWith = new IllegalStateException("database down");
        guard.refuseFor = Duration.ofMinutes(7);

        assertThatThrownBy(() -> login.execute("admin@oks.vn", PASSWORD, IP)).isSameAs(audit.failWith);
        assertThatThrownBy(() -> login.execute("not an address", PASSWORD, IP)).isSameAs(audit.failWith);
        guard.refuseFor = null;
        assertThatThrownBy(() -> login.execute("admin@oks.vn", "wrong horse battery", IP))
                .isSameAs(audit.failWith);
    }

    private Map<String, @Nullable Object> changesOfTheOnlyRow() {
        assertThat(audit.recorded).hasSize(1);
        return Objects.requireNonNull(audit.recorded.getFirst().entry().changes());
    }

    /**
     * Nobody has a password this long, so it is never hashed; but the work is one hash for a known address and for an
     * unknown one alike, or the time it takes would say which of them has an account.
     */
    @Test
    void aPasswordNoOneCouldHaveCostsOneHashWhoeverAsks() {
        String huge = "x".repeat(PasswordPolicy.MAX_INPUT_CHARS + 1);

        LoginResult known = login.execute("admin@oks.vn", huge, IP);
        LoginResult unknown = login.execute("nobody@oks.vn", huge, IP);

        assertThat(known).isEqualTo(new InvalidCredentials());
        assertThat(unknown).isEqualTo(new InvalidCredentials());
        assertThat(hasher.matched).isEmpty();
        // One each, and of something short: the request does not decide how much work is done.
        assertThat(hasher.burned)
                .hasSize(2)
                .allSatisfy(burned -> assertThat(burned.length()).isLessThanOrEqualTo(PasswordPolicy.MAX_INPUT_CHARS));
        assertThat(guard.admitted).containsExactly(EMAIL.value() + "@" + IP, "nobody@oks.vn@" + IP);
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
        guard.unavailableOnSuccess = true;

        LoginResult result = login.execute("admin@oks.vn", PASSWORD, IP);

        assertThat(result).isEqualTo(new Unavailable());
        assertThat(users.loggedIn).isEmpty();
        assertThat(audit.recorded).isEmpty();
    }

    /** The count is taken before anything else can fail, so a failing audit cannot let an attempt go uncounted. */
    @Test
    void aFailureIsCountedEvenWhenTheAuditCannotBeWritten() {
        audit.failWith = new IllegalStateException("database down");

        assertThatThrownBy(() -> login.execute("admin@oks.vn", "wrong horse battery", IP))
                .isSameAs(audit.failWith);

        assertThat(guard.admitted).containsExactly(EMAIL.value() + "@" + IP);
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
        /** The attempts that were let through, and so counted. */
        final List<String> admitted = new ArrayList<>();

        final List<String> successes = new ArrayList<>();

        @Nullable
        Duration refuseFor;

        boolean unavailable;
        boolean unavailableOnSuccess;

        FakeGuard(Transaction transaction) {
            this.transaction = transaction;
        }

        @Override
        public Optional<Duration> admit(Email email, String ip) {
            transaction.mustBeOutside("admit");
            if (unavailable) {
                throw new LoginGuardUnavailableException(new IllegalStateException("down"));
            }
            if (refuseFor == null) {
                admitted.add(email.value() + "@" + ip);
            }
            return Optional.ofNullable(refuseFor);
        }

        @Override
        public void recordSuccess(Email email, String ip) {
            transaction.mustBeOutside("recordSuccess");
            if (unavailableOnSuccess) {
                throw new LoginGuardUnavailableException(new IllegalStateException("down"));
            }
            successes.add(email.value() + "@" + ip);
        }
    }
}
