package vn.oks.platform.cache;

import org.jspecify.annotations.Nullable;

/**
 * One message on the invalidation channel, {@code <instanceId>|<cache>|<key-or-*>}. The key comes last because it may
 * contain anything.
 *
 * @param instanceId the process that sent it
 * @param key the key to drop, or null for every key of the cache
 */
record CacheInvalidation(
        String instanceId, String cache, @Nullable String key) {

    static final String CHANNEL = "oks:cache:invalidate";

    private static final String EVERY_KEY = "*";

    String encode() {
        return instanceId + "|" + cache + "|" + (key == null ? EVERY_KEY : key);
    }

    /** Null for a message of any other shape. */
    static @Nullable CacheInvalidation decode(String message) {
        String[] parts = message.split("\\|", 3);
        if (parts.length != 3) {
            return null;
        }
        return new CacheInvalidation(parts[0], parts[1], EVERY_KEY.equals(parts[2]) ? null : parts[2]);
    }
}
