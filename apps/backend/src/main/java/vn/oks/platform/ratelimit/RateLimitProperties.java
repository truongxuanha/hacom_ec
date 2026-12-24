package vn.oks.platform.ratelimit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;
import vn.oks.platform.security.Secrets;

/**
 * Rate limits.
 *
 * @param enabled the kill switch: {@code true} or {@code false}, and anything else stops the application. A string rather
 *     than a boolean, because Spring also reads {@code off}, {@code no} and {@code 0} as false
 * @param internalKey what the storefront sends to be let off the limit for public reads; empty when there is no such key.
 *     {@link TrustedCaller} says what a usable one is
 * @param groups checked in this order; a request counts against the first group with a matching pattern, and only that one
 */
@ConfigurationProperties("oks.platform.rate-limit")
@Validated
public record RateLimitProperties(
        @DefaultValue("true") @Pattern(regexp = "true|false", flags = Pattern.Flag.CASE_INSENSITIVE)
        String enabled,

        @DefaultValue("") String internalKey,

        @DefaultValue @NotNull List<@Valid RateLimitGroup> groups) {

    /** Only {@code false} switches limiting off. */
    public boolean limiting() {
        return !"false".equalsIgnoreCase(enabled);
    }

    /** Without the key: this ends up in logs and diagnostics. */
    @Override
    public String toString() {
        return "RateLimitProperties[enabled=" + enabled + ", internalKey=" + Secrets.masked(internalKey) + ", groups="
                + groups + "]";
    }
}
