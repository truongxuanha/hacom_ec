package vn.oks.routing.domain;

import java.util.Set;
import java.util.regex.Pattern;
import org.jmolecules.ddd.annotation.ValueObject;
import vn.oks.shared.error.DomainException;

/**
 * The one segment of a public address, {@code /<slug>}. It is taken as it is, never derived or repaired: the slugs of the
 * former site have to stay as they are, one that ends with a hyphen included.
 */
@ValueObject
public record Slug(String value) {

    /** The database checks the same format (routing.slugs). */
    private static final Pattern FORMAT = Pattern.compile("[a-z0-9][a-z0-9-]{0,199}");

    /** Addresses of the site itself, of the former site, and of pages that are not found through a slug. */
    private static final Set<String> RESERVED = Set.of(
            "about",
            "account",
            "admin",
            "api",
            "blogs",
            "cart",
            "catalogue",
            "collections",
            "internal",
            "news",
            "products",
            "saved",
            "search",
            "services",
            "supplier");

    public Slug {
        if (!isWellFormed(value)) {
            throw new DomainException(
                    RoutingErrorCode.INVALID_SLUG,
                    "A slug has 1 to 200 characters a-z, 0-9 and '-', and does not start with '-'.");
        }
        if (RESERVED.contains(value)) {
            throw new DomainException(RoutingErrorCode.INVALID_SLUG, "The slug is reserved for the site itself.");
        }
    }

    /** Whether the text has the format of a slug. A reserved name has it too; no entity ever gets one. */
    public static boolean isWellFormed(String text) {
        return FORMAT.matcher(text).matches();
    }
}
