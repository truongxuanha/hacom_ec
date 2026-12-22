package vn.oks.identity.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import vn.oks.identity.adapter.in.web.AuthDtos.LoginRequest;

class AuthControllerTests {

    /** {@code Retry-After} counts whole seconds: rounded down, the client would come back too early and be refused. */
    @Test
    void waitIsRoundedUpToWholeSeconds() {
        assertThat(AuthController.wholeSecondsUp(Duration.ofMillis(1))).isEqualTo(Duration.ofSeconds(1));
        assertThat(AuthController.wholeSecondsUp(Duration.ofMillis(999))).isEqualTo(Duration.ofSeconds(1));
        assertThat(AuthController.wholeSecondsUp(Duration.ofSeconds(1))).isEqualTo(Duration.ofSeconds(1));
        assertThat(AuthController.wholeSecondsUp(Duration.ofMillis(1001))).isEqualTo(Duration.ofSeconds(2));
        assertThat(AuthController.wholeSecondsUp(Duration.ofMinutes(15))).isEqualTo(Duration.ofSeconds(900));
        assertThat(AuthController.wholeSecondsUp(Duration.ofSeconds(899, 1))).isEqualTo(Duration.ofSeconds(900));
    }

    /** A zero would tell the client to try again at once. */
    @Test
    void waitIsNeverLessThanOneSecond() {
        assertThat(AuthController.wholeSecondsUp(Duration.ZERO)).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void loginRequestKeepsThePasswordOutOfItsText() {
        assertThat(new LoginRequest("admin@oks.vn", "correct horse battery").toString())
                .contains("admin@oks.vn")
                .doesNotContain("correct horse battery");
    }
}
