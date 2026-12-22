package vn.oks.identity.application.command;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import vn.oks.identity.application.command.LoginResult.InvalidCredentials;
import vn.oks.identity.application.command.LoginResult.Success;
import vn.oks.identity.application.command.LoginResult.Throttled;
import vn.oks.identity.application.command.LoginResult.Unavailable;
import vn.oks.identity.application.port.out.LoginAttemptGuard;
import vn.oks.identity.application.port.out.LoginGuardUnavailableException;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.PasswordPolicy;
import vn.oks.identity.domain.User;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;
import vn.oks.shared.error.DomainException;

/**
 * Signs a user in with an address and a password.
 * <p>
 * The answer to a wrong address, a wrong password and an account that is off is the same, and so is the work done, so that
 * neither the answer nor the time it takes says whether an address has an account. Attempts are counted by
 * {@link LoginAttemptGuard} as they come in; once there are too many, the password is not looked at any more.
 * <p>
 * The database transaction covers the writes only. Hashing takes tens of milliseconds and the counters are in another
 * server: neither may keep a database connection while it runs.
 */
@Service
public class Login {

    private static final LoginResult INVALID = new InvalidCredentials();
    private static final LoginResult UNAVAILABLE = new Unavailable();

    /** Why a sign-in failed: for the audit, never for the client. */
    private enum Reason {
        WRONG_PASSWORD("wrong-password"),
        UNKNOWN_USER("unknown-user"),
        DISABLED("disabled");

        private final String label;

        Reason(String label) {
            this.label = label;
        }
    }

    private final UserRepository users;
    private final PasswordHasher hasher;
    private final LoginAttemptGuard guard;
    private final AuditRecorder audit;
    private final Clock clock;
    private final TransactionOperations transaction;

    public Login(
            UserRepository users,
            PasswordHasher hasher,
            LoginAttemptGuard guard,
            AuditRecorder audit,
            Clock clock,
            TransactionOperations transaction) {
        this.users = users;
        this.hasher = hasher;
        this.guard = guard;
        this.audit = audit;
        this.clock = clock;
        this.transaction = transaction;
    }

    /**
     * @param rawEmail the address as typed
     * @param password the password as typed
     * @param ip the address of the client, which failures are counted against together with the account
     */
    public LoginResult execute(String rawEmail, String password, String ip) {
        Optional<Email> email = parse(rawEmail);
        if (email.isEmpty()) {
            // The attempt is counted by the rate limit of the request itself; it has no address to count against here.
            burnTime(password);
            return INVALID;
        }
        try {
            return attempt(email.get(), password, ip);
        } catch (LoginGuardUnavailableException e) {
            return UNAVAILABLE;
        }
    }

    private LoginResult attempt(Email email, String password, String ip) {
        // Counts the attempt as it lets it in: the count cannot wait for the outcome (see LoginAttemptGuard).
        Optional<Duration> blocked = guard.admit(email, ip);
        if (blocked.isPresent()) {
            return new Throttled(blocked.get());
        }
        Optional<User> found = users.findByEmail(email);
        Reason failure = failureOf(found, password);
        if (failure != null) {
            return failed(email, found.orElse(null), failure);
        }
        return signedIn(email, found.orElseThrow(), ip);
    }

    /** Null when the password is right. */
    private @Nullable Reason failureOf(Optional<User> found, String password) {
        if (found.isEmpty()) {
            burnTime(password);
            return Reason.UNKNOWN_USER;
        }
        User user = found.get();
        if (!user.enabled()) {
            burnTime(password);
            return Reason.DISABLED;
        }
        if (tooLong(password)) {
            // Nobody has a password this long, so it is never hashed; the work is still that of one hash.
            burnTime(password);
            return Reason.WRONG_PASSWORD;
        }
        return hasher.matches(password, user.passwordHash()) ? null : Reason.WRONG_PASSWORD;
    }

    private LoginResult failed(Email email, @Nullable User user, Reason reason) {
        Map<String, @Nullable Object> changes = new LinkedHashMap<>();
        changes.put("email", email.value());
        changes.put("reason", reason.label);
        // No one is signed in, so it is the system's entry. The attempt was counted when it was let in.
        transaction.executeWithoutResult(status -> audit.recordAs(
                null,
                new AuditEntry(
                        "identity.login-failed",
                        "user",
                        user == null ? null : user.id().value().toString(),
                        changes)));
        return INVALID;
    }

    private LoginResult signedIn(Email email, User user, String ip) {
        // First: a sign-in whose count could not be settled is not reported as one that happened.
        guard.recordSuccess(email, ip);
        transaction.executeWithoutResult(status -> {
            users.recordLogin(user.id(), clock.instant());
            audit.recordAs(
                    user.id().value(),
                    new AuditEntry(
                            "identity.login-succeeded",
                            "user",
                            user.id().value().toString(),
                            null));
        });
        return new Success(user.id());
    }

    private static Optional<Email> parse(String rawEmail) {
        try {
            return Optional.of(Email.of(rawEmail));
        } catch (DomainException e) {
            return Optional.empty();
        }
    }

    /**
     * What a check costs, for the cases in which there is no hash to check against. A password too long to be one is
     * replaced by an empty one: the cost is that of one hash, whatever the request holds.
     */
    private void burnTime(String password) {
        hasher.burnTimeForUnknownUser(tooLong(password) ? "" : password);
    }

    /** A request must not decide how much work is done: a password this long is not hashed. */
    private static boolean tooLong(String password) {
        return password.length() > PasswordPolicy.MAX_INPUT_CHARS;
    }
}
