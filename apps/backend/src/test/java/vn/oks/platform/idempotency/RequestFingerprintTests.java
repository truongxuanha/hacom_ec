package vn.oks.platform.idempotency;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RequestFingerprintTests {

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

    private static String hash(String json) {
        return RequestFingerprint.sha256Hex(json.getBytes(UTF_8));
    }
}
