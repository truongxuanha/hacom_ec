package vn.oks.platform.cache;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import java.util.Map;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.validation.annotation.Validated;

/**
 * Lifetimes of the caches, {@code oks.platform.cache.<name>.*}.
 *
 * @param caches the caches with settings of their own; any other name gets the defaults of {@link Spec}
 */
@ConfigurationProperties("oks.platform")
@Validated
public record CacheProperties(@Name("cache") @DefaultValue Map<String, @Valid Spec> caches) {

    private static final String L1_TTL = "30s";
    private static final String L1_MAX_SIZE = "10000";
    private static final String L2_TTL = "10m";

    private static final Spec DEFAULTS = new Spec(
            DurationStyle.detectAndParse(L1_TTL), Long.parseLong(L1_MAX_SIZE), DurationStyle.detectAndParse(L2_TTL));

    /**
     * One cache.
     *
     * @param l1Ttl how long a process keeps an entry of its own; also the longest it can stay behind after it missed an
     *     eviction
     * @param l1MaxSize most entries a process keeps
     * @param l2Ttl how long Valkey keeps an entry
     */
    public record Spec(
            @DefaultValue(L1_TTL) @NotNull @DurationMin(millis = 1)
            Duration l1Ttl,

            @DefaultValue(L1_MAX_SIZE) @Positive long l1MaxSize,

            @DefaultValue(L2_TTL) @NotNull @DurationMin(millis = 1)
            Duration l2Ttl) {}

    Spec spec(String cache) {
        return caches.getOrDefault(cache, DEFAULTS);
    }
}
