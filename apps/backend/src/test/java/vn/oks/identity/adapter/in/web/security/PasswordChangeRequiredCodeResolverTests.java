package vn.oks.identity.adapter.in.web.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.oks.identity.domain.IdentityErrorCode;

class PasswordChangeRequiredCodeResolverTests {

    private final PasswordChangeRequiredCodeResolver resolver = new PasswordChangeRequiredCodeResolver();

    @Test
    void aPendingPasswordChangeIsTheReason() {
        assertThat(resolver.resolve(List.of("catalog:read", "PASSWORD_CHANGE_REQUIRED")))
                .contains(IdentityErrorCode.PASSWORD_CHANGE_REQUIRED);
    }

    @Test
    void anyOtherAuthorityIsNoReasonOfOurs() {
        assertThat(resolver.resolve(List.of("catalog:read", "catalog:write", "ROLE_USER")))
                .isEmpty();
        assertThat(resolver.resolve(List.of())).isEmpty();
    }

    /** The authority is a contract with the sign-in and with the chain: its spelling is what both stand on. */
    @Test
    void theAuthorityIsSpelledAsTheSignInHoldsIt() {
        assertThat(PasswordChangeRequiredCodeResolver.AUTHORITY).isEqualTo("PASSWORD_CHANGE_REQUIRED");
    }
}
