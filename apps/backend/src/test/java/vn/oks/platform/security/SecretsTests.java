package vn.oks.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SecretsTests {

    private static final String KEY = "kX7v2-key-shared-with-the-storefront";

    @Test
    void aKeyHas32VisibleAsciiCharactersOrMore() {
        assertThat(Secrets.isUsableKey("!".repeat(31) + "~")).isTrue();
        assertThat(Secrets.isUsableKey("x".repeat(500))).isTrue();
        assertThat(Secrets.isUsableKey("x".repeat(31))).isFalse();
        assertThat(Secrets.isUsableKey("")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "\n", "\t", "\0", "\u007f", "é", "\u00a0", "😀"})
    void nothingButVisibleAscii(String other) {
        assertThat(Secrets.isUsableKey(KEY + other)).isFalse();
        assertThat(Secrets.isUsableKey(other + KEY)).isFalse();
        assertThat(Secrets.isUsableToken(KEY + other)).isFalse();
        assertThat(Secrets.isUsableToken(other)).isFalse();
    }

    /** Its length is up to whoever has issued it. */
    @Test
    void aTokenOfSomebodyElseMayBeShortButNotEmpty() {
        assertThat(Secrets.isUsableToken("x")).isTrue();
        assertThat(Secrets.isUsableToken("")).isFalse();
    }

    @Test
    void onlyTheSameTextMatches() {
        assertThat(Secrets.matches(KEY, KEY)).isTrue();
        assertThat(Secrets.matches(KEY.toUpperCase(Locale.ROOT), KEY)).isFalse();
        assertThat(Secrets.matches(KEY.substring(1), KEY)).isFalse();
        assertThat(Secrets.matches(KEY + "x", KEY)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void nothingSentNeverMatches(String sent) {
        assertThat(Secrets.matches(sent, KEY)).isFalse();
        assertThat(Secrets.matches(sent, "")).isFalse();
    }

    @Test
    void aSecretThatIsNotSetMatchesNothing() {
        assertThat(Secrets.matches(KEY, "")).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void showsThatThereIsNone(String value) {
        assertThat(Secrets.masked(value)).isEqualTo("not set");
    }

    @Test
    void showsThatThereIsOneAndNothingOfIt() {
        assertThat(Secrets.masked(KEY)).isEqualTo("hidden");
    }
}
