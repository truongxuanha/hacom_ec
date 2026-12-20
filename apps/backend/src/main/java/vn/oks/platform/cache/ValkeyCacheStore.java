package vn.oks.platform.cache;

import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.Currency;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import tools.jackson.databind.DatabindContext;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;

/**
 * The shared level, in Valkey.
 * <p>
 * Besides the value ({@code oks:cache:<name>::<key>}) it keeps a generation token per key, replaced by every write, and
 * an epoch token per cache, replaced by {@code clear}. A load sees both before it asks the database, and its result is
 * stored only if neither has changed meanwhile: a load that was overtaken by a write cannot put the old value back. A
 * value also names the epoch it was stored in, so clearing a cache is one command: what is older is no longer read, and
 * expires by itself.
 * <p>
 * Nothing here throws when Valkey fails. After a failure Valkey is left alone for a moment, so that requests do not each
 * wait for a timeout; an eviction it did not take is remembered and replayed, and until then what it holds for that key
 * is not read.
 */
final class ValkeyCacheStore {

    private static final Logger log = LoggerFactory.getLogger(ValkeyCacheStore.class);

    static final Duration PAUSE_AFTER_FAILURE = Duration.ofSeconds(5);

    /** Longer than any load may take: a generation token must outlive the loads that saw the one before it. */
    private static final Duration SHORTEST_GENERATION_TTL = Duration.ofMinutes(10);

    /** Past this many unsent evictions, those of a cache are folded into one clear of it. */
    private static final int MOST_UNSENT = 10_000;

    // KEYS: value, generation, epoch. ARGV: the epoch to start with if the cache has none.
    private static final RedisScript<List<?>> READ = script("""
            local epoch = redis.call('GET', KEYS[3])
            if not epoch then
              epoch = ARGV[1]
              redis.call('SET', KEYS[3], epoch)
            end
            return {redis.call('GET', KEYS[1]), redis.call('GET', KEYS[2]), epoch}
            """, List.class);

    // KEYS: value, generation, epoch. ARGV: generation seen ('' for none), epoch seen, value, value TTL.
    private static final RedisScript<Long> STORE_LOADED = script("""
            if (redis.call('GET', KEYS[2]) or '') ~= ARGV[1] or redis.call('GET', KEYS[3]) ~= ARGV[2] then
              return 0
            end
            redis.call('SET', KEYS[1], ARGV[3], 'PX', ARGV[4])
            return 1
            """, Long.class);

    // KEYS: value, generation, epoch. ARGV: new generation, its TTL, value, value TTL, epoch seen, channel, message.
    private static final RedisScript<Long> PUT = script("""
            redis.call('DEL', KEYS[1])
            redis.call('SET', KEYS[2], ARGV[1], 'PX', ARGV[2])
            if redis.call('GET', KEYS[3]) == ARGV[5] then
              redis.call('SET', KEYS[1], ARGV[3], 'PX', ARGV[4])
            end
            redis.call('PUBLISH', ARGV[6], ARGV[7])
            return 1
            """, Long.class);

    // Like PUT, but only if value, generation and epoch are still what was seen ('' for none).
    // ARGV: new generation, its TTL, value, value TTL, epoch seen, channel, message, generation seen, value seen.
    private static final RedisScript<Long> PUT_IF_UNCHANGED = script("""
            if (redis.call('GET', KEYS[1]) or '') ~= ARGV[9] or (redis.call('GET', KEYS[2]) or '') ~= ARGV[8]
                or redis.call('GET', KEYS[3]) ~= ARGV[5] then
              return 0
            end
            redis.call('SET', KEYS[2], ARGV[1], 'PX', ARGV[2])
            redis.call('SET', KEYS[1], ARGV[3], 'PX', ARGV[4])
            redis.call('PUBLISH', ARGV[6], ARGV[7])
            return 1
            """, Long.class);

    // KEYS: value, generation. ARGV: new generation, its TTL, channel, message.
    // The deletion comes first, here and in PUT and CLEAR: a full Valkey refuses the writes of a script, unless the
    // script
    // has written already. An eviction must get through, or the old value stays readable.
    private static final RedisScript<Long> EVICT = script("""
            redis.call('DEL', KEYS[1])
            redis.call('SET', KEYS[2], ARGV[1], 'PX', ARGV[2])
            redis.call('PUBLISH', ARGV[3], ARGV[4])
            return 1
            """, Long.class);

