package vn.oks.identity.adapter.out.valkey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import vn.oks.identity.IdentityProperties.Login;
import vn.oks.identity.application.port.out.LoginGuardUnavailableException;
import vn.oks.identity.domain.Email;
import vn.oks.testsupport.TestContainers;

class ValkeyLoginAttemptGuardTests {

    private static final String IP = "203.0.113.7";
    private static final Duration WINDOW = Duration.ofMinutes(15);

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;

    /** A new address for every test: the Valkey is shared with every other test of the run. */
    private final Email email = Email.of("user-" + UUID.randomUUID() + "@oks.vn");

    private final ValkeyLoginAttemptGuard guard = guardWith(5, 20, WINDOW);

    @BeforeAll
    static void connect() {
        factory = new LettuceConnectionFactory(
                TestContainers.VALKEY.getHost(), TestContainers.VALKEY.getMappedPort(6379));
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
    }

    @AfterAll
    static void disconnect() {
        factory.destroy();
    }

    @Test
    void blocksPairAfterFiveFailures() {
        failures(4, IP);
        assertThat(guard.blockedFor(email, IP)).isEmpty();

        guard.recordFailure(email, IP);

        Duration blocked = guard.blockedFor(email, IP).orElseThrow();
        assertThat(blocked).isPositive().isLessThanOrEqualTo(WINDOW);
        // The window began with the first failure a moment ago.
        assertThat(blocked).isGreaterThan(WINDOW.minusSeconds(30));
    }

    @Test
    void otherIpIsNotBlockedByPairCounter() {
        failures(5, IP);

        assertThat(guard.blockedFor(email, "198.51.100.9")).isEmpty();
    }

    @Test
    void otherEmailIsNotBlockedByTheCountersOfThisOne() {
        failures(5, IP);

        assertThat(guard.blockedFor(Email.of("other-" + UUID.randomUUID() + "@oks.vn"), IP))
                .isEmpty();
    }

    @Test
    void blocksEmailAfterTwentyFailuresAcrossIps() {
        for (int i = 1; i <= 19; i++) {
            guard.recordFailure(email, "198.51.100." + i);
        }
        assertThat(guard.blockedFor(email, "192.0.2.1")).isEmpty();

        guard.recordFailure(email, "198.51.100.20");

        // An address that never tried is turned away too: the account is what is being guessed at.
        assertThat(guard.blockedFor(email, "192.0.2.1")).isPresent();
    }

    @Test
    void successClearsPairCounter() {
        failures(4, IP);

        guard.recordSuccess(email, IP);
        guard.recordFailure(email, IP);

        assertThat(guard.blockedFor(email, IP)).isEmpty();
        // Four failures in a row are allowed again.
        failures(3, IP);
        assertThat(guard.blockedFor(email, IP)).isEmpty();
    }

    /** A success from one place does not lift what many places together have counted against the address. */
    @Test
    void successDoesNotClearTheCounterOfTheAddress() {
        for (int i = 1; i <= 19; i++) {
            guard.recordFailure(email, "198.51.100." + i);
        }

        guard.recordSuccess(email, "198.51.100.1");
        guard.recordFailure(email, "198.51.100.20");

        assertThat(guard.blockedFor(email, "192.0.2.1")).isPresent();
    }

    @Test
    void keysDoNotContainRawEmail() {
        failures(2, IP);
        guard.recordSuccess(email, IP);

        Set<String> keys = redis.keys("oks:login:fail:*");

        assertThat(keys).isNotEmpty().allSatisfy(key -> assertThat(key).doesNotContain("@"));
        assertThat(keys).noneMatch(key -> key.contains(email.localPart()));
        assertThat(ValkeyLoginAttemptGuard.pairKey(email, IP))
                .startsWith("oks:login:fail:pair:")
                .endsWith(":" + IP);
        assertThat(ValkeyLoginAttemptGuard.emailKey(email)).startsWith("oks:login:fail:email:");
    }

    @Test
    void everyCounterExpires() {
        failures(2, IP);

        for (String key :
                List.of(ValkeyLoginAttemptGuard.pairKey(email, IP), ValkeyLoginAttemptGuard.emailKey(email))) {
            assertThat(redis.getExpire(key)).isPositive().isLessThanOrEqualTo(WINDOW.toSeconds());
        }
    }

