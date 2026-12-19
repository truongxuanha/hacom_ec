package vn.oks.platform.web.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * No cache may store an admin or auth response, whatever the code that builds it asks for. The {@code no-store} header is
 * set before the request is handled, and from then on the response ignores every other {@code Cache-Control}.
 * <p>
 * This takes a filter, because anything later can be too late: a streamed body is written on another thread, and a
 * controller that writes the servlet response itself can commit it before an interceptor or body advice runs. It runs
 * ahead of the security chain, so refused requests (401, 403) carry the same header.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class PrivateNoStoreFilter extends OncePerRequestFilter {

    /** The paths whose responses are never stored. */
    static final List<String> PATHS = List.of("/api/v1/admin/**", "/api/v1/auth/**");

    private static final List<PathPattern> PATTERNS =
            PATHS.stream().map(PathPatternParser.defaultInstance::parse).toList();

    private static final String NO_STORE = "no-store";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Parsed as Spring MVC parses it for routing, so an encoded path cannot reach an admin controller unnoticed.
        PathContainer path = RequestPath.parse(request.getRequestURI(), request.getContextPath())
                .pathWithinApplication();
        if (PATTERNS.stream().anyMatch(pattern -> pattern.matches(path))) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
            chain.doFilter(request, new NoStoreResponse(response));
        } else {
            chain.doFilter(request, response);
        }
    }

    /** A response whose {@code Cache-Control} can no longer be replaced, extended or removed. */
    private static final class NoStoreResponse extends HttpServletResponseWrapper {

        NoStoreResponse(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void setHeader(String name, @Nullable String value) {
            if (!HttpHeaders.CACHE_CONTROL.equalsIgnoreCase(name)) {
                super.setHeader(name, value);
            }
        }

        @Override
        public void addHeader(String name, String value) {
            if (!HttpHeaders.CACHE_CONTROL.equalsIgnoreCase(name)) {
                super.addHeader(name, value);
            }
        }

        /** {@code reset} drops all headers, this one included. */
        @Override
        public void reset() {
            super.reset();
            super.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        }
    }
}
