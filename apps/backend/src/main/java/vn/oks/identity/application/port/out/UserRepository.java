package vn.oks.identity.application.port.out;

import java.util.Optional;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** Stores users. Every method takes part in the caller's transaction. */
public interface UserRepository {

    Optional<User> findById(UserId id);

    Optional<User> findByEmail(Email email);

    boolean anyUserExists();

    /**
     * Held until the transaction ends, so that of several instances starting at once only one creates the first
     * administrator.
     */
    void lockBootstrap();

    void insert(User user);

    /**
     * Stores the changes, unless someone else has stored theirs since the user was read. The stored version goes up by one;
     * the object keeps the one it was read with, so read the user again to change it again.
     *
     * @throws DomainException {@link PlatformErrorCode#PRECONDITION_FAILED} when the stored version is another
     */
    void update(User user);
}
