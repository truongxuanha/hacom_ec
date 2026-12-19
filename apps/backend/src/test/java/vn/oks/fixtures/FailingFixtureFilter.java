package vn.oks.fixtures;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fails requests before they reach Spring MVC, in the two ways a filter can: by {@code sendError} and by throwing. It
 * has no order, so it runs after the security chain.
 */
@Profile("fixtures")
@Component
public class FailingFixtureFilter extends OncePerRequestFilter {

    private static final String PREFIX = "/api/v1/_fixtures/filter/";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        switch (request.getRequestURI()) {
            case PREFIX + "send-error" -> {
                response.setHeader(HttpHeaders.RETRY_AFTER, "30");
                response.sendError(429, "secret filter reason");
            }
            case PREFIX + "throw" -> throw new IllegalStateException("secret filter internals");
            default -> chain.doFilter(request, response);
        }
    }
}
