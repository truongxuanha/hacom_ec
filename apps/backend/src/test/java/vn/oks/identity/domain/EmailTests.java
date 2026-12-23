package vn.oks.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;

class EmailTests {

    @Test
    void normalizesCaseAndWhitespace() {
        assertThat(Email.of("  Admin@OKS.vn ").value()).isEqualTo("admin@oks.vn");
        // Spaces a web page or a document leaves behind, which String.strip() keeps.
        assertThat(Email.of("\u00A0Admin@OKS.vn\u3000").value()).isEqualTo("admin@oks.vn");
    }

    /** Lower-casing must not depend on the server's language: Turkish has an i without a dot. */
    @Test
    void lowerCasesTheSameInEveryLocale() {
        Locale before = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            assertThat(Email.of("ADMIN@OKS.VN").value()).isEqualTo("admin@oks.vn");
        } finally {
            Locale.setDefault(before);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "   ",
                "admin.oks.vn",
                "a@b@oks.vn",
                "@oks.vn",
                "admin@",
                "a@localhost",
                "a@.vn",
                "a@oks.",
                "a@oks..vn",
                "ad min@oks.vn",
                "admin\n@oks.vn",
                "admin\u0000@oks.vn",
                "ad\u00A0min@oks.vn",
                // Zero-width space: the address looks right and can never be typed again.
                "ad\u200Bmin@oks.vn"
            })
    void rejectsWhatIsNotAnAddress(String raw) {
        assertInvalid(() -> Email.of(raw));
    }

    @Test
    void acceptsUpTo254Characters() {
        String longest = "a".repeat(254 - "@oks.vn".length()) + "@oks.vn";

        assertThat(Email.of(longest).value()).hasSize(254);
        assertInvalid(() -> Email.of("a" + longest));
    }

    @Test
    void localPart() {
        assertThat(Email.of("sales@oks.vn").localPart()).isEqualTo("sales");
    }

    /** A repository builds it from what is stored: the rules hold for every instance, not only for typed input. */
    @Test
    void theConstructorHoldsTheSameRules() {
        assertThat(new Email(" Admin@OKS.vn")).isEqualTo(Email.of("admin@oks.vn"));
        assertInvalid(() -> new Email("nobody"));
    }

    private static void assertInvalid(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(IdentityErrorCode.INVALID_EMAIL));
    }
}
