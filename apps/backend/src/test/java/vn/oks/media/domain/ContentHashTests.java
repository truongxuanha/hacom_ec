package vn.oks.media.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ContentHashTests {

    private static final String VALID = "0123456789abcdef".repeat(4);

    @Test
    void isTheTextOfTheHash() {
        assertThat(new ContentHash(VALID)).hasToString(VALID);
    }

    /** It becomes part of an address and of a name in the storage. */
    @ParameterizedTest
    @ValueSource(
            strings = {"", "abc", "../../0123456789", "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF"
            })
    void nothingElseIsOne(String value) {
        assertThatThrownBy(() -> new ContentHash(value)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aLineBreakAtTheEndIsNotOverlooked() {
        assertThatThrownBy(() -> new ContentHash(VALID + "\n")).isInstanceOf(IllegalArgumentException.class);
    }
}
