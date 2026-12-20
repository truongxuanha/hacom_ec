package vn.oks.platform.ratelimit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Rate limits.
 *
 * @param groups checked in this order; a request counts against the first group with a matching pattern, and only that one
 */
@ConfigurationProperties("oks.platform.rate-limit")
@Validated
public record RateLimitProperties(@DefaultValue @NotNull List<@Valid RateLimitGroup> groups) {}