    // KEYS: epoch. ARGV: new epoch, channel, message.
    private static final RedisScript<Long> CLEAR = script("""
            redis.call('DEL', KEYS[1])
            redis.call('SET', KEYS[1], ARGV[1])
            redis.call('PUBLISH', ARGV[2], ARGV[3])
            return 1
            """, Long.class);

    private static final byte[] NONE = new byte[0];

    /** What a load saw before it asked the database. */
    record Stamp(byte[] generation, byte[] epoch, byte[] value) {}

    /**
     * What the shared level says about a key.
     *
     * @param found whether there is a value, which may be null
     * @param stamp for storing what gets loaded instead; null when Valkey cannot be asked
     */
    record Lookup(
            boolean found, @Nullable Object value, @Nullable Stamp stamp) {}

    private static final Lookup UNAVAILABLE = new Lookup(false, null, null);

    /** The JSON stored under a value key. */
    record CachedValue(String epoch, @Nullable Object value) {}

    /** An eviction Valkey has not taken; a null key stands for the whole cache. */
    private record Unsent(String cache, @Nullable String key) {}

    private final RedisTemplate<String, byte[]> valkey = new RedisTemplate<>();
    private final GenericJacksonJsonRedisSerializer json = GenericJacksonJsonRedisSerializer.builder()
            .enableDefaultTyping(cacheableTypes())
            // A date-time keeps the offset and zone it was written with, instead of coming back in UTC.
            .customize(mapper -> mapper.enable(DateTimeFeature.WRITE_DATES_WITH_ZONE_ID)
                    .disable(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE))
            .build();
    private final CacheProperties properties;
    private final MeterRegistry meters;
    private final String instanceId;

    /** The number tells a later failure of the same eviction from the one being replayed. */
    private final ConcurrentMap<Unsent, Long> unsent = new ConcurrentHashMap<>();

    /** Caches and reasons already warned about: a value Valkey cannot hold comes back with every miss. */
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    private final AtomicLong failures = new AtomicLong();
    private volatile long retryAt = System.nanoTime();

    ValkeyCacheStore(
            RedisConnectionFactory connectionFactory,
            CacheProperties properties,
            MeterRegistry meters,
            String instanceId) {
        valkey.setConnectionFactory(connectionFactory);
        valkey.setKeySerializer(RedisSerializer.string());
        valkey.setValueSerializer(RedisSerializer.byteArray());
        valkey.afterPropertiesSet();
        this.properties = properties;
        this.meters = meters;
        this.instanceId = instanceId;
    }

    Lookup read(String cache, String key) {
        if (isUnsent(cache, key)) {
            return UNAVAILABLE;
        }
        List<?> reply = unlessPaused(cache, "read", () -> valkey.execute(READ, keys(cache, key), bytes(newToken())));
        if (reply == null) {
            return UNAVAILABLE;
        }
        byte[] stored = (byte[]) reply.get(0);
        byte[] generation = (byte[]) reply.get(1);
        byte[] epoch = (byte[]) reply.get(2);
        Stamp stamp = new Stamp(generation == null ? NONE : generation, epoch, stored == null ? NONE : stored);
        if (stored != null) {
            try {
                if (json.deserialize(stored) instanceof CachedValue cached
                        && cached.epoch().equals(text(epoch))) {
                    return new Lookup(true, cached.value(), stamp);
                }
            } catch (RuntimeException e) {
                // Written by another version of the application, or damaged: load it again and replace it.
                count(cache, "deserialize");
                log.warn("An entry of cache {} cannot be read and is loaded again: {}", cache, e.toString());
            }
        }
        return new Lookup(false, null, stamp);
    }

    /** False if a write overtook the load, so that the value must not be kept anywhere. */
    boolean storeLoaded(String cache, String key, @Nullable Object value, Stamp stamp) {
        byte[] encoded = encode(cache, value, stamp);
        if (encoded == null) {
            return true;
        }
        Long stored = unlessPaused(
                cache,
                "write",
                () -> valkey.execute(
                        STORE_LOADED,
                        keys(cache, key),
                        stamp.generation(),
                        stamp.epoch(),
                        encoded,
                        millis(l2Ttl(cache))));
        return stored == null || stored == 1;
    }

