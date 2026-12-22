package vn.oks.platform.security;

import io.lettuce.core.RedisException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.platform.web.http.PrivateApiPaths;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Answers {@code 503} when the session store cannot be reached. The sessions of the admin paths are kept in Valkey and
 * read when the request first asks who is signed in, which is deep inside the security chain; a failure there would
 * leave the application as a server fault ({@code 500}) and a stack trace in the log for every request of an outage.
 * <p>
 * It stands outside the session filter, which is why it can see what that filter's session repository throws. Only
 * failures of Valkey are taken: anything else is still a fault, and public paths keep no session.
 */
@Component
// Outside Spring Session's filter (HIGHEST_PRECEDENCE + 50) and inside the one that sets no-store, so the answer has
// it.
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class SessionStoreUnavailableFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(SessionStoreUnavailableFilter.class);

    /** Far more than any real chain of causes, so that a cycle in one cannot hold the request. */
    private static final int MAX_CAUSES = 16;

    private final ProblemResponses problems;

    SessionStoreUnavailableFilter(ProblemResponses problems) {
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !PrivateApiPaths.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (ServletException | RuntimeException failure) {
            if (response.isCommitted() || !isValkeyFailure(failure)) {
                throw failure;
            }
            // Without the stack trace: during an outage this is logged for every request.
            log.warn("Session store not reachable, request refused: {}", mostSpecificCause(failure));
            // Nothing of what the chain had started is wanted. Not only the body: a writer it has taken would stop the
            // problem from being written with the stream.
            response.reset();
            problems.write(
                    response,
                    PlatformErrorCode.SERVICE_UNAVAILABLE,
                    "The request cannot be accepted right now. Try again later.",
                    request.getRequestURI());
        }
    }

    /** Valkey is what failed when the client library says so, however Spring or the servlet container wrapped it. */
    private static boolean isValkeyFailure(Throwable failure) {
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < MAX_CAUSES; depth++) {
            if (cause instanceof RedisException
                    || cause instanceof RedisConnectionFailureException
                    || cause instanceof RedisSystemException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static String mostSpecificCause(Throwable failure) {
        Throwable last = failure;
        @Nullable Throwable cause = failure.getCause();
        for (int depth = 0; cause != null && depth < MAX_CAUSES; depth++) {
            last = cause;
            cause = cause.getCause();
        }
        return last.toString();
    }
}
