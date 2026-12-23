package vn.oks.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.text.Normalizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;

class PasswordPolicyTests {

    private static final Email EMAIL = Email.of("sales.department@oks.vn");

    /** One character, two Java chars. */
    private static final String EMOJI = "\uD83D\uDE00";

    @Test
    void countsLettersAsOneHoweverTheyWereTyped() {
        // Each of these letters is one code point composed and three decomposed.
        assertWeak(decomposed("ệ".repeat(7)));
        assertAccepted(decomposed("ệ".repeat(8)));
        assertAccepted(decomposed("ệ".repeat(200)));
    }

    @Test
    void comparesWithTheAddressHoweverItsLettersWereTyped() {
        Email vietnamese = Email.of(Normalizer.normalize("nguyễnthịhồng@oks.vn", Normalizer.Form.NFC));

        assertThatThrownBy(() -> PasswordPolicy.check(decomposed("nguyễnthịhồng"), vietnamese))
                .isInstanceOf(DomainException.class);
    }

    /** Composing a long run of marks takes quadratic time, so what no password can be is left as it is. */
    @Test
    void doesNotComposeWhatIsFarTooLong() {
        String huge = decomposed("ệ".repeat(2000));

        assertThat(PasswordPolicy.normalize(huge)).isSameAs(huge);
        assertWeak(huge);
    }

    private static String decomposed(String text) {
        return Normalizer.normalize(Normalizer.normalize(text, Normalizer.Form.NFC), Normalizer.Form.NFD);
    }

    /** The owner's decision of 2026-12-22: 8 characters, one below it is refused and one at it is not. */
    @Test
    void rejectsShorterThan8CodePoints() {
        assertWeak("abcdefg");
    }

    @Test
    void accepts8CodePoints() {
        assertAccepted("abcdefgh");
    }

    @Test
    void saysWhatTheLimitsAre() {
        assertThatThrownBy(() -> PasswordPolicy.check("abcdefg", EMAIL))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("between 8 and 256 characters");
    }

    @Test
    void countsCodePointsNotChars() {
        assertAccepted(EMOJI.repeat(8));
        assertWeak(EMOJI.repeat(7));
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
