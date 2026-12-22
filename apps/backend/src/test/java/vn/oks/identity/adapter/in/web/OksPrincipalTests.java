package vn.oks.identity.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.util.SerializationUtils;
import vn.oks.identity.application.CurrentUserView;

class OksPrincipalTests {

    private static final UUID ID = UUID.fromString("0198f3a2-7b1c-7d4e-9a10-5c2f8e6b3d41");

    @Test
    void theNameIsTheUserId() {
        Authentication authentication = OksPrincipal.authenticationOf(user(false));

        assertThat(authentication.getName()).isEqualTo(ID.toString());
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getPrincipal()).isEqualTo(new OksPrincipal(ID));
    }

    @Test
    void theAuthoritiesAreThePermissions() {
        Authentication authentication = OksPrincipal.authenticationOf(user(false));

        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("catalog:read", "catalog:write");
    }

    @Test
    void aPasswordThatMustChangeIsAnAuthorityToo() {
        Authentication authentication = OksPrincipal.authenticationOf(user(true));

        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("catalog:read", "catalog:write", "PASSWORD_CHANGE_REQUIRED");
    }

    /** Sessions are kept in Valkey as serialized objects. */
    @Test
    void theSignInSurvivesTheSessionStore() {
        Authentication authentication = OksPrincipal.authenticationOf(user(true));

        Object restored = SerializationUtils.deserialize(SerializationUtils.serialize(authentication));

        assertThat(restored).isEqualTo(authentication);
    }

    private static CurrentUserView user(boolean passwordChangeRequired) {
        return new CurrentUserView(
                ID,
                "admin@oks.vn",
                "Admin",
                List.of("ADMINISTRATOR"),
                List.of("catalog:read", "catalog:write"),
                passwordChangeRequired);
    }
}
