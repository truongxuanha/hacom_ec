/**
 * Rate limiting by route group ({@code oks.platform.rate-limit}), with the buckets in Valkey.
 * <p>
 * Other modules add their public endpoints to a group in application.yml, and use
 * {@link vn.oks.platform.ratelimit.ClientIp} to mean the same client as the limiter does.
 */
@NullMarked
@NamedInterface("ratelimit")
package vn.oks.platform.ratelimit;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;
