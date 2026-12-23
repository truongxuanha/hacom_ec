package vn.oks.platform.cache;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.oks.TestcontainersConfiguration;

/**
 * No Valkey at all, from the start. Spring Session is left out: its indexed repository cannot start without Valkey, so
 * that what remains to start without it is the cache and its invalidation listener.
 */
// Naming the exclusions replaces the list of application.yml, so its two are repeated.
@SpringBootTest(
        properties = "spring.autoconfigure.exclude="
                + "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration,"
                + "org.springframework.modulith.events.config.EventPublicationAutoConfiguration,"
                + "org.springframework.boot.session.data.redis.autoconfigure.SessionDataRedisAutoConfiguration")
@ActiveProfiles("api")
// The listener would keep trying to reach the server.
@DirtiesContext
class CacheValkeyDownTests {

    @DynamicPropertySource
    static void noValkey(DynamicPropertyRegistry registry) {
        TestcontainersConfiguration.registerAllButValkey(registry);
        // Nothing listens on port 1.
        registry.add("spring.data.redis.url", () -> "redis://localhost:1");
    }

    @Autowired
    private CacheManager caches;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private CacheInvalidationListener listener;

    @Test
    void cacheServesWhenValkeyDown() {
        Cache cache = cacheNamed("served-without-valkey");
        AtomicInteger loads = new AtomicInteger();
        long started = System.nanoTime();

        for (int call = 0; call < 2; call++) {
            assertThat(cache.get("k", () -> "v" + loads.incrementAndGet())).isEqualTo("v1");
        }

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
        assertThat(meters.get("oks.cache.gets")
                        .tags("cache", "served-without-valkey", "level", "l1", "result", "hit")
                        .counter()
                        .count())
                .isEqualTo(1);
    }

    @Test
    void writesDoNotFailWhenValkeyDown() {
        Cache cache = cacheNamed("written-without-valkey");
        cache.get("k", () -> "old");

        cache.evict("k");
        assertThat(cache.get("k", () -> "new")).isEqualTo("new");
        cache.put("k", "put");
        assertThat(cache.get("k", String.class)).isEqualTo("put");
        cache.clear();
        assertThat(cache.get("k")).isNull();
    }

    @Test
    void theListenerKeepsTryingWithoutHavingHeldUpStartup() {
        assertThat(listener.isSubscribed()).isFalse();
    }

    private Cache cacheNamed(String name) {
        return Objects.requireNonNull(caches.getCache(name));
    }
}
