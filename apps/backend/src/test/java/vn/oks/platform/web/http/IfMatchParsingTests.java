package vn.oks.platform.web.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

class IfMatchParsingTests {

    @Test
    void readsTheVersionFromAStrongTag() {
        assertThat(IfMatch.parse("\"12\"")).isEqualTo(new IfMatch(12));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "*")
    void noHeaderOrAnyVersionIsPreconditionRequired(@Nullable String header) {
        assertRefused(header, PlatformErrorCode.PRECONDITION_REQUIRED);
    }

    /** Weak, unquoted, empty, signed, a list, and more digits than a version can have. */
    @ParameterizedTest
    @ValueSource(
            strings = {"W/\"12\"", "abc", "12", "", "\"\"", "\"-1\"", "\"12\", \"13\"", "\"99999999999999999999\""})
    void anythingElseIsPreconditionFailed(String header) {
        assertRefused(header, PlatformErrorCode.PRECONDITION_FAILED);
    }

    private static void assertRefused(@Nullable String header, PlatformErrorCode code) {
        assertThatExceptionOfType(DomainException.class)
                .isThrownBy(() -> IfMatch.parse(header))
                .extracting(DomainException::errorCode)
                .isEqualTo(code);
    }
}
