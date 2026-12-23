package vn.oks.platform.security;

import java.time.Duration;
import java.util.Properties;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Starts the listener container of Spring Session's indexed repository, which hears Valkey say that a session has
 * expired and so keeps the index of the sessions of a user (what ends them all) free of ones that are gone, without
 * letting the start of the application depend on Valkey.
 * <p>
 * The container subscribes when the context starts and a failed subscription fails the start, so an instance that is
 * started while Valkey is down (after an out-of-memory exit, a deploy, a host that comes up in another order) would not
 * come up at all, and with it the public pages that need no Valkey. Here the subscription is made from a thread of its
 * own, tried again until Valkey answers; once made, the container restores it by itself after a lost connection.
 * {@link SessionExpiryListenerConfiguration} keeps the container from starting on its own.
 * <p>
 * The server has to be set to send the events ({@code notify-keyspace-events Egx}): the application does not do it, as
 * it does not connect to Valkey at startup. Once the subscription is made, what the server is set to is read and a
 * setting that does not do is logged.
 */
final class SessionExpiryListenerStarter implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SessionExpiryListenerStarter.class);

    private static final Duration RETRY_EVERY = Duration.ofSeconds(5);
    private static final String SETTING = "notify-keyspace-events";

    private final ObjectProvider<RedisMessageListenerContainer> container;
    private final ObjectProvider<StringRedisTemplate> redis;

    private volatile @Nullable Thread worker;
    private volatile boolean running;

    SessionExpiryListenerStarter(
            ObjectProvider<RedisMessageListenerContainer> container, ObjectProvider<StringRedisTemplate> redis) {
        this.container = container;
        this.redis = redis;
    }

    @Override
    public synchronized void start() {
        running = true;
        RedisMessageListenerContainer sessions = container.getIfAvailable();
        // The plain repository (the image build's training run) has no container, and nothing to start.
        if (sessions != null && worker == null) {
            worker = Thread.ofVirtual().name("oks-session-listener").start(() -> run(sessions));
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        Thread subscribing = worker;
        if (subscribing == null) {
            return;
        }
        subscribing.interrupt();
        try {
            subscribing.join(Duration.ofSeconds(5));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        worker = null;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void run(RedisMessageListenerContainer sessions) {
        boolean told = false;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    sessions.start();
                    log.info("Subscribed to the expiry of sessions in Valkey");
                    checkTheServerSendsTheEvents();
                    return;
                } catch (RuntimeException e) {
                    if (!told) {
                        log.warn(
                                "Valkey cannot be reached: the application starts without it, and will hear about expired"
                                        + " sessions as soon as it answers (trying again every {} seconds). Signing in"
                                        + " and everything else that needs it answers 503 meanwhile. Cause: {}",
                                RETRY_EVERY.toSeconds(),
                                e.getMessage());
                        told = true;
                    } else {
                        log.debug("Valkey still cannot be reached", e);
                    }
                    // Starting again is allowed after a stop only: a start that failed has not been undone.
                    stopQuietly(sessions);
                    Thread.sleep(RETRY_EVERY);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void checkTheServerSendsTheEvents() {
        StringRedisTemplate template = redis.getIfAvailable();
        if (template == null) {
            return;
        }
        String flags = flagsOfTheServer(template);
        if (flags == null) {
            log.info(
                    "Could not read {} from Valkey (the account may not run CONFIG). It has to be Egx for the index of the"
                            + " sessions of a user to be cleaned of expired ones (runbook, section 5)",
                    SETTING);
        } else if (!sendsWhatSessionsNeed(flags)) {
            log.warn(
                    "Valkey has {} '{}': it does not send the events of expired sessions, so their entries in the index"
                            + " of the sessions of a user stay until the user is signed out of all of them. Set it to Egx on the"
                            + " server (runbook, section 5)",
                    SETTING,
                    flags);
        }
    }

    /** What the server has for the setting, or null when it cannot be read (no right to run CONFIG, or no answer). */
    static @Nullable String flagsOfTheServer(StringRedisTemplate template) {
        try {
            Properties config = template.execute((RedisCallback<Properties>)
                    connection -> connection.serverCommands().getConfig(SETTING));
            return config == null ? null : config.getProperty(SETTING, "");
        } catch (RuntimeException e) {
            log.debug("Reading {} from Valkey failed", SETTING, e);
            return null;
        }
    }

    /**
     * Spring Session asks for the events of keys by name ({@code E}) of a deletion ({@code g}) and of an expiry
     * ({@code x}); {@code A} stands for all of the kinds.
     */
    static boolean sendsWhatSessionsNeed(String flags) {
        boolean all = flags.contains("A");
        return flags.contains("E") && (all || flags.contains("g")) && (all || flags.contains("x"));
    }

    private static void stopQuietly(RedisMessageListenerContainer sessions) {
        try {
            sessions.stop();
        } catch (RuntimeException e) {
            log.debug("Stopping the session listener after a failed start failed", e);
        }
    }
}