    /** Whether Valkey took the value; when not, the caller is the only one to have it. */
    boolean put(String cache, String key, @Nullable Object value) {
        Stamp stamp = read(cache, key).stamp();
        byte[] encoded = stamp == null ? null : encode(cache, value, stamp);
        if (stamp == null || encoded == null) {
            // The new value cannot be stored; the old one must go all the same.
            evict(cache, key);
            return false;
        }
        Long done = unlessPaused(
                cache,
                "put",
                () -> valkey.execute(
                        PUT,
                        keys(cache, key),
                        bytes(newToken()),
                        millis(generationTtl(cache)),
                        encoded,
                        millis(l2Ttl(cache)),
                        stamp.epoch(),
                        bytes(CacheInvalidation.CHANNEL),
                        message(cache, key)));
        if (done == null) {
            remember(cache, key);
            return false;
        }
        return true;
    }

    /** What is there already; otherwise nothing found, with a stamp if Valkey now holds the value and without if not. */
    Lookup putIfAbsent(String cache, String key, @Nullable Object value) {
        while (true) {
            Lookup current = read(cache, key);
            if (current.found()) {
                return current;
            }
            Stamp stamp = current.stamp();
            byte[] encoded = stamp == null ? null : encode(cache, value, stamp);
            if (stamp == null || encoded == null) {
                return UNAVAILABLE;
            }
            Long stored = unlessPaused(
                    cache,
                    "put",
                    () -> valkey.execute(
                            PUT_IF_UNCHANGED,
                            keys(cache, key),
                            bytes(newToken()),
                            millis(generationTtl(cache)),
                            encoded,
                            millis(l2Ttl(cache)),
                            stamp.epoch(),
                            bytes(CacheInvalidation.CHANNEL),
                            message(cache, key),
                            stamp.generation(),
                            stamp.value()));
            if (stored == null) {
                return UNAVAILABLE;
            }
            if (stored == 1) {
                return current;
            }
            // Someone else wrote in between: look again.
        }
    }

    void evict(String cache, String key) {
        if (unlessPaused(cache, "evict", () -> sendEviction(cache, key)) == null) {
            remember(cache, key);
        }
    }

    void clear(String cache) {
        if (unlessPaused(cache, "clear", () -> sendClear(cache)) == null) {
            remember(cache, null);
        }
    }

    /** Sends the evictions Valkey has not taken yet. This is also how a pause ends early. */
    void replayUnsent() {
        for (Map.Entry<Unsent, Long> entry : unsent.entrySet()) {
            String cache = entry.getKey().cache();
            String key = entry.getKey().key();
            Long sent = attempt(cache, "replay", () -> key == null ? sendClear(cache) : sendEviction(cache, key));
            if (sent == null) {
                return;
            }
            unsent.remove(entry.getKey(), entry.getValue());
        }
    }

    int unsentCount() {
        return unsent.size();
    }

    private Long sendEviction(String cache, String key) {
        return valkey.execute(
                EVICT,
                List.of(valueKey(cache, key), generationKey(cache, key)),
                bytes(newToken()),
                millis(generationTtl(cache)),
                bytes(CacheInvalidation.CHANNEL),
                message(cache, key));
    }

    private Long sendClear(String cache) {
        return valkey.execute(
                CLEAR,
                List.of(epochKey(cache)),
                bytes(newToken()),
                bytes(CacheInvalidation.CHANNEL),
                message(cache, null));
    }

    private void remember(String cache, @Nullable String key) {
        String kept = unsent.size() < MOST_UNSENT ? key : null;
        if (kept == null) {
            unsent.keySet().removeIf(entry -> entry.cache().equals(cache));
        }
        unsent.put(new Unsent(cache, kept), failures.incrementAndGet());
    }

    private boolean isUnsent(String cache, String key) {
        return !unsent.isEmpty()
                && (unsent.containsKey(new Unsent(cache, key)) || unsent.containsKey(new Unsent(cache, null)));
    }

    private <T> @Nullable T unlessPaused(String cache, String operation, Supplier<T> command) {
        return System.nanoTime() - retryAt < 0 ? null : attempt(cache, operation, command);
    }

    /** Null when Valkey failed. */
    private <T> @Nullable T attempt(String cache, String operation, Supplier<T> command) {
        try {
            T result = command.get();
            retryAt = System.nanoTime();
            return result;
        } catch (RuntimeException e) {
            retryAt = System.nanoTime() + PAUSE_AFTER_FAILURE.toNanos();
            count(cache, operation);
            log.warn(
                    "Valkey failed ({} of cache {}), not asking again for {}s: {}",
                    operation,
                    cache,
                    PAUSE_AFTER_FAILURE.toSeconds(),
                    e.toString());
            return null;
        }
    }

