package vn.oks.platform.security;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class Sha256Tests {

    @Test
    void sameJsonGivesTheSameHash() {
        assertThat(hash("{\"name\":\"a\"}")).isEqualTo(hash("{\"name\":\"a\"}"));
    }

    @Test
    void hashIs64LowercaseHexCharacters() {
        assertThat(hash("{\"name\":\"a\"}")).matches("[0-9a-f]{64}");
        assertThat(hash("")).isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }

    @Test
    void differentJsonGivesAnotherHash() {
        assertThat(hash("{\"name\":\"a\"}")).isNotEqualTo(hash("{\"name\":\"b\"}"));
    }

    /** "abc" is the example of FIPS 180-2; the other one was made with sha256sum. */
    @Test
    void agreesWithOtherImplementations() {
        assertThat(hash("abc")).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(hash("Tiếng Việt")).isEqualTo("690829f87a103acd5eb5734b27b86ca2fc994ea6cabf6c18285130906fed8419");
    }

    private static String hash(String json) {
        return Sha256.hex(json.getBytes(UTF_8));
    }
}
