package vn.oks.identity.application.query;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.identity.application.CurrentUserView;
import vn.oks.identity.application.port.out.UserQueries;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** The signed-in user as shown to themselves. */
@Service
public class GetCurrentUser {

    private final UserQueries queries;

    public GetCurrentUser(UserQueries queries) {
        this.queries = queries;
    }

    /**
     * @throws DomainException {@link PlatformErrorCode#UNAUTHENTICATED} when there is no such user any more: a session
     *     outlived its account
     */
    @Transactional(readOnly = true)
    public CurrentUserView execute(UserId userId) {
        return queries.currentUser(userId)
                .orElseThrow(() -> new DomainException(
                        PlatformErrorCode.UNAUTHENTICATED, "The session does not belong to a user"));
    }
}
