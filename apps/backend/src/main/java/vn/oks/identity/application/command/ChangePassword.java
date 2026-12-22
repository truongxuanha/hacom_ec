package vn.oks.identity.application.command;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.SessionRevoker;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.IdentityErrorCode;
import vn.oks.identity.domain.PasswordPolicy;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * A signed-in user chooses a new password. The sessions they have elsewhere end: whoever holds one of those (a stolen
 * cookie, a browser left behind) must not stay signed in under a password that no longer exists.
 */
@Service
// Sessions are kept for the web: the migrate role has no store of them to end.
@ConditionalOnWebApplication(type = Type.SERVLET)
public class ChangePassword {

    private final UserRepository users;
    private final PasswordHasher hasher;
    private final SessionRevoker sessions;
    private final AuditRecorder audit;
    private final TransactionOperations transaction;

    public ChangePassword(
            UserRepository users,
            PasswordHasher hasher,
            SessionRevoker sessions,
            AuditRecorder audit,
            TransactionOperations transaction) {
        this.users = users;
        this.hasher = hasher;
        this.sessions = sessions;
        this.audit = audit;
        this.transaction = transaction;
    }

    /**
     * Checking the passwords takes tens of milliseconds each and must not hold a database connection, so only the writes
     * run in the transaction: the new password, the end of the other sessions and the audit entry. The sessions end
     * before the transaction does, so that one that cannot be ended (the store is down) keeps the old password as well
     * and the person is told to try again, instead of a new password under which old sessions still live.
     *
     * @param currentSessionId the session the change is made in, which stays
     * @throws DomainException {@link IdentityErrorCode#WRONG_CURRENT_PASSWORD}; {@link IdentityErrorCode#WEAK_PASSWORD}
     *     for a new password that breaks the rules or is the current one; {@link PlatformErrorCode#UNAUTHENTICATED}
     *     when the session belongs to no account that can sign in; {@link PlatformErrorCode#PRECONDITION_FAILED} when
     *     the account was changed by someone else meanwhile
     */
    public void execute(UserId userId, String currentPassword, String newPassword, String currentSessionId) {
        User user = users.findById(userId)
                .filter(User::enabled)
                .orElseThrow(() -> new DomainException(
                        PlatformErrorCode.UNAUTHENTICATED, "The session does not belong to a user"));
        // A password this long is nobody's: it is wrong without being hashed.
        if (currentPassword.length() > PasswordPolicy.MAX_INPUT_CHARS
                || !hasher.matches(currentPassword, user.passwordHash())) {
            throw new DomainException(IdentityErrorCode.WRONG_CURRENT_PASSWORD, "The current password is wrong.");
        }
        PasswordPolicy.check(newPassword, user.email());
        // The first password came from whoever deployed: keeping it would make the forced change a formality.
        if (PasswordPolicy.normalize(newPassword).equals(PasswordPolicy.normalize(currentPassword))) {
            throw new DomainException(
                    IdentityErrorCode.WEAK_PASSWORD, "The new password must differ from the current one.");
        }
        String newHash = hasher.hash(newPassword);
        transaction.executeWithoutResult(status -> {
            user.changePassword(newHash);
            users.update(user);
            sessions.revokeAllExcept(userId, currentSessionId);
            audit.recordAs(
                    userId.value(),
                    new AuditEntry(
                            "identity.password-changed", "user", userId.value().toString(), null));
        });
    }
}
