package vn.oks.identity.adapter.in.web.security;

import java.util.Collection;
import java.util.Optional;
import org.springframework.stereotype.Component;
import vn.oks.identity.domain.IdentityErrorCode;
import vn.oks.shared.error.ErrorCode;
import vn.oks.shared.web.AccessDeniedCodeResolver;

/**
 * A user who still has to choose a new password is refused the admin API for that reason, which the app answers by
 * showing the form for it; a plain "forbidden" would look like a missing permission.
 */
@Component
public final class PasswordChangeRequiredCodeResolver implements AccessDeniedCodeResolver {

    /** Held by a sign-in while the password has to be changed. */
    public static final String AUTHORITY = "PASSWORD_CHANGE_REQUIRED";

    @Override
    public Optional<ErrorCode> resolve(Collection<String> authorities) {
        return authorities.contains(AUTHORITY)
                ? Optional.of(IdentityErrorCode.PASSWORD_CHANGE_REQUIRED)
                : Optional.empty();
    }
}
