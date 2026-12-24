package vn.oks.media.application.command;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import vn.oks.media.MediaProperties;
import vn.oks.media.Picture;
import vn.oks.media.Picture.Variant;
import vn.oks.media.domain.Asset;
import vn.oks.shared.runtime.Roles;

/**
 * Where the public finds the files of a picture. An address that cannot work stops the start: later it would only show as
 * pages without pictures. Messages name the property and never show its value.
 */
@Component
@EnableConfigurationProperties(MediaProperties.class)
class PictureAddresses {

    private static final String BASE_URL = "oks.media.public-base-url (OKS_MEDIA_PUBLIC_BASE_URL)";

    /** The roles that build pages. The one that migrates is not given the address. */
    private static final Profiles PRODUCTION = Profiles.of("prod & (" + Roles.API + " | " + Roles.WORKER + ")");

    private static final int MAX_PORT = 65_535;

    private final @Nullable String base;

    PictureAddresses(MediaProperties properties, Environment environment) {
        String given = properties.publicBaseUrl().strip();
        if (given.isEmpty() && environment.acceptsProfiles(PRODUCTION)) {
            throw new IllegalArgumentException(BASE_URL + " must be set in prod");
        }
        if (!given.isEmpty() && !isUsable(given)) {
            throw new IllegalArgumentException(BASE_URL
                    + " must be https://host[:port][/path], or http with the host localhost, without a slash at the"
                    + " end, a query or a user name");
        }
        this.base = given.isEmpty() ? null : given;
    }

    boolean configured() {
        return base != null;
    }

    /** Its size is the one of the widest file, not of the original, which is not public. */
    Picture pictureOf(Asset asset) {
        if (base == null) {
            throw new IllegalStateException(BASE_URL + " is not set");
        }
        String directory = base + "/i/" + asset.hash() + "/";
        List<Variant> variants = asset.widths().stream()
                .map(width -> new Variant(width, directory + width + ".avif"))
                .toList();
        int width = asset.widths().getLast();
        int height = Math.max(1, Math.toIntExact(Math.round((double) asset.height() * width / asset.width())));
        return new Picture(width, height, variants, directory + asset.fallbackWidth() + ".jpg");
    }

    private static boolean isUsable(String value) {
        try {
            URI uri = new URI(value);
            boolean secure = "https".equals(uri.getScheme());
            boolean local = "http".equals(uri.getScheme()) && "localhost".equals(uri.getHost());
            return (secure || local)
                    && uri.getHost() != null
                    && uri.getPort() != 0
                    && uri.getPort() <= MAX_PORT
                    && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null
                    && uri.getRawFragment() == null
                    && !uri.getRawPath().endsWith("/");
        } catch (URISyntaxException e) {
            // Not passed on: its message has the value.
            return false;
        }
    }
}
