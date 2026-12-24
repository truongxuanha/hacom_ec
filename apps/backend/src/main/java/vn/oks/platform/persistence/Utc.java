package vn.oks.platform.persistence;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Points in time in the type jOOQ has for a {@code timestamptz} column. */
public final class Utc {

    private Utc() {}

    public static OffsetDateTime now(Clock clock) {
        return at(clock.instant());
    }

    public static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
