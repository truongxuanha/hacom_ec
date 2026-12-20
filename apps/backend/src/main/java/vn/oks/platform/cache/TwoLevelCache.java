package vn.oks.platform.cache;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import org.springframework.cache.support.AbstractValueAdaptingCache;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * One cache: Caffeine (L1) in front of {@link ValkeyCacheStore} (L2). A read goes to L1, then L2, then the loader.
 * <p>
 * L1 holds futures, so that concurrent misses of a key load it once, and an eviction drops a load that is still running
 * without waiting for it. Keys are their texts, in both levels and in invalidation messages.
 */
final class TwoLevelCache extends AbstractValueAdaptingCache {

    private final String name;
    private final AsyncCache<String, Object> local;
    private final ValkeyCacheStore shared;
    private final Counter l1Hits;
    private final Counter l1Misses;
    private final Counter l2Hits;
    private final Counter l2Misses;

    TwoLevelCache(String name, CacheProperties.Spec spec, ValkeyCacheStore shared, MeterRegistry meters) {
        super(true);
        this.name = name;
        this.shared = shared;
        this.local = Caffeine.newBuilder()
                .expireAfterWrite(spec.l1Ttl())
                .maximumSize(spec.l1MaxSize())
                .buildAsync();
        this.l1Hits = gets(meters, "l1", "hit");
        this.l1Misses = gets(meters, "l1", "miss");
        this.l2Hits = gets(meters, "l2", "hit");
        this.l2Misses = gets(meters, "l2", "miss");
    }

    @Override
    public String getName() {
        return name;
    }

    /** L1, without the entries still loading. */
    @Override
    public Object getNativeCache() {
        return local.synchronous();
    }

    @Override
    protected @Nullable Object lookup(Object key) {
        try {
            return find(text(key), null);
        } catch (Exception e) {
            // Only a loader throws a checked exception, and there is none.
            throw new IllegalStateException(e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> @Nullable T get(Object key, Callable<T> loader) {
        String text = text(key);
        try {
            Object stored = find(text, loader);
            return (T) fromStoreValue(stored);
        } catch (Exception e) {
            throw new ValueRetrievalException(key, loader, e);
        }
    }

    @Override
    public void put(Object key, @Nullable Object value) {
        String text = text(key);
        shared.put(name, text, value);
        local.synchronous().put(text, toStoreValue(value));
    }

    @Override
    public @Nullable ValueWrapper putIfAbsent(Object key, @Nullable Object value) {
        String text = text(key);
        Object mine = local.synchronous().getIfPresent(text);
        if (mine != null) {
            return toValueWrapper(mine);
        }
        ValkeyCacheStore.Lookup existing = shared.putIfAbsent(name, text, value);
        if (existing != null) {
            return toValueWrapper(toStoreValue(existing.value()));
        }
        local.synchronous().put(text, toStoreValue(value));
        return null;
    }

    @Override
    public void evict(Object key) {
        String text = text(key);
        // Valkey first: otherwise a concurrent read could refill L1 with the old value from there.
        shared.evict(name, text);
        dropLocal(text);
    }

    @Override
    public void clear() {
        shared.clear(name);
        dropLocal(null);
    }

    /** Drops one key, or every key, from L1 only; loads still running included. */
    void dropLocal(@Nullable String key) {
        if (key == null) {
            local.asMap().clear();
        } else {
            local.asMap().remove(key);
        }
    }

    /** The stored form of the value, or null when there is none and no loader to get it. */
    private @Nullable Object find(String key, @Nullable Callable<?> loader) throws Exception {
        CompletableFuture<Object> present = local.getIfPresent(key);
        if (present != null && present.isDone()) {
            Object value = present.getNow(null);
            if (value != null) {
                l1Hits.increment();
                return value;
            }
        }
        l1Misses.increment();
        if (loader != null && inWritingTransaction()) {
            // The loader may see changes that are not committed, and may never be: nothing of it is kept.
            ValkeyCacheStore.Lookup lookup = readShared(key);
            return toStoreValue(lookup.found() ? lookup.value() : loader.call());
        }

        Flight own = new Flight();
        CompletableFuture<Object> flight = local.get(key, (ignored, executor) -> own);
        if (flight != own) {
            boolean ownCall =
                    flight instanceof Flight other && !other.isDone() && other.owner == Thread.currentThread();
            // A loader asking for its own key cannot wait for itself.
            Object value = ownCall ? null : flight.join();
            if (value != null) {
                return value;
            }
            // Its owner had nothing to share (it failed): load for this caller alone.
            return loader == null ? null : toStoreValue(loader.call());
        }
        try {
            return load(key, loader, own);
        } finally {
            if (!own.isDone()) {
                local.asMap().remove(key, own);
                own.complete(null);
            }
        }
    }

    private @Nullable Object load(String key, @Nullable Callable<?> loader, Flight own) throws Exception {
        ValkeyCacheStore.Lookup lookup = readShared(key);
        if (lookup.found()) {
            Object value = toStoreValue(lookup.value());
            own.complete(value);
            return value;
        }
        if (loader == null) {
            return null;
        }
        Object loaded = loader.call();
        Object value = toStoreValue(loaded);
        ValkeyCacheStore.Stamp stamp = lookup.stamp();
        if (stamp != null && !shared.storeLoaded(name, key, loaded, stamp)) {
            // A write overtook the load: this caller and those waiting get the value, nobody after them does.
            local.asMap().remove(key, own);
        }
        own.complete(value);
        return value;
    }

    private ValkeyCacheStore.Lookup readShared(String key) {
        ValkeyCacheStore.Lookup lookup = shared.read(name, key);
        (lookup.found() ? l2Hits : l2Misses).increment();
        return lookup;
    }

    private Counter gets(MeterRegistry meters, String level, String result) {
        return meters.counter("oks.cache.gets", "cache", name, "level", level, "result", result);
    }

    private static boolean inWritingTransaction() {
        return TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    }

    /** A key without a text of its own would differ between processes, and between restarts. */
    private static String text(Object key) {
        if (key instanceof String text) {
            return text;
        }
        try {
            if (key.getClass().getMethod("toString").getDeclaringClass() == Object.class) {
                throw new IllegalArgumentException("Cache key of type "
                        + key.getClass().getName() + " has no toString of its own: give the cache an explicit key");
            }
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
        return key.toString();
    }

    /** A load in progress and the thread doing it. */
    private static final class Flight extends CompletableFuture<Object> {
        private final Thread owner = Thread.currentThread();
    }
}
