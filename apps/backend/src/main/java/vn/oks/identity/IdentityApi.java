package vn.oks.identity;

import java.util.Optional;
import java.util.UUID;

/** What other modules may ask the identity module. */
public interface IdentityApi {

    /** Empty when there is no such user. */
    Optional<UserSummary> findUser(UUID id);

    /** What another module may show about a user. */
    record UserSummary(UUID id, String email, String displayName) {}
}
