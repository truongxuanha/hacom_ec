package vn.oks.identity.adapter.in.web;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import vn.oks.identity.adapter.in.web.security.PasswordChangeRequiredCodeResolver;
import vn.oks.identity.application.CurrentUserView;

/**
 * Who the session belongs to. The session is kept in Valkey in serialized form, so this holds the id and nothing else:
 * whatever is shown about the user is read when it is asked for.
 * <p>
 * The name of the {@link Authentication} is the user id, which is also what the sessions of one user are found by and
 * what the rate limit and the audit log name the actor with.
 *
 * @param userId the id of the account
 */
record OksPrincipal(UUID userId) implements AuthenticatedPrincipal, Serializable {

    /** Held while the user must choose a new password before doing anything else. */
    static final String PASSWORD_CHANGE_REQUIRED = PasswordChangeRequiredCodeResolver.AUTHORITY;

    @Override
    public String getName() {
        return userId.toString();
    }

    /**
     * The sign-in of a user: the permissions of their roles are the authorities, plus {@link #PASSWORD_CHANGE_REQUIRED}
     * while the password has to be changed. They are those of the moment of the sign-in; a session that must end when
     * the roles change is ended by whoever changes them.
     */
    static Authentication authenticationOf(CurrentUserView user) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        user.permissions().forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission)));
        if (user.passwordChangeRequired()) {
            authorities.add(new SimpleGrantedAuthority(PASSWORD_CHANGE_REQUIRED));
        }
        return UsernamePasswordAuthenticationToken.authenticated(new OksPrincipal(user.id()), null, authorities);
    }
}
