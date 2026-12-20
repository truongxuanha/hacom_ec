package vn.oks.identity.application;

import java.util.List;
import java.util.UUID;

/** The signed-in user as read for display. */
public record CurrentUserView(
        UUID id,
        String email,
        String displayName,
        List<String> roles,
        List<String> permissions,
        boolean passwordChangeRequired) {

    public CurrentUserView {
        roles = List.copyOf(roles);
        permissions = List.copyOf(permissions);
    }
}
