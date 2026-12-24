package vn.oks.platform.security;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Rules for the keys and tokens in the settings.
 * <p>
 * Check them where they are used and not by a constraint on the property: Spring Boot prints a property that breaks one,
 * with its value. A message names the property and never shows the value.
 */
public final class Secrets {

    /** What {@link #isUsableKey} asks for, to follow "must" in a message. */
    public static final String KEY_RULE = "have at least 32 characters, all of them visible ASCII without spaces";

    /** Visible ASCII: a header would not carry anything else unchanged, and the Java client quotes it in its error. */
    private static final Pattern USABLE_KEY = Pattern.compile("[!-~]{32,}");

    private static final Pattern USABLE_TOKEN = Pattern.compile("[!-~]+");

    private Secrets() {}

    /** Whether a key of our own is long enough to resist guessing, and arrives unchanged in a header. */
    public static boolean isUsableKey(String key) {
        return USABLE_KEY.matcher(key).matches();
    }

    /** Whether a token somebody else has issued, of whatever length, arrives unchanged in a header. */
    public static boolean isUsableToken(String token) {
        return USABLE_TOKEN.matcher(token).matches();
    }

    /** @param secret empty when there is none, and then nothing matches */
    public static boolean matches(@Nullable String sent, String secret) {
        // The time isEqual takes depends on its first argument only, so it says nothing about the secret.
        return !secret.isEmpty() && sent != null && MessageDigest.isEqual(sent.getBytes(UTF_8), secret.getBytes(UTF_8));
    }

    /** For the {@code toString} of settings, which ends up in logs and diagnostics. */
    public static String masked(@Nullable String value) {
        return value == null || value.isEmpty() ? "not set" : "hidden";
    }
}
