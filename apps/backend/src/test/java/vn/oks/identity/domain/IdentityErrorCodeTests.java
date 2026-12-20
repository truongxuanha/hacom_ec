package vn.oks.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The codes and statuses are part of the public API: clients branch and translate on them. */
class IdentityErrorCodeTests {

    @Test
    void codesAndStatusesAreStable() {
        assertThat(Arrays.stream(IdentityErrorCode.values())
                        .map(code -> code.name() + " " + code.code() + " " + code.httpStatus()))
                .containsExactly(
                        "INVALID_EMAIL identity.invalid-email 400",
                        "WEAK_PASSWORD identity.weak-password 400",
                        "INVALID_CREDENTIALS identity.invalid-credentials 401",
                        "WRONG_CURRENT_PASSWORD identity.wrong-current-password 400",
                        "PASSWORD_CHANGE_REQUIRED identity.password-change-required 403",
                        "TOO_MANY_ATTEMPTS identity.too-many-attempts 429",
                        "LOGIN_UNAVAILABLE identity.login-unavailable 503");
        assertThat(Arrays.stream(IdentityErrorCode.values()).map(IdentityErrorCode::title))
                .allSatisfy(title -> assertThat(title).isNotBlank())
                .doesNotHaveDuplicates();
    }
}
