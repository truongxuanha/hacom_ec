package vn.oks.platform.ratelimit;

import io.github.bucket4j.ConsumptionProbe;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.Principal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Counts a request against its group and refuses it with {@code 429} when the bucket is empty. Responses to counted
 * requests carry the {@code RateLimit-Policy} and {@code RateLimit} headers of the IETF draft.
 */
class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private static final String POLICY_HEADER = "RateLimit-Policy";
    private static final String STATE_HEADER = "RateLimit";
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final boolean limiting;
    private final RateLimitRoutes routes;
    private final TrustedCaller trustedCaller;
    private final RateLimitBuckets buckets;
    private final ProblemResponses problems;
    private final MeterRegistry meters;

    RateLimitFilter(
            boolean limiting,
            RateLimitRoutes routes,
            TrustedCaller trustedCaller,
            RateLimitBuckets buckets,
            ProblemResponses problems,
            MeterRegistry meters) {
        this.limiting = limiting;
        this.routes = routes;
        this.trustedCaller = trustedCaller;
        this.buckets = buckets;
        this.problems = problems;
        this.meters = meters;
    }

    /** The kill switch. Asked here, not by leaving the filter out, so that it is read from the validated properties. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !limiting;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimitGroup group = routes.groupFor(request).orElse(null);
        if (group == null || trustedCaller.isExempt(group, request)) {
            chain.doFilter(request, response);
            return;
        }
        ConsumptionProbe probe;
        try {
            probe = buckets.tryConsume(group, client(group, request));
        } catch (RuntimeException e) {
            withoutBuckets(group, e, request, response, chain);
            return;
        }
        response.setHeader(
                POLICY_HEADER, group.capacity() + ";w=" + group.period().toSeconds());
        response.setHeader(
                STATE_HEADER,
                "limit=%d, remaining=%d, reset=%d"
                        .formatted(
                                group.capacity(),
                                probe.getRemainingTokens(),
                                secondsRoundedUp(probe.getNanosToWaitForReset())));
        if (probe.isConsumed()) {
            chain.doFilter(request, response);
            return;
        }
        count("oks.ratelimit.rejected", group);
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(secondsRoundedUp(probe.getNanosToWaitForRefill())));
        problems.write(
                response,
                PlatformErrorCode.RATE_LIMITED,
                "Too many requests. Try again later.",
                request.getRequestURI());
    }

    /** Valkey cannot be asked: the group says whether to keep serving or to refuse. */
    private void withoutBuckets(
            RateLimitGroup group,
            RuntimeException failure,
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain)
            throws ServletException, IOException {
        count("oks.ratelimit.backend-errors", group);
        // Without the stack trace: during an outage this is logged for every request.
        log.warn(
                "Rate limit not checked, request {}: group={} cause={}",
                group.failOpen() ? "let through" : "refused",
                group.name(),
                NestedExceptionUtils.getMostSpecificCause(failure).toString());
        if (group.failOpen()) {
            chain.doFilter(request, response);
            return;
        }
        problems.write(
                response,
                PlatformErrorCode.SERVICE_UNAVAILABLE,
                "The request cannot be accepted right now. Try again later.",
                request.getRequestURI());
    }

    private static String client(RateLimitGroup group, HttpServletRequest request) {
        if (group.key() == RateLimitGroup.Key.USER) {
            Principal user = request.getUserPrincipal();
            if (user != null) {
                return user.getName();
            }
        }
        return ClientIp.of(request);
    }

    private void count(String counter, RateLimitGroup group) {
        meters.counter(counter, "group", group.name()).increment();
    }

    private static long secondsRoundedUp(long nanos) {
        return Math.ceilDiv(nanos, NANOS_PER_SECOND);
    }
}
