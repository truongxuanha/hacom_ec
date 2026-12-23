package vn.oks.identity.application.port.out;

import org.jspecify.annotations.Nullable;
import vn.oks.identity.domain.UserId;

/** Ends the sessions of a user. A session outlives the facts it was started on, so whoever changes them ends it. */
public interface SessionRevoker {

    /**
     * Ends every session of the user but one, which is the one the change was made in.
     *
     * @param keepSessionId the session to keep, or null to end all of them
     */
    void revokeAllExcept(UserId user, @Nullable String keepSessionId);
}
