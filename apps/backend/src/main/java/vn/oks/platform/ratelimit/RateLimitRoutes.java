package vn.oks.platform.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Finds the group of a request. Paths are matched the way Spring MVC routes them (segment by segment, after decoding):
 * comparing the raw URI would let {@code /api/v1/auth/%6Cogin} reach the login without being counted.
 */
final class RateLimitRoutes {

    private static final Pattern ROUTE = Pattern.compile("(?<method>\\*|[A-Z]+) (?<path>/\\S*)");
    private static final String ANY_METHOD = "*";

    private record Route(String method, PathPattern path, RateLimitGroup group) {

        boolean takes(String requestMethod) {
            return method.equals(ANY_METHOD) || method.equals(requestMethod);
        }
    }

    private final List<Route> routes = new ArrayList<>();

    /** @throws IllegalArgumentException for a pattern that cannot be read, so that the application does not start */
    RateLimitRoutes(List<RateLimitGroup> groups) {
        for (RateLimitGroup group : groups) {
            for (String pattern : group.patterns()) {
                Matcher route = ROUTE.matcher(pattern);
                if (!route.matches()) {
                    throw new IllegalArgumentException("Rate limit group '" + group.name() + "': pattern '" + pattern
                            + "' is not '<METHOD|*> <path>'");
                }
                routes.add(new Route(
                        route.group("method"), PathPatternParser.defaultInstance.parse(route.group("path")), group));
            }
        }
    }

    Optional<RateLimitGroup> groupFor(HttpServletRequest request) {
        PathContainer path = RequestPath.parse(request.getRequestURI(), request.getContextPath())
                .pathWithinApplication();
        // Spring MVC answers HEAD with the GET handler, so it costs as much and counts the same.
        String method = HttpMethod.HEAD.matches(request.getMethod()) ? HttpMethod.GET.name() : request.getMethod();
        return routes.stream()
                .filter(route -> route.takes(method) && route.path().matches(path))
                .map(Route::group)
                .findFirst();
    }
}