    /** Null when Valkey must not hold the value: it cannot be written as JSON, or would come back as something else. */
    private byte @Nullable [] encode(String cache, @Nullable Object value, Stamp stamp) {
        byte[] encoded;
        try {
            encoded = json.serialize(new CachedValue(text(stamp.epoch()), value));
        } catch (RuntimeException e) {
            keptLocal(cache, "serialize", e.toString());
            return null;
        }
        // Read back before it is stored: what JSON changes without a word (the keys of a map become strings) would
        // otherwise be served to whoever reads it from here.
        try {
            if (json.deserialize(encoded) instanceof CachedValue read && Objects.deepEquals(read.value(), value)) {
                return encoded;
            }
            keptLocal(cache, "round-trip", "it reads back as something that is not equal to it");
        } catch (RuntimeException e) {
            keptLocal(cache, "round-trip", e.toString());
        }
        return null;
    }

    private void keptLocal(String cache, String operation, String reason) {
        count(cache, operation);
        if (warned.add(cache + ' ' + operation)) {
            log.warn("A value of cache {} stays in this process, Valkey cannot hold it: {}", cache, reason);
        } else {
            log.debug("A value of cache {} stays in this process, Valkey cannot hold it: {}", cache, reason);
        }
    }

    private void count(String cache, String operation) {
        meters.counter("oks.cache.errors", "cache", cache, "operation", operation)
                .increment();
    }

    private Duration l2Ttl(String cache) {
        return properties.spec(cache).l2Ttl();
    }

    private Duration generationTtl(String cache) {
        Duration ttl = l2Ttl(cache);
        return ttl.compareTo(SHORTEST_GENERATION_TTL) > 0 ? ttl : SHORTEST_GENERATION_TTL;
    }

    private byte[] message(String cache, @Nullable String key) {
        return bytes(new CacheInvalidation(instanceId, cache, key).encode());
    }

    /** Cache names have no colon, so none of these prefixes can be read as part of another cache's key. */
    private static String valueKey(String cache, String key) {
        return "oks:cache:" + cache + "::" + key;
    }

    private static String generationKey(String cache, String key) {
        return "oks:cache-gen:" + cache + "::" + key;
    }

    private static String epochKey(String cache) {
        return "oks:cache-epoch:" + cache;
    }

    private static List<String> keys(String cache, String key) {
        return List.of(valueKey(cache, key), generationKey(cache, key), epochKey(cache));
    }

    private static String newToken() {
        return UUID.randomUUID().toString();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static byte[] millis(Duration duration) {
        return bytes(Long.toString(duration.toMillis()));
    }

    /**
     * The classes JSON from Valkey may name: the application's own, and the JDK's values and containers. Anything else is
     * refused, so that whoever can write to Valkey cannot make the application run a constructor of their choice; much of
     * {@code java.util} and {@code java.lang} has side effects or holds resources.
     */
    private static PolymorphicTypeValidator cacheableTypes() {
        return BasicPolymorphicTypeValidator.builder()
                .allowIfSubType(new BasicPolymorphicTypeValidator.TypeMatcher() {
                    @Override
                    public boolean match(DatabindContext context, Class<?> type) {
                        return isValueType(type);
                    }
                })
                .build();
    }

    private static boolean isValueType(Class<?> type) {
        if (type.isArray()) {
            Class<?> element = type.getComponentType();
            // The elements of an Object[] name their own classes, which are checked in turn.
            return element.isPrimitive() || element == Object.class || isValueType(element);
        }
        if (type.getName().startsWith("vn.oks.")) {
            return true;
        }
        return switch (type.getPackageName()) {
            case "java.time", "java.math" -> true;
            case "java.lang" ->
                Number.class.isAssignableFrom(type)
                        || type == String.class
                        || type == Boolean.class
                        || type == Character.class;
            case "java.util" ->
                Collection.class.isAssignableFrom(type)
                        || Map.class.isAssignableFrom(type)
                        || type == UUID.class
                        || type == Date.class
                        || type == Currency.class
                        || type == Locale.class;
            default -> false;
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> RedisScript<T> script(String source, Class<?> result) {
        return (RedisScript<T>) RedisScript.of(source, result);
    }
}
