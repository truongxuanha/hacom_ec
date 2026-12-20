package vn.oks.platform.cache;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.cache.Cache;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Valkey refuses the writes of an eviction. Refusing through its access rules is exact and repeatable: a server that is
 * only paused would run the command after all once it wakes up.
 */
class CacheOutageTests {

    /** Of its own: the access rules of the shared server must not change. */
    private static final GenericContainer<?> VALKEY =
            new GenericContainer<>(DockerImageName.parse("valkey/valkey:9.2-alpine")).withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final String key = UUID.randomUUID().toString();
    private TwoLevelCacheManager manager;
    private Cache cache;

    @BeforeAll
    static void start() {
        VALKEY.start();
        connectionFactory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(VALKEY.getHost(), VALKEY.getMappedPort(6379)));
        connectionFactory.afterPropertiesSet();
        connectionFactory.start();
        redis = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void stop() {
        connectionFactory.destroy();
        VALKEY.stop();
    }

    @BeforeEach
    @SuppressWarnings("NullAway.Init")
    void createCache() {
        manager = new TwoLevelCacheManager(new CacheProperties(Map.of()), connectionFactory, meters);
        cache = Objects.requireNonNull(manager.getCache("outage"));
    }

    @AfterEach
    void allowScripts() throws IOException, InterruptedException {
        rules("+@all");
    }

    @Test
    void anEvictionValkeyDidNotTakeIsReplayedLater() throws Exception {
        cache.get(key, () -> "old");
        rules("-eval", "-evalsha");
        cache.evict(key);
        rules("+@all");
        // Past the pause: Valkey answers again, but has not been told yet.
        Thread.sleep(ValkeyCacheStore.PAUSE_AFTER_FAILURE.plusMillis(200));

        assertThat(redis.hasKey("oks:cache:outage::" + key)).isTrue();
        // What is still there is known to be out of date.
        assertThat(cache.get(key, () -> "new")).isEqualTo("new");

        manager.replayPendingEvictions();

        assertThat(redis.hasKey("oks:cache:outage::" + key)).isFalse();
    }

    /** No listener here, as in a process whose subscription is down: the refused write alone must empty L1. */
    @Test
    void anOvertakenLoadIsNotKeptEvenByAProcessThatMissesTheMessage() {
        Cache elsewhere =
                new TwoLevelCacheManager(new CacheProperties(Map.of()), connectionFactory, meters).getCache("outage");
        Objects.requireNonNull(elsewhere);

        cache.get(key, () -> {
            elsewhere.evict(key);
            return "stale";
        });

        assertThat(cache.get(key, () -> "fresh")).isEqualTo("fresh");
    }

    /** With noeviction, a full Valkey refuses writes; the deletion of an entry must get through all the same. */
    @Test
    void aFullValkeyStillTakesAnEviction() throws Exception {
        cache.get(key, () -> "old");
        configure("maxmemory", "1");
        try {
            cache.evict(key);

            assertThat(redis.hasKey("oks:cache:outage::" + key)).isFalse();
        } finally {
            configure("maxmemory", "0");
        }
    }

    @Test
    void theListenerSendsWhatValkeyDidNotTakeOnItsOwn() throws Exception {
        leaveAnEvictionUnsent();
        CacheInvalidationListener listener = new CacheInvalidationListener(connectionFactory, manager);

        listener.start();
        try {
            await().atMost(10, SECONDS).until(() -> !redis.hasKey("oks:cache:outage::" + key));
        } finally {
            listener.stop();
        }
    }

    @Test
    void stoppingSendsWhatValkeyDidNotTake() throws Exception {
        CacheInvalidationListener listener = new CacheInvalidationListener(connectionFactory, manager);
        listener.start();
        await().atMost(10, SECONDS).until(listener::isSubscribed);
        leaveAnEvictionUnsent();

        listener.stop();

        assertThat(redis.hasKey("oks:cache:outage::" + key)).isFalse();
    }

    /** Requests still being finished evict too, and what Valkey does not take then has to be sent afterwards. */
    @Test
    void theListenerStopsAfterTheWebServerHasFinishedItsRequests() {
        assertThat(new CacheInvalidationListener(connectionFactory, manager).getPhase())
                .isLessThan(WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE);
    }

    private void leaveAnEvictionUnsent() throws IOException, InterruptedException {
        cache.get(key, () -> "old");
        rules("-eval", "-evalsha");
        cache.evict(key);
        rules("+@all");
    }

    @Test
    void afterAFailureValkeyIsLeftAloneForAWhile() throws Exception {
        rules("-eval", "-evalsha");
        cache.evict("first");
        double failures = failures();
        assertThat(failures).isEqualTo(1);

        cache.get("second", () -> "v");
        cache.evict("third");

        assertThat(failures()).isEqualTo(failures);
    }

    private double failures() {
        return meters.find("oks.cache.errors").counters().stream()
                .mapToDouble(Counter::count)
                .sum();
    }

    private static void configure(String name, String value) throws IOException, InterruptedException {
        assertThat(VALKEY.execInContainer("valkey-cli", "config", "set", name, value)
                        .getStdout())
                .contains("OK");
    }

    private static void rules(String... rules) throws IOException, InterruptedException {
        String[] command = new String[4 + rules.length];
        command[0] = "valkey-cli";
        command[1] = "acl";
        command[2] = "setuser";
        command[3] = "default";
        System.arraycopy(rules, 0, command, 4, rules.length);
        assertThat(VALKEY.execInContainer(command).getStdout()).contains("OK");
    }
}
