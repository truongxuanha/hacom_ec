package vn.oks.platform.idempotency;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Idempotency keys.
 *
 * @param ttl how long a key and its response are remembered. A very short value would let a late duplicate through as a
 *     new request, so anything under a minute stops the application
 */
@ConfigurationProperties("oks.platform.idempotency")
@Validated
public record IdempotencyProperties(
        @DefaultValue("24h") @NotNull @DurationMin(minutes = 1)
        Duration ttl) {}
