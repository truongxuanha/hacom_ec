package vn.oks.platform.cache;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.shared.money.Money;

@SpringBootTest(properties = "oks.platform.cache.short-lived.l2-ttl=5s")
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("api")
class TwoLevelCacheTests {

    private static final String NAME = "two-level";

    private final String key = UUID.randomUUID().toString();
    private final AtomicInteger loads = new AtomicInteger();

    @Autowired
    private CacheManager caches;

    @Autowired
    private CacheProperties properties;

    @Autowired
    private RedisConnectionFactory connectionFactory;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private Lookups lookups;

    private Cache cache;

    @BeforeEach
    @SuppressWarnings("NullAway.Init")
    void findCache() {
        cache = cacheNamed(NAME);
    }

    @Test
    void missLoadsOnceAndPopulatesBothLevels() {
        assertThat(cache.get(key, counting("v"))).isEqualTo("v");
        assertThat(cache.get(key, counting("other"))).isEqualTo("v");

        assertThat(loads).hasValue(1);
        assertThat(l1(cache).asMap()).containsKey(key);
        assertThat(redis.hasKey(l2Key(NAME, key))).isTrue();
    }

    @Test
    void l1HitDoesNotTouchL2() {
        cache.get(key, counting("v"));
        double l1Hits = gets("l1", "hit");
        double l2Hits = gets("l2", "hit");
        double l2Misses = gets("l2", "miss");
        // Gone from Valkey behind the cache's back: only L1 can answer now.
        redis.delete(l2Key(NAME, key));

        assertThat(cache.get(key, counting("reloaded"))).isEqualTo("v");

        assertThat(gets("l1", "hit") - l1Hits).isEqualTo(1);
        assertThat(gets("l2", "hit")).isEqualTo(l2Hits);
        assertThat(gets("l2", "miss")).isEqualTo(l2Misses);
    }

    @Test
    void l2HitRefillsL1() {
        cache.get(key, counting("v"));
        l1(cache).invalidateAll();
        double l2Hits = gets("l2", "hit");

        assertThat(cache.get(key, counting("reloaded"))).isEqualTo("v");

        assertThat(gets("l2", "hit") - l2Hits).isEqualTo(1);
        assertThat(l1(cache).asMap()).containsKey(key);
    }

    @Test
    void evictRemovesBothLevels() {
        cache.get(key, counting("old"));

        cache.evict(key);

        assertThat(l1(cache).asMap()).doesNotContainKey(key);
        assertThat(redis.hasKey(l2Key(NAME, key))).isFalse();
        assertThat(cache.get(key, counting("new"))).isEqualTo("new");
    }

    @Test
    void clearForgetsEveryEntry() {
        cache.get(key, counting("old"));

        cache.clear();

        assertThat(l1(cache).asMap()).isEmpty();
        // The old value may still sit in Valkey until its TTL; it must not be read again.
        assertThat(cache.get(key, counting("new"))).isEqualTo("new");
    }

