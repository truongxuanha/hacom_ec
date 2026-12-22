package vn.oks.identity.application.command;

import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.IdentityErrorCode;
import vn.oks.identity.domain.PasswordPolicy;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;
import vn.oks.shared.error.DomainException;

/**
 * Makes the first administrator, from what the deployment was given, when there is no user yet. Nobody can sign in
 * before this has happened, and no one can be made through the API: the first account has to come from outside.
 */
@Service
public class BootstrapAdmin {

    private static final String DEFAULT_NAME = "Administrator";

    private final UserRepository users;
    private final PasswordHasher hasher;
    private final AuditRecorder audit;
    private final TransactionOperations transaction;

    public BootstrapAdmin(
            UserRepository users, PasswordHasher hasher, AuditRecorder audit, TransactionOperations transaction) {
        this.users = users;
        this.hasher = hasher;
        this.audit = audit;
        this.transaction = transaction;
    }

    /**
     * Everything happens in one transaction, under the lock: of several instances that start at once, one makes the
     * administrator and the others find it. The values are looked at only when there is no user: the variables are
     * usually left set after the first start, and then they are no reason to fail, whatever they hold.
     *
     * @param password the first password; the administrator has to change it at the first sign-in
     * @return the id of the administrator that was made, or empty when there was a user already
     * @throws DomainException {@link IdentityErrorCode#INVALID_EMAIL} or {@link IdentityErrorCode#WEAK_PASSWORD}
     */
    public Optional<UserId> execute(String email, String displayName, String password) {
        Optional<UserId> made = transaction.execute(status -> {
            users.lockBootstrap();
            if (users.anyUserExists()) {
                return Optional.empty();
            }
            Email address = Email.of(email);
            PasswordPolicy.check(password, address);
            User admin = User.createBootstrapAdmin(
                    UserId.newId(),
                    address,
                    displayName.isBlank() ? DEFAULT_NAME : displayName.strip(),
                    hasher.hash(password));
            users.insert(admin);
            // Nobody is signed in: the system made it.
            audit.recordAs(
                    null,
                    new AuditEntry(
                            "identity.bootstrap-admin-created",
                            "user",
                            admin.id().value().toString(),
                            Map.of("email", address.value())));
            return Optional.of(admin.id());
        });
        return made == null ? Optional.empty() : made;
    }
}
