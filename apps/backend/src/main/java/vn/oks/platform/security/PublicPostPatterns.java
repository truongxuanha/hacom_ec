package vn.oks.platform.security;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import vn.oks.shared.web.PublicEndpointContributor;

/**
 * The {@code POST} patterns that modules open to anonymous callers, checked so that a module can open its own endpoints
 * only. A bad pattern stops the application at startup.
 */
final class PublicPostPatterns {

    /**
     * Under {@code /api/v1/}, with the resource written out in the next segment: a wildcard or variable there would reach
     * the endpoints of every module and the private paths. {@code admin} and {@code auth} are refused as that segment.
     */
    private static final Pattern ALLOWED = Pattern.compile("/api/v1/(?!(?:admin|auth)(?:/|$))[A-Za-z0-9_-]+(?:/.*)?");

    private PublicPostPatterns() {}

    /**
     * Gathers and checks the patterns.
     *
     * @return the patterns of all contributors
     * @throws IllegalStateException when one of them is not allowed
     */
    static List<String> collect(Stream<PublicEndpointContributor> contributors) {
        return contributors
                .flatMap(contributor ->
                        contributor.publicPostPatterns().stream().map(pattern -> checked(pattern, contributor)))
                .toList();
    }

    private static String checked(String pattern, PublicEndpointContributor contributor) {
        if (!ALLOWED.matcher(pattern).matches()) {
            throw new IllegalStateException("Public POST pattern '" + pattern + "' of "
                    + contributor.getClass().getName()
                    + " is not allowed: it has to start with /api/v1/<resource>, without a wildcard or variable in"
                    + " <resource>, and <resource> must not be admin or auth");
        }
        return pattern;
    }
}