    /** If the process died between counting and setting the expiry, the address would stay blocked for ever. */
    @Test
    void aCounterThatLostItsExpiryGetsOneAgain() {
        redis.opsForValue().set(ValkeyLoginAttemptGuard.pairKey(email, IP), "5");
        redis.opsForValue().set(ValkeyLoginAttemptGuard.emailKey(email), "1");

        Optional<Duration> blocked = guard.blockedFor(email, IP);

        assertThat(blocked).hasValue(WINDOW);
        assertThat(redis.getExpire(ValkeyLoginAttemptGuard.pairKey(email, IP))).isPositive();

        guard.recordFailure(email, IP);

        assertThat(redis.getExpire(ValkeyLoginAttemptGuard.emailKey(email))).isPositive();
    }

    @Test
    void theWindowEnds() {
        ValkeyLoginAttemptGuard shortWindow = guardWith(2, 20, Duration.ofSeconds(1));
        shortWindow.recordFailure(email, IP);
        shortWindow.recordFailure(email, IP);
        assertThat(shortWindow.blockedFor(email, IP)).isPresent();

        await().atMost(Duration.ofSeconds(5))
                .until(() -> shortWindow.blockedFor(email, IP).isEmpty());
    }

    @Test
    void reportsTheLongerWaitOfTheTwoCounters() {
        guardWith(1, 1, WINDOW).recordFailure(email, IP);
        redis.expire(ValkeyLoginAttemptGuard.pairKey(email, IP), Duration.ofSeconds(100));
        redis.expire(ValkeyLoginAttemptGuard.emailKey(email), Duration.ofSeconds(500));

        assertThat(guardWith(1, 1, WINDOW).blockedFor(email, IP).orElseThrow())
                .isBetween(Duration.ofSeconds(498), Duration.ofSeconds(500));

        redis.expire(ValkeyLoginAttemptGuard.pairKey(email, IP), Duration.ofSeconds(700));
        assertThat(guardWith(1, 1, WINDOW).blockedFor(email, IP).orElseThrow())
                .isBetween(Duration.ofSeconds(698), Duration.ofSeconds(700));
    }

    @Test
    void parallelFailuresAreAllCounted() throws Exception {
        ValkeyLoginAttemptGuard roomy = guardWith(100, 1000, WINDOW);

        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> all = new ArrayList<>();
            for (int i = 0; i < 99; i++) {
                all.add(pool.submit(() -> roomy.recordFailure(email, IP)));
            }
            for (Future<?> one : all) {
                one.get();
            }
        }
        assertThat(roomy.blockedFor(email, IP)).isEmpty();

        roomy.recordFailure(email, IP);
        assertThat(roomy.blockedFor(email, IP)).isPresent();
    }

    @Test
    void anUnreachableValkeyIsReportedNotSwallowed() {
        LettuceConnectionFactory dead = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration("localhost", 1),
                LettuceClientConfiguration.builder()
                        .commandTimeout(Duration.ofMillis(500))
                        .build());
        dead.afterPropertiesSet();
        try {
            StringRedisTemplate template = new StringRedisTemplate(dead);
            template.afterPropertiesSet();
            ValkeyLoginAttemptGuard unreachable = new ValkeyLoginAttemptGuard(template, new Login(5, 20, WINDOW));

            assertThatThrownBy(() -> unreachable.blockedFor(email, IP))
                    .isInstanceOf(LoginGuardUnavailableException.class);
            assertThatThrownBy(() -> unreachable.recordFailure(email, IP))
                    .isInstanceOf(LoginGuardUnavailableException.class);
            assertThatThrownBy(() -> unreachable.recordSuccess(email, IP))
                    .isInstanceOf(LoginGuardUnavailableException.class);
        } finally {
            dead.destroy();
        }
    }

    private void failures(int count, String ip) {
        for (int i = 0; i < count; i++) {
            guard.recordFailure(email, ip);
        }
    }

    private static ValkeyLoginAttemptGuard guardWith(int pair, int emailThreshold, Duration window) {
        return new ValkeyLoginAttemptGuard(redis, new Login(pair, emailThreshold, window));
    }
}
