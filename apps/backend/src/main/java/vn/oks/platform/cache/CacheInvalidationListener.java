package vn.oks.platform.cache;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.SubscriptionListener;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Hears what other processes wrote and drops it from L1, and has the evictions Valkey did not take sent again.
 * <p>
 * The subscription is made on a thread of its own: it fails while Valkey is down, and neither startup nor the image
 * build's training run may depend on Valkey. Once made, the container and the client restore it by themselves.
 */
final class CacheInvalidationListener implements SmartLifecycle, MessageListener, SubscriptionListener {

    private static final Logger log = LoggerFactory.getLogger(CacheInvalidationListener.class);

    private static final Duration EVERY = Duration.ofSeconds(2);

    private final RedisConnectionFactory connectionFactory;
    private final TwoLevelCacheManager caches;

    private volatile @Nullable Thread worker;
    private volatile boolean subscribed;

    CacheInvalidationListener(RedisConnectionFactory connectionFactory, TwoLevelCacheManager caches) {
        this.connectionFactory = connectionFactory;
        this.caches = caches;
    }

    @Override
    public synchronized void start() {
        if (worker == null) {
            worker = Thread.ofVirtual().name("oks-cache-invalidation").start(this::run);
        }
    }

    @Override
    public synchronized void stop() {
        Thread running = worker;
        if (running == null) {
            return;
        }
        running.interrupt();
        try {
            running.join(Duration.ofSeconds(5));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        worker = null;
        subscribed = false;
        // What was evicted while the last requests were being finished, and not taken, has no other chance to be sent.
        caches.replayPendingEvictions();
        if (caches.pendingEvictions() > 0) {
            log.warn(
                    "{} cache evictions never reached Valkey; its entries live until their TTL",
                    caches.pendingEvictions());
        }
    }

    /** Stops after the web server has finished its requests, which evict too. */
    @Override
    public int getPhase() {
        return WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE - 1;
    }

    @Override
    public boolean isRunning() {
        return worker != null;
    }

    /** Whether the subscription has been made since the last start. */
    boolean isSubscribed() {
        return subscribed;
    }

    @Override
    public void onMessage(Message message, byte @Nullable [] pattern) {
        caches.receive(new String(message.getBody(), StandardCharsets.UTF_8));
    }

    /** Also after a lost connection was restored: what was published meanwhile is lost, so L1 is dropped. */
    @Override
    public void onChannelSubscribed(byte[] channel, long count) {
        caches.clearLocal();
        subscribed = true;
    }

    private void run() {
        RedisMessageListenerContainer container = null;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                if (container == null) {
                    container = subscribe();
                }
                caches.replayPendingEvictions();
                Thread.sleep(EVERY);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (container != null) {
                destroy(container);
            }
        }
    }

    /** Null when Valkey cannot be subscribed to now. */
    private @Nullable RedisMessageListenerContainer subscribe() {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        try {
            container.setConnectionFactory(connectionFactory);
            // Hearing a message is a removal from a map: done where it arrives, not on a new thread for each one.
            container.setTaskExecutor(Runnable::run);
            container.setSubscriptionExecutor(subscriptionExecutor());
            container.addMessageListener(this, ChannelTopic.of(CacheInvalidation.CHANNEL));
            container.afterPropertiesSet();
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.debug("Cannot subscribe to cache invalidations yet", e);
            destroy(container);
            return null;
        }
    }

    private static SimpleAsyncTaskExecutor subscriptionExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("oks-cache-subscription-");
        executor.setVirtualThreads(true);
        return executor;
    }

    private static void destroy(RedisMessageListenerContainer container) {
        // Cleared so that unsubscribing is not cut short; restored for the caller.
        boolean interrupted = Thread.interrupted();
        try {
            container.destroy();
        } catch (Exception e) {
            log.debug("Closing the cache invalidation subscription failed", e);
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
