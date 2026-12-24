package vn.oks.platform.ratelimit;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.http.HttpServletRequest;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/**
 * Recognises the storefront by the key it sends. Its server renders the pages of every visitor from one address, so the
 * limit for public reads would stop the site itself. The key lifts that limit and nothing else.
 */
final class TrustedCaller {

    private static final String HEADER = "X-OKS-Internal-Key";
    private static final String EXEMPT_GROUP = "public-read";

    /** Visible ASCII: a header would not carry anything else unchanged, and the key would never match. */
    private static final Pattern USABLE_KEY = Pattern.compile("[!-~]{32,}");

    private final byte[] key;

    /**
     * @param key empty when there is none, and then nobody is trusted
     * @throws IllegalArgumentException for a key that cannot be used, so that the application does not start. Checked here
     *     and not by a constraint on the property: Spring Boot prints a property that breaks one, with its value
     */
    TrustedCaller(String key) {
        if (!key.isEmpty() && !USABLE_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException(
                    "oks.platform.rate-limit.internal-key (OKS_INTERNAL_KEY) must be empty or"
                            + " have at least 32 characters, all of them visible ASCII without spaces");
        }
        this.key = key.getBytes(UTF_8);
    }

    /** Whether this request, which falls into this group, is not to be counted. */
    boolean isExempt(RateLimitGroup group, HttpServletRequest request) {
        return group.name().equals(EXEMPT_GROUP) && sendsTheKey(request);
    }

    private boolean sendsTheKey(HttpServletRequest request) {
        String sent = request.getHeader(HEADER);
        // The time isEqual takes depends on its first argument only, so it says nothing about the key.
        return key.length > 0 && sent != null && MessageDigest.isEqual(sent.getBytes(UTF_8), key);
    }
}
