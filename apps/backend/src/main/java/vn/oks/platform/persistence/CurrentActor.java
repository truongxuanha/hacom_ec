package vn.oks.platform.persistence;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Who is acting, for the columns and records that say so. */
public final class CurrentActor {

    private CurrentActor() {}

    /**
     * The id of the signed-in user, which is the name of their authentication, or null for the system.
     *
     * @throws IllegalArgumentException when someone is signed in under a name that is not a user id: recording that as
     *     the system would lose who did it
     */
    public static @Nullable UUID id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return UUID.fromString(authentication.getName());
    }
}
