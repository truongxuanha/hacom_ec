package vn.oks.shared.web;

import java.util.Collection;
import java.util.Optional;
import vn.oks.shared.error.ErrorCode;

/**
 * Tells why a signed-in user was refused, when it is for a reason the client must be told in its own words (the
 * password must be changed first, say) and not with the plain "forbidden".
 * <p>
 * The platform asks every bean of this type when it refuses a request for a user who is signed in; the first one that
 * names a code decides. A request refused for another reason, such as a missing CSRF token, is never asked about.
 */
public interface AccessDeniedCodeResolver {

    /**
     * @param authorities the authorities of the user who was refused
     * @return the code of the answer, or empty to leave the answer as it is
     */
    Optional<ErrorCode> resolve(Collection<String> authorities);
}
