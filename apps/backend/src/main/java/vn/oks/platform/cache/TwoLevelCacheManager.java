package vn.oks.platform.cache;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheDecorator;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * The application's caches, each a {@link TwoLevelCache}. Inside a transaction, puts, evictions and clears happen after
 * the commit, so that nothing is evicted and filled again from data that is about to change.
 */
final class TwoLevelCacheManager implements CacheManager {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

    private record Named(TwoLevelCache cache, Cache transactionAware) {}

    private final ConcurrentMap<String, Named> caches = new ConcurrentHashMap<>();
    private final String instanceId = UUID.randomUUID().toString();
    private final CacheProperties properties;
    private final MeterRegistry meters;
    private final ValkeyCacheStore shared;

    TwoLevelCacheManager(CacheProperties properties, RedisConnectionFactory connectionFactory, MeterRegistry meters) {
        this.properties = properties;
        this.meters = meters;
        this.shared = new ValkeyCacheStore(connectionFactory, properties, meters, instanceId);
        properties.caches().keySet().forEach(this::named);
    }

    @Override
    public Cache getCache(String name) {
        return named(name).transactionAware();
    }

    @Override
    public Collection<String> getCacheNames() {
        return Set.copyOf(caches.keySet());
    }

    /** A message from the invalidation channel: what another process wrote is dropped from L1. */
    void receive(String message) {
        CacheInvalidation invalidation = CacheInvalidation.decode(message);
        if (invalidation == null || invalidation.instanceId().equals(instanceId)) {
            return;
        }
        @Nullable Named named = caches.get(invalidation.cache());
        if (named != null) {
            named.cache().dropLocal(invalidation.key());
        }
    }

    /** For when messages may have been missed. */
    void clearLocal() {
        caches.values().forEach(named -> named.cache().dropLocal(null));
    }

    void replayPendingEvictions() {
        shared.replayUnsent();
    }

    int pendingEvictions() {
        return shared.unsentCount();
    }

    private Named named(String name) {
        return caches.computeIfAbsent(name, this::create);
    }

    private Named create(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Cache name must match " + NAME.pattern() + ": " + name);
        }
        TwoLevelCache cache = new TwoLevelCache(name, properties.spec(name), shared, meters);
        return new Named(cache, new TransactionAwareCacheDecorator(cache));
    }
}
