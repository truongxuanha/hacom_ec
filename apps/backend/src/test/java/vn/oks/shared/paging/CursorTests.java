package vn.oks.shared.paging;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.PlatformErrorCode;

class CursorTests {

    @Test
    void roundTripsSortValuesAndId() {
        List<String> values = List.of("2026-12-19T03:28:51Z", "01937f8e-6d2a-7c3b-9a10-2f4e5d6c7b8a");

        assertThat(Cursor.decode(Cursor.encode(values))).isEqualTo(values);
    }

    @Test
    void keepsEmptyAndNonAsciiValues() {
        List<String> values = List.of("", "Máy in Đà Nẵng", "");

        assertThat(Cursor.decode(Cursor.encode(values))).isEqualTo(values);
    }

    @Test
    void isUrlSafeBase64WithoutPadding() {
        // "\u00fb\u00ff" encodes to characters that differ between the standard and the URL-safe alphabet.
        String cursor = Cursor.encode(List.of("\u00fb\u00ff\u00fe", "a"));

        assertThat(cursor).matches("[A-Za-z0-9_-]+");
        assertThat(new String(Base64.getUrlDecoder().decode(cursor), UTF_8)).isEqualTo("\u00fb\u00ff\u00fe\u001Fa");
    }

    /** "%%%" is not base64, "_w" is the lone byte 0xFF (not UTF-8), "" holds no values. */
    @ParameterizedTest
    @ValueSource(strings = {"%%%", "a", "_w", ""})
    void rejectsACursorItDidNotProduce(String cursor) {
        assertThatThrownBy(() -> Cursor.decode(cursor))
                .extracting("errorCode")
                .isEqualTo(PlatformErrorCode.INVALID_CURSOR);
    }

    @Test
    void refusesToEncodeWhatItCouldNotDecodeBack() {
        assertThatThrownBy(() -> Cursor.encode(List.of("a\u001Fb"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Cursor.encode(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Cursor.encode(List.of(""))).isInstanceOf(IllegalArgumentException.class);
    }
}
