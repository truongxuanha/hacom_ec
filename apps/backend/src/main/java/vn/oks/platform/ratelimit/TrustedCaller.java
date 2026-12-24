package vn.oks.platform.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import vn.oks.platform.security.Secrets;

/**
 * Recognises the storefront by the key it sends. Its server renders the pages of every visitor from one address, so the
 * limit for public reads would stop the site itself. The key lifts that limit and nothing else.
 */
final class TrustedCaller {

    private static final String HEADER = "X-OKS-Internal-Key";
    private static final String EXEMPT_GROUP = "public-read";

    private final String key;

    /**
     * @param key empty when there is none, and then nobody is trusted
     * @throws IllegalArgumentException for a key that cannot be used, so that the application does not start. Checked here
     *     and not by a constraint on the property: Spring Boot prints a property that breaks one, with its value
     */
    TrustedCaller(String key) {
        if (!key.isEmpty() && !Secrets.isUsableKey(key)) {
            throw new IllegalArgumentException(
                    "oks.platform.rate-limit.internal-key (OKS_INTERNAL_KEY) must be empty or " + Secrets.KEY_RULE);
        }
        this.key = key;
    }

    /** Whether this request, which falls into this group, is not to be counted. */
    boolean isExempt(RateLimitGroup group, HttpServletRequest request) {
        return group.name().equals(EXEMPT_GROUP) && Secrets.matches(request.getHeader(HEADER), key);
    }
}
