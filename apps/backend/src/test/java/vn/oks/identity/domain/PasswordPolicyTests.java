package vn.oks.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;

class PasswordPolicyTests {

    private static final Email EMAIL = Email.of("sales.department@oks.vn");

    /** One character, two Java chars. */
    private static final String EMOJI = "\uD83D\uDE00";

    @Test
    void rejectsShorterThan12CodePoints() {
        assertWeak("short-pass1");
    }

    @Test
    void accepts12CodePoints() {
        assertAccepted("abcdefghijkl");
    }

    @Test
    void countsCodePointsNotChars() {
        assertAccepted(EMOJI.repeat(12));
        assertWeak(EMOJI.repeat(11));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sales.department@oks.vn", "Sales.Department@OKS.vn", "SALES.Department"})
    void rejectsTheEmailOrItsLocalPart(String password) {
        assertWeak(password);
    }

    @Test
    void acceptsAPasswordThatOnlyContainsTheLocalPart() {
        assertAccepted("sales.department-2026");
    }

    @Test
    void acceptsUpTo256CodePoints() {
        assertAccepted(EMOJI.repeat(256));
        assertWeak("a".repeat(257));
    }

    private static void assertAccepted(String password) {
        assertThatCode(() -> PasswordPolicy.check(password, EMAIL)).doesNotThrowAnyException();
    }

    private static void assertWeak(String password) {
        assertThatThrownBy(() -> PasswordPolicy.check(password, EMAIL))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD))
                // The reason goes to the client; the password must not.
                .hasMessageNotContaining(password);
    }
}
