package vn.oks.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.lettuce.core.RedisCommandTimeoutException;
import io.lettuce.core.RedisConnectionException;
import io.lettuce.core.RedisException;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.platform.observability.TraceIds;
import vn.oks.platform.web.ProblemResponses;

/**
 * The session lives in Valkey, so for the admin paths an outage of Valkey is an outage of the service. It is told
 * apart from a fault of the request, and from any other failure.
 */
class SessionStoreUnavailableFilterTests {

    private static final String PRIVATE = "/api/v1/auth/me";

    private final SessionStoreUnavailableFilter filter = new SessionStoreUnavailableFilter(new ProblemResponses(
            JsonMapper.builder().build(),
            new TraceIds(new DefaultListableBeanFactory().getBeanProvider(Tracer.class))));

    static Stream<Throwable> valkeyFailures() {
        RedisException timeout = new RedisCommandTimeoutException("Command timed out after 2 second(s)");
        RedisException refused = new RedisConnectionException("Unable to connect to localhost:6379");
        return Stream.of(
                new QueryTimeoutException("Redis command timed out", timeout),
                new RedisConnectionFailureException("Unable to connect to Redis", refused),
                new RedisSystemException("Redis exception", new RedisException("Connection closed")),
                // Thrown inside Spring MVC, so the servlet wraps it.
                new ServletException("Request processing failed", new QueryTimeoutException("timed out", timeout)));
    }

    @ParameterizedTest
    @MethodSource("valkeyFailures")
    void failureOfValkeyOnAnAdminPathAnswers503(Throwable failure) throws Exception {
        MockHttpServletResponse response = run(PRIVATE, failing(failure));

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getContentAsString()).contains("\"code\":\"platform.service-unavailable\"");
    }

    /** What went wrong is in the log; the client is told nothing of it. */
    @Test
    void theAnswerSaysNothingOfTheCause() throws Exception {
        MockHttpServletResponse response = run(
                PRIVATE,
                failing(new QueryTimeoutException("secret-host:6379", new RedisException("secret-host:6379"))));

        assertThat(response.getContentAsString()).doesNotContain("secret-host");
    }

    @ParameterizedTest
    @MethodSource("otherFailures")
    void otherFailuresAreNotHidden(Throwable failure) {
        assertThatThrownBy(() -> run(PRIVATE, failing(failure))).isSameAs(failure);
    }

    static Stream<Throwable> otherFailures() {
        return Stream.of(
                new IllegalStateException("a bug"),
                // A query of the database that took too long is not the session store.
                new QueryTimeoutException("statement timeout", new IllegalStateException("canceling statement")),
                new ServletException("Request processing failed", new IllegalArgumentException("a bug")));
    }

    /** Public paths keep no session, so Valkey is not what failed there, whatever the exception looks like. */
    @Test
    void publicPathsAreLeftAlone() {
        QueryTimeoutException failure = new QueryTimeoutException("timed out", new RedisException("x"));

        assertThatThrownBy(() -> run("/api/v1/products", failing(failure))).isSameAs(failure);
    }

    @Test
    void aResponseThatHasBeenSentCannotBeReplaced() {
        QueryTimeoutException failure = new QueryTimeoutException("timed out", new RedisException("x"));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
                    res.getWriter().write("{}");
                    res.flushBuffer();
                    throw failure;
                }))
                .isSameAs(failure);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    /** The chain may have written the start of its own answer before it failed; none of it is wanted. */
    @Test
    void whatTheChainHadWrittenIsDropped() throws Exception {
        MockHttpServletResponse response = run(PRIVATE, (request, res) -> {
            res.getWriter().write("{\"partial\":true}");
            throw new QueryTimeoutException("timed out", new RedisException("x"));
        });

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).doesNotContain("partial").contains("platform.service-unavailable");
    }

    @Test
    void requestsThatSucceedPassThrough() throws Exception {
        MockHttpServletResponse response = run(PRIVATE, (req, res) -> {});

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEmpty();
    }

    private MockHttpServletResponse run(String path, FilterChain chain) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", path), response, chain);
        return response;
    }

    private static FilterChain failing(Throwable failure) {
        return (request, response) -> {
            if (failure instanceof ServletException servlet) {
                throw servlet;
            }
            throw (RuntimeException) failure;
        };
    }
}
