package vn.oks.platform.ratelimit;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * The token buckets in Valkey. The connection is made on first use, so the application starts without Valkey. Once made,
 * the client reconnects by itself; until then, one caller at a time tries, and after a failure nobody does for a moment,
 * so that an unreachable Valkey does not hold up every request for a connect timeout.
 */
final class RateLimitBuckets {

    private static final String KEY_PREFIX = "oks:rl:";
    private static final long PAUSE_AFTER_FAILURE_NANOS = Duration.ofSeconds(1).toNanos();

    private final Supplier<? extends ProxyManager<byte[]>> connect;
    private final ReentrantLock connecting = new ReentrantLock();
    private volatile @Nullable ProxyManager<byte[]> connected;

    /** Guarded by {@link #connecting}. */
    private long retryAt = System.nanoTime();

    RateLimitBuckets(Supplier<? extends ProxyManager<byte[]>> connect) {
        this.connect = connect;
    }

    /**
     * Takes one token from the bucket of this client in this group.
     *
     * @throws RuntimeException when Valkey cannot be asked
     */
    ConsumptionProbe tryConsume(RateLimitGroup group, String client) {
        byte[] key = (KEY_PREFIX + group.name() + ":" + client).getBytes(UTF_8);
        return proxyManager().builder().build(key, () -> configuration(group)).tryConsumeAndReturnRemaining(1);
    }

    private static BucketConfiguration configuration(RateLimitGroup group) {
        return BucketConfiguration.builder()
                .addLimit(limit -> limit.capacity(group.capacity()).refillGreedy(group.capacity(), group.period()))
                .build();
    }

    private ProxyManager<byte[]> proxyManager() {
        ProxyManager<byte[]> manager = connected;
        if (manager != null) {
            return manager;
        }
        connecting.lock();
        try {
            manager = connected;
            if (manager == null) {
                if (System.nanoTime() - retryAt < 0) {
                    throw new IllegalStateException("Valkey could not be reached a moment ago");
                }
                try {
                    manager = connect.get();
                } catch (RuntimeException e) {
                    retryAt = System.nanoTime() + PAUSE_AFTER_FAILURE_NANOS;
                    throw e;
                }
                connected = manager;
            }
            return manager;
        } finally {
            connecting.unlock();
        }
    }
}
