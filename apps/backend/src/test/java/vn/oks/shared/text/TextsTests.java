package vn.oks.shared.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.ErrorCode;
import vn.oks.shared.error.PlatformErrorCode;

class TextsTests {

    /** The caller's own; the texts have none. */
    private static final ErrorCode CODE = PlatformErrorCode.CONFLICT;

    private static final String HALF_A_SURROGATE_PAIR = "\ud83d";

    @Test
    void surroundingSpacesAreNotPartOfAText() {
        assertThat(Texts.required("  Keo A \n", "The name", 5, CODE)).isEqualTo("Keo A");
        assertThat(Texts.line("  Keo A \n", "The name", 5, CODE)).isEqualTo("Keo A");
        assertThat(Texts.text("  Keo A \n", "The name", 5, CODE)).isEqualTo("Keo A");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "\n\t "})
    void nothingIsNull(String raw) {
        assertThat(Texts.line(raw, "The title", 5, CODE)).isNull();
        assertThat(Texts.text(raw, "The title", 5, CODE)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\n\t "})
    void whatIsRequiredMustNotBeEmpty(String raw) {
        assertRefused(() -> Texts.required(raw, "The name", 5, CODE), "The name must not be empty.");
    }

    @Test
    void theLengthIsThatOfWhatIsStored() {
        String tooLong = "The name must not be longer than 5 characters.";

        assertThat(Texts.text(" 12345 ", "The name", 5, CODE)).isEqualTo("12345");
        assertRefused(() -> Texts.text("123456", "The name", 5, CODE), tooLong);
        assertRefused(() -> Texts.line("123456", "The name", 5, CODE), tooLong);
        assertRefused(() -> Texts.required("123456", "The name", 5, CODE), tooLong);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a\nb", "a\tb", "a\u0007b", "a\u0085b"})
    void onlyATextMayHaveSeveralLines(String raw) {
        String oneLine = "The name must be a single line without control characters.";

        assertThat(Texts.text(raw, "The name", 5, CODE)).isEqualTo(raw);
        assertRefused(() -> Texts.line(raw, "The name", 5, CODE), oneLine);
        assertRefused(() -> Texts.required(raw, "The name", 5, CODE), oneLine);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a\0b", "a" + HALF_A_SURROGATE_PAIR})
    void whatPostgresCannotKeepIsRefused(String raw) {
        assertThat(Texts.isStorable(raw)).isFalse();
        assertRefused(
                () -> Texts.text(raw, "The name", 5, CODE),
                "The name must not contain a NUL character or half of a surrogate pair.");
    }

    @Test
    void anythingElseIsStorable() {
        assertThat(Texts.isStorable("Tiếng Việt, 日本語, 😀\n")).isTrue();
        assertThat(Texts.isStorable("")).isTrue();
    }

    private static void assertRefused(ThrowingCallable check, String message) {
        assertThatThrownBy(check)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isSameAs(CODE))
                .hasMessage(message);
    }
}
