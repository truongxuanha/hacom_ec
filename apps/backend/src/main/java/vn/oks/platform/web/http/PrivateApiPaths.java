package vn.oks.platform.web.http;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * The part of the API that belongs to a signed-in admin: these paths use the session and CSRF protection, and their
 * responses are never stored. Everything else under {@code /api/v1/} is public and stateless.
 */
public final class PrivateApiPaths {

    public static final List<String> PATTERNS = List.of("/api/v1/admin/**", "/api/v1/auth/**");

    private static final List<PathPattern> PARSED =
            PATTERNS.stream().map(PathPatternParser.defaultInstance::parse).toList();

    private PrivateApiPaths() {}

    public static boolean matches(HttpServletRequest request) {
        // Parsed as Spring MVC parses it for routing, so an encoded path cannot reach an admin controller unnoticed.
        PathContainer path = RequestPath.parse(request.getRequestURI(), request.getContextPath())
                .pathWithinApplication();
        return PARSED.stream().anyMatch(pattern -> pattern.matches(path));
    }
}
