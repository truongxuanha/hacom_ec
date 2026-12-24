package vn.oks.delivery.adapter.out.http;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import org.springframework.web.util.UriComponentsBuilder;

/** The scheme, host and port of a site, and nothing else. */
record SiteAddress(URI origin) {

    private static final int MAX_PORT = 65_535;

    /**
     * @param property named in the message instead of the value, which may hold a password
     * @throws IllegalArgumentException for anything but {@code http(s)://host[:port]}
     */
    static SiteAddress parse(String value, String property) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((scheme.equals("http") || scheme.equals("https"))
                    && uri.getHost() != null
                    && uri.getPort() != 0
                    && uri.getPort() <= MAX_PORT
                    && uri.getRawUserInfo() == null
                    && uri.getRawPath().isEmpty()
                    && uri.getRawQuery() == null
                    && uri.getRawFragment() == null) {
                return new SiteAddress(new URI(scheme, null, uri.getHost(), uri.getPort(), null, null, null));
            }
        } catch (URISyntaxException e) {
            // Not passed on: its message has the value.
        }
        throw new IllegalArgumentException(
                property
                        + " must be of the form http(s)://host[:port], without a slash at the end, a path, a query or a user name");
    }

    URI revalidation() {
        return UriComponentsBuilder.fromUri(origin)
                .path("/internal/revalidate")
                .build()
                .toUri();
    }

    /** One segment below the root, whatever the slug holds. */
    URI page(String slug) {
        if (slug.isEmpty() || slug.equals(".") || slug.equals("..")) {
            throw new IllegalArgumentException("Not a slug: '" + slug + "'");
        }
        return UriComponentsBuilder.fromUri(origin)
                .pathSegment(slug)
                .build()
                .encode()
                .toUri();
    }

    @Override
    public String toString() {
        return origin.toString();
    }
}
