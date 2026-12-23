package vn.oks.platform.cache;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import vn.oks.OksApplication;
import vn.oks.testsupport.TestContainers;
import vn.oks.testsupport.WithoutTestClasses;

/** Two whole applications on one PostgreSQL and one Valkey, like two api instances behind the load balancer. */
class CrossProcessInvalidationTests {

    private static final String NAME = "cross-process";

    private static ConfigurableApplicationContext first;
    private static ConfigurableApplicationContext second;

    private final String key = UUID.randomUUID().toString();

    @BeforeAll
    static void startBoth() {
        first = startApplication();
        second = startApplication();
        awaitSubscription(first);
        awaitSubscription(second);
    }

    @AfterAll
    static void stopBoth() {
        first.close();
        second.close();
    }

    @Test
    void evictInOneProcessClearsL1InTheOther() {
        Cache here = cacheOf(first);
        Cache there = cacheOf(second);
        here.get(key, () -> "v");
        there.get(key, () -> "v");
        assertThat(l1(there).asMap()).containsKey(key);

        here.evict(key);

        await().atMost(1, SECONDS)
                .untilAsserted(() -> assertThat(l1(there).asMap()).doesNotContainKey(key));
    }

    @Test
    void clearInOneProcessClearsL1InTheOther() {
        Cache there = cacheOf(second);
        there.get(key, () -> "v");

        cacheOf(first).clear();

        await().atMost(1, SECONDS)
                .untilAsserted(() -> assertThat(l1(there).asMap()).isEmpty());
    }

    @Test
    void putInOneProcessIsSeenByTheOther() {
        Cache here = cacheOf(first);
        Cache there = cacheOf(second);
        there.get(key, () -> "old");

        here.put(key, "new");

        await().atMost(1, SECONDS)
                .untilAsserted(() -> assertThat(there.get(key, () -> "old")).isEqualTo("new"));
    }

    /** A bulk import evicts thousands of entries: hearing about them must not cost a thread each. */
    @Test
    void aBurstOfInvalidationsStartsNoThreadEach() {
        Cache there = cacheOf(second);
        there.get(key, () -> "v");
        StringRedisTemplate redis = first.getBean(StringRedisTemplate.class);
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        long started = threads.getTotalStartedThreadCount();

        for (int message = 0; message < 500; message++) {
            redis.convertAndSend(CacheInvalidation.CHANNEL, "another|" + NAME + "|" + message);
        }
        redis.convertAndSend(CacheInvalidation.CHANNEL, "another|" + NAME + "|" + key);

        await().atMost(5, SECONDS)
                .untilAsserted(() -> assertThat(l1(there).asMap()).doesNotContainKey(key));
        assertThat(threads.getTotalStartedThreadCount() - started).isLessThan(100);
    }

    /** Messages published while the subscription was down are lost, so L1 cannot be trusted afterwards. */
    @Test
    void l1IsDroppedAfterTheSubscriptionWasLost() throws IOException, InterruptedException {
        Cache here = cacheOf(first);
        Cache there = cacheOf(second);
        there.get(key, () -> "v");

        assertThat(TestContainers.VALKEY
                        .execInContainer("valkey-cli", "client", "kill", "type", "pubsub")
                        .getExitCode())
                .isZero();

        await().atMost(10, SECONDS)
                .untilAsserted(() -> assertThat(l1(there).asMap()).doesNotContainKey(key));
        // And invalidations arrive again.
        await().atMost(10, SECONDS).untilAsserted(() -> {
            there.get(key, () -> "v");
            here.evict(key);
            await().atMost(1, SECONDS)
                    .untilAsserted(() -> assertThat(l1(there).asMap()).doesNotContainKey(key));
        });
    }

    private static ConfigurableApplicationContext startApplication() {
        List<String> args = List.of(
                "--spring.profiles.active=api",
                "--server.port=0",
                "--management.server.port=0",
                "--spring.datasource.url=" + TestContainers.POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=oks_app",
                "--spring.datasource.password=oks_app",
                "--spring.flyway.user=oks_migrator",
                "--spring.flyway.password=oks_migrator",
                "--oks.platform.flyway.mode=migrate",
                "--spring.data.redis.url=redis://%s:%d"
                        .formatted(TestContainers.VALKEY.getHost(), TestContainers.VALKEY.getMappedPort(6379)));
        return new SpringApplicationBuilder(OksApplication.class)
                .initializers(context ->
                        context.getBeanFactory().registerSingleton("withoutTestClasses", new WithoutTestClasses()))
                .run(args.toArray(String[]::new));
    }

    private static void awaitSubscription(ConfigurableApplicationContext context) {
        CacheInvalidationListener listener = context.getBean(CacheInvalidationListener.class);
        await().atMost(10, SECONDS).until(listener::isSubscribed);
    }

    private static Cache cacheOf(ConfigurableApplicationContext context) {
        return Objects.requireNonNull(context.getBean(CacheManager.class).getCache(NAME));
    }

    @SuppressWarnings("unchecked")
    private static com.github.benmanes.caffeine.cache.Cache<String, Object> l1(Cache cache) {
        return (com.github.benmanes.caffeine.cache.Cache<String, Object>) cache.getNativeCache();
    }
}
