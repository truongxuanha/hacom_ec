package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class UtcTests {

    private static final Instant INSTANT = Instant.parse("2026-12-24T03:04:05.123456Z");

    @Test
    void keepsTheInstantAndHasNoOffset() {
        assertThat(Utc.at(INSTANT)).isEqualTo(OffsetDateTime.parse("2026-12-24T03:04:05.123456Z"));
    }

    @Test
    void theZoneOfTheClockMakesNoDifference() {
        assertThat(Utc.now(Clock.fixed(INSTANT, ZoneId.of("Asia/Ho_Chi_Minh")))).isEqualTo(Utc.at(INSTANT));
    }
}
