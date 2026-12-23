package vn.oks.identity.application.port.out;

import java.util.Optional;
import vn.oks.identity.IdentityApi;
import vn.oks.identity.application.CurrentUserView;
import vn.oks.identity.domain.UserId;

/** Reads that answer with records straight from storage, without going through the aggregate. */
public interface UserQueries {

    /**
     * With the permissions of the user's roles; roles and permissions in alphabetical order. Empty for an account that
     * does not exist and for one that is switched off.
     */
    Optional<CurrentUserView> currentUser(UserId id);

    Optional<IdentityApi.UserSummary> summary(UserId id);
}