    @Test
    void evictInsideTransactionAppliesAfterCommit() {
        cache.get(key, counting("old"));

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            cache.evict(key);

            assertThat(cache.get(key, String.class)).isEqualTo("old");
            assertThat(redis.hasKey(l2Key(NAME, key))).isTrue();
        });

        assertThat(cache.get(key)).isNull();
        assertThat(redis.hasKey(l2Key(NAME, key))).isFalse();
    }

    @Test
    void whatAWritingTransactionLoadsIsNotCached() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            assertThat(cache.get(key, counting("uncommitted"))).isEqualTo("uncommitted");
            status.setRollbackOnly();
        });

        assertThat(redis.hasKey(l2Key(NAME, key))).isFalse();
        assertThat(cache.get(key, counting("committed"))).isEqualTo("committed");
    }

    @Test
    void aReadOnlyTransactionFillsTheCache() {
        TransactionTemplate readOnly = new TransactionTemplate(transactions);
        readOnly.setReadOnly(true);

        readOnly.executeWithoutResult(status -> cache.get(key, counting("v")));

        assertThat(redis.hasKey(l2Key(NAME, key))).isTrue();
        assertThat(l1(cache).asMap()).containsKey(key);
    }

    enum Write {
        EVICT,
        CLEAR,
        PUT
    }

    /** Another process changes the data while this one is still loading what it was before. */
    @ParameterizedTest
    @EnumSource(Write.class)
    void aLoadOvertakenByAWriteInAnotherProcessIsNotCached(Write write) {
        Cache elsewhere = otherProcess().getCache(NAME);

        String loaded = cache.get(key, () -> {
            switch (write) {
                case EVICT -> elsewhere.evict(key);
                case CLEAR -> elsewhere.clear();
                case PUT -> elsewhere.put(key, "fresh");
            }
            return "stale";
        });

        assertThat(loaded).isEqualTo("stale");
        assertThat(cache.get(key, counting("fresh"))).isEqualTo("fresh");
    }

    @Test
    void concurrentMissesLoadOnce() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        Callable<String> slow = () -> {
            loads.incrementAndGet();
            assertThat(release.await(10, SECONDS)).isTrue();
            return "v";
        };

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> results = new ArrayList<>();
            for (int caller = 0; caller < 8; caller++) {
                results.add(executor.submit(() -> cache.get(key, slow)));
            }
            Thread.sleep(300);
            release.countDown();
            for (Future<String> result : results) {
                assertThat(result.get()).isEqualTo("v");
            }
        }

        assertThat(loads).hasValue(1);
    }

    @Test
    void aFailedLoadIsNotCached() {
        assertThatThrownBy(() -> cache.get(key, () -> {
                    throw new IllegalStateException("boom");
                }))
                .isInstanceOf(Cache.ValueRetrievalException.class)
                .hasRootCauseMessage("boom");

        assertThat(cache.get(key, counting("v"))).isEqualTo("v");
    }

    @Test
    void aFailureIsNotHandedToACallerThatWasWaiting() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch fail = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> first = executor.submit(() -> cache.get(key, () -> {
                loading.countDown();
                assertThat(fail.await(10, SECONDS)).isTrue();
                throw new IllegalStateException("boom");
            }));
            assertThat(loading.await(10, SECONDS)).isTrue();
            Future<String> second = executor.submit(() -> cache.get(key, counting("mine")));
            Thread.sleep(300);
            fail.countDown();

            assertThatThrownBy(first::get).hasRootCauseMessage("boom");
            assertThat(second.get()).isEqualTo("mine");
        }
    }

    @Test
    void aLoaderMayAskForItsOwnKey() {
        String value = cache.get(key, () -> "outer " + cache.get(key, counting("inner")));

        assertThat(value).isEqualTo("outer inner");
    }

    private record Item(UUID id, String name, Money price, Instant at, List<String> tags, Map<String, Long> stock) {}

    private record Mixed(Object anything, List<Object> many, Long boxed) {}

    private enum Colour {
        RED
    }

    private record Prices(Map<Long, BigDecimal> byId) {}

    private record Window(OffsetDateTime from, ZonedDateTime until, LocalDateTime local) {}

    static Stream<Object> values() {
        Item item = new Item(
                UUID.randomUUID(),
                "Laptop",
                new Money(new BigDecimal("12990000.50"), "VND"),
                Instant.parse("2026-12-20T06:19:12.505469088Z"),
                List.of("new"),
                Map.of("hanoi", 3L));
        return Stream.of(
                item,
                List.of(item),
                List.of(),
                Stream.of(item).toList(),
                new ArrayList<>(List.of(item)),
                Set.of(item),
                Map.of("first", item),
                Map.of(),
                List.of(List.of(1L, 2L)),
                "text",
                7,
                7L,
                true,
                new BigDecimal("1.10"),
                item.id(),
                item.at(),
                Colour.RED,
                new Mixed(Colour.RED, List.of(1L, item.id(), item), 9L),
                new Prices(Map.of(42L, new BigDecimal("1.50"))),
                OffsetDateTime.parse("2026-12-20T00:00:00+07:00"),
                ZonedDateTime.parse("2026-12-20T10:00:00+07:00[Asia/Ho_Chi_Minh]"),
                new Window(
                        OffsetDateTime.parse("2026-12-20T00:00:00+07:00"),
                        ZonedDateTime.parse("2026-12-20T10:00:00+07:00[Asia/Ho_Chi_Minh]"),
                        LocalDateTime.parse("2026-12-20T10:00:00")));
    }

    @ParameterizedTest
    @MethodSource("values")
    void aValueComesBackFromValkeyAsItWentIn(Object value) {
        cache.get(key, () -> value);
        l1(cache).invalidateAll();

        Object back = cache.get(key, () -> fail("not read back from Valkey"));

        assertThat(back).isEqualTo(value);
    }

    static Stream<Object> valuesJsonWouldChange() {
        return Stream.of(Map.of(42L, "a"), new HashMap<>(Map.of(UUID.randomUUID(), "a")), List.of(Map.of(1, "a")));
    }

    /** JSON has only string keys: without a declared key type they would come back as strings. */
    @ParameterizedTest
    @MethodSource("valuesJsonWouldChange")
    void aValueThatWouldNotReadBackAsItIsStaysOutOfValkey(Object value) {
        assertThat(cache.get(key, () -> value)).isEqualTo(value);
        assertThat(redis.hasKey(l2Key(NAME, key))).isFalse();

        l1(cache).invalidateAll();

        assertThat(cache.get(key, () -> value)).isEqualTo(value);
    }

    @Test
    void waitersShareOneReloadWhenTheOwnerOfALoadFails() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch fail = new CountDownLatch(1);
        Callable<String> reload = () -> {
            loads.incrementAndGet();
            Thread.sleep(200);
            return "v";
        };

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> owner = executor.submit(() -> cache.get(key, () -> {
                loading.countDown();
                assertThat(fail.await(10, SECONDS)).isTrue();
                throw new IllegalStateException("boom");
            }));
            assertThat(loading.await(10, SECONDS)).isTrue();
            List<Future<String>> waiters = new ArrayList<>();
            for (int caller = 0; caller < 20; caller++) {
                waiters.add(executor.submit(() -> cache.get(key, reload)));
            }
            Thread.sleep(300);
            fail.countDown();
            assertThatThrownBy(owner::get).hasRootCauseMessage("boom");
            for (Future<String> waiter : waiters) {
                assertThat(waiter.get()).isEqualTo("v");
            }
        }

        assertThat(loads).hasValue(1);
    }

    /** A database that is down gets one more try from those waiting, not one from each of them. */
    @Test
    void whenTheReloadFailsTooItsWaitersFailWithIt() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch fail = new CountDownLatch(1);
        Callable<String> reload = () -> {
            loads.incrementAndGet();
            Thread.sleep(200);
            throw new IllegalStateException("still down");
        };

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> owner = executor.submit(() -> cache.get(key, () -> {
                loading.countDown();
                assertThat(fail.await(10, SECONDS)).isTrue();
                throw new IllegalStateException("down");
            }));
            assertThat(loading.await(10, SECONDS)).isTrue();
            List<Future<String>> waiters = new ArrayList<>();
            for (int caller = 0; caller < 20; caller++) {
                waiters.add(executor.submit(() -> cache.get(key, reload)));
            }
            Thread.sleep(300);
            fail.countDown();
            assertThatThrownBy(owner::get).hasRootCauseMessage("down");
            for (Future<String> waiter : waiters) {
                assertThatThrownBy(waiter::get).hasRootCauseMessage("still down");
            }
        }

        assertThat(loads).hasValue(1);
        assertThat(cache.get(key, counting("up again"))).isEqualTo("up again");
    }

    @Test
    void aCallerAfterAnEvictionDoesNotWaitForTheLoadItOvertook() throws Exception {
        assertThat(readAfterAWriteDuringALoad(() -> cache.evict(key))).isEqualTo("loaded");
    }

    @Test
    void aCallerAfterAPutIfAbsentDoesNotWaitForTheLoadItOvertook() throws Exception {
        assertThat(readAfterAWriteDuringALoad(
                        () -> assertThat(cache.putIfAbsent(key, "put")).isNull()))
                .isEqualTo("put");
    }

    /**
     * What a caller gets who arrives after {@code write}, while a load begun before it is still running; its own loader
     * would answer "loaded".
     */
    private @Nullable String readAfterAWriteDuringALoad(Runnable write) throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> first = executor.submit(() -> cache.get(key, () -> {
                loading.countDown();
                assertThat(release.await(10, SECONDS)).isTrue();
                return "stale";
            }));
            assertThat(loading.await(10, SECONDS)).isTrue();
            write.run();
            Future<String> second = executor.submit(() -> cache.get(key, counting("loaded")));
            String seen;
            try {
                seen = second.get(5, SECONDS);
            } finally {
                release.countDown();
            }
            assertThat(first.get()).isEqualTo("stale");
            assertThat(cache.get(key, counting("later"))).isEqualTo(seen);
            return seen;
        }
    }

    /** A copy kept by the writer could outlive a later write whose message came in before it was kept. */
    @Test
    void aPutLeavesTheNextReadToValkey() {
        cache.put(key, "v");

        assertThat(l1(cache).asMap()).doesNotContainKey(key);
        assertThat(cache.get(key, counting("other"))).isEqualTo("v");
        assertThat(loads).hasValue(0);
    }

    /** What a process publishes comes back to it; what it has loaded since must stay. */
    @Test
    void aProcessIgnoresItsOwnMessages() throws InterruptedException {
        BlockingQueue<String> published = new LinkedBlockingQueue<>();
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> published.add(new String(message.getBody(), StandardCharsets.UTF_8)),
                ChannelTopic.of(CacheInvalidation.CHANNEL));
        container.afterPropertiesSet();
        container.start();
        try {
            cache.evict(key);
            String own = Objects.requireNonNull(published.poll(5, SECONDS));
            assertThat(own).endsWith("|" + NAME + "|" + key);
            cache.get(key, counting("v"));

            ((TwoLevelCacheManager) caches).receive(own);

            assertThat(l1(cache).asMap()).containsKey(key);
        } finally {
            container.stop();
        }
    }

    @Test
    void differentArgumentsNeverShareAKey() {
        assertThat(List.of(
                        lookups.search(key + ", b", "c"),
                        lookups.search(key, "b, c"),
                        lookups.search(key, null),
                        lookups.search(key, "null")))
                .doesNotHaveDuplicates();
        assertThat(lookups.findBy(new Query(key + ", sort=b", "c")))
                .isNotEqualTo(lookups.findBy(new Query(key, "b, sort=c")));
    }

    @Test
    void anEvictionNamingTheSameArgumentsFindsTheEntry() {
        String first = lookups.search(key, "c");
        assertThat(lookups.search(key, "c")).isEqualTo(first);

        lookups.forget(key, "c");

        assertThat(lookups.search(key, "c")).isNotEqualTo(first);
    }

    @Test
    @SuppressWarnings("NullAway")
    void aNullResultIsCachedToo() {
        Callable<String> nothing = () -> {
            loads.incrementAndGet();
            return null;
        };
        assertThat(cache.get(key, nothing)).isNull();
        l1(cache).invalidateAll();

        assertThat(cache.get(key, counting("late"))).isNull();

        assertThat(loads).hasValue(1);
        assertThat(cache.get(key)).isNotNull();
    }

    @Test
    void anUnreadableValueIsLoadedAgainAndReplaced() {
        redis.opsForValue().set(l2Key(NAME, key), "not json");

        assertThat(cache.get(key, counting("v"))).isEqualTo("v");

        l1(cache).invalidateAll();
        assertThat(cache.get(key, counting("reloaded"))).isEqualTo("v");
    }

    /**
     * Whoever can write to Valkey must not be able to make the application run a constructor of their choice. A
     * {@code java.util.Timer} shows it, alone and as the element of an array: building one starts a thread.
     */
    @ParameterizedTest
    @ValueSource(strings = {"{\"@class\":\"java.util.Timer\"}", "[\"[Ljava.util.Timer;\",[{}]]"})
    void aClassThatIsNotAValueIsNeverInstantiated(String value) {
        redis.opsForValue()
                .set(
                        l2Key(NAME, key),
                        "{\"@class\":\"vn.oks.platform.cache.ValkeyCacheStore$CachedValue\",\"epoch\":\"e\",\"value\":"
                                + value + "}");
        long timers = timerThreads();

        assertThat(cache.get(key, counting("v"))).isEqualTo("v");

        assertThat(timerThreads()).isEqualTo(timers);
    }

    private static long timerThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("Timer-"))
                .count();
    }

    @Test
    void putReplacesAndPutIfAbsentKeepsWhatIsThere() {
        assertThat(cache.putIfAbsent(key, "first")).isNull();
        Cache.ValueWrapper kept = Objects.requireNonNull(cache.putIfAbsent(key, "second"));
        assertThat(kept.get()).isEqualTo("first");

        cache.put(key, "third");

        l1(cache).invalidateAll();
        assertThat(cache.get(key, String.class)).isEqualTo("third");
    }

    @Test
    void aCacheTakesItsConfiguredLifetime() {
        cacheNamed("short-lived").get(key, counting("v"));
        cache.get(key, counting("v"));

        assertThat(redis.getExpire(l2Key("short-lived", key), SECONDS)).isBetween(1L, 5L);
        assertThat(redis.getExpire(l2Key(NAME, key), SECONDS)).isBetween(590L, 600L);
    }

    @Test
    void aKeyWithoutAStringFormOfItsOwnIsRefused() {
        assertThatThrownBy(() -> cache.get(new Object(), counting("v"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aCacheNameCannotCarryKeySeparators() {
        assertThatThrownBy(() -> caches.getCache("products::1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cacheableMethodsUseTheTwoLevelCache() {
        assertThat(lookups.find(key)).isEqualTo("item " + key);
        assertThat(lookups.find(key)).isEqualTo("item " + key);

        assertThat(lookups.calls()).isEqualTo(1);
        assertThat(redis.hasKey(l2Key("lookups", key))).isTrue();
    }

    private Callable<String> counting(String value) {
        return () -> {
            loads.incrementAndGet();
            return value;
        };
    }

    private Cache cacheNamed(String name) {
        return Objects.requireNonNull(caches.getCache(name));
    }

    /** A second instance of the application, as far as Valkey can tell. */
    private TwoLevelCacheManager otherProcess() {
        return new TwoLevelCacheManager(properties, connectionFactory, meters);
    }

    private double gets(String level, String result) {
        return meters.get("oks.cache.gets")
                .tags("cache", NAME, "level", level, "result", result)
                .counter()
                .count();
    }

    private static String l2Key(String cache, String key) {
        return "oks:cache:" + cache + "::" + key;
    }

    @SuppressWarnings("unchecked")
    private static com.github.benmanes.caffeine.cache.Cache<String, Object> l1(Cache cache) {
        return (com.github.benmanes.caffeine.cache.Cache<String, Object>) cache.getNativeCache();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class LookupConfiguration {

        @Bean
        Lookups lookups() {
            return new Lookups();
        }
    }

    record Query(String q, String sort) {}

    static class Lookups {

        private final AtomicInteger calls = new AtomicInteger();

        @Cacheable(cacheNames = "lookups", key = "#id", sync = true)
        public String find(String id) {
            calls.incrementAndGet();
            return "item " + id;
        }

        /** Each computation gives a result of its own, so that a shared entry shows. */
        @Cacheable(cacheNames = "searches", sync = true)
        public String search(String query, @Nullable String category) {
            return "result " + calls.incrementAndGet();
        }

        @CacheEvict(cacheNames = "searches", key = "{#query, #category}")
        public void forget(String query, String category) {}

        @Cacheable(cacheNames = "queries", sync = true)
        public String findBy(Query query) {
            return "result " + calls.incrementAndGet();
        }

        public int calls() {
            return calls.get();
        }
    }
}
