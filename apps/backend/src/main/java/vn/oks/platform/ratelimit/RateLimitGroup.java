package vn.oks.platform.ratelimit;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import java.util.List;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * One limit for a set of routes. All requests of one client that fall into a group share one bucket.
 *
 * @param name part of the bucket key in Valkey, and the tag of the metrics
 * @param capacity requests that may be sent at once; the bucket then refills evenly over the period
 * @param period time in which an empty bucket fills up again
 * @param key who shares a bucket
 * @param patterns {@code "<METHOD|*> <ant-path>"}; a {@code GET} pattern takes {@code HEAD} too
 * @param failOpen whether requests pass when Valkey cannot be asked; otherwise they are refused
 */
public record RateLimitGroup(
        @NotBlank String name,
        @Positive int capacity,
        @NotNull @DurationMin(seconds = 1) Duration period,
        @NotNull Key key,
        @DefaultValue List<String> patterns,
        boolean failOpen) {

    public RateLimitGroup {
        patterns = List.copyOf(patterns);
    }

    public enum Key {
        /** The client address. */
        IP,
        /** The logged-in user; the client address when there is none. */
        USER
    }
}
