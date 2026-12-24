package vn.oks.identity.adapter.out.valkey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import vn.oks.identity.IdentityProperties;
import vn.oks.identity.IdentityProperties.Login;
import vn.oks.identity.application.port.out.LoginGuardUnavailableException;
import vn.oks.identity.domain.Email;
import vn.oks.testsupport.TestContainers;

class ValkeyLoginAttemptGuardTests {

    private static final String IP = "203.0.113.7";
    /** What production uses (owner decision of 2026-12-22): 10 failures of one address, from anywhere, in 30 minutes. */
    private static final Duration WINDOW = Duration.ofMinutes(30);

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;

    /** A new address for every test: the Valkey is shared with every other test of the run. */
    private final Email email = Email.of("user-" + UUID.randomUUID() + "@oks.vn");

    private final ValkeyLoginAttemptGuard guard = guardWith(5, 10, WINDOW);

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
    void blocksPairAfterFiveAttempts() {
        attempts(4, IP);
        assertThat(guard.admit(email, IP)).isEmpty();

        Duration blocked = guard.admit(email, IP).orElseThrow();

        assertThat(blocked).isPositive().isLessThanOrEqualTo(WINDOW);
        // The window began with the first attempt a moment ago.
        assertThat(blocked).isGreaterThan(WINDOW.minusSeconds(30));
    }

    /** A refused attempt is not counted: repeating it must not keep the block going. */
    @Test
    void refusedAttemptsAreNotCounted() {
        attempts(5, IP);
        redis.expire(ValkeyLoginAttemptGuard.pairKey(email, IP), Duration.ofSeconds(100));

        for (int i = 0; i < 10; i++) {
            assertThat(guard.admit(email, IP)).isPresent();
        }

        assertThat(redis.opsForValue().get(ValkeyLoginAttemptGuard.pairKey(email, IP)))
                .isEqualTo("5");
        assertThat(redis.opsForValue().get(ValkeyLoginAttemptGuard.emailKey(email)))
                .isEqualTo("5");
        assertThat(redis.getExpire(ValkeyLoginAttemptGuard.pairKey(email, IP))).isLessThanOrEqualTo(100);
    }

    @Test
    void otherIpIsNotBlockedByPairCounter() {
        attempts(5, IP);

        assertThat(guard.admit(email, "198.51.100.9")).isEmpty();
    }

    @Test
    void otherEmailIsNotBlockedByTheCountersOfThisOne() {
        attempts(5, IP);

        assertThat(guard.admit(Email.of("other-" + UUID.randomUUID() + "@oks.vn"), IP))
                .isEmpty();
    }

    /** The ninth failure of an address from anywhere does not lock it; the tenth does. */
    @Test
    void blocksEmailAfterTenAttemptsAcrossIps() {
        for (int i = 1; i <= 9; i++) {
            assertThat(guard.admit(email, "198.51.100." + i)).isEmpty();
        }
        // Nine are counted: the tenth is still let in, and is the one that reaches the limit.
        assertThat(guard.admit(email, "198.51.100.10")).isEmpty();

        // An address that never tried is turned away too: the account is what is being guessed at.
        assertThat(guard.admit(email, "192.0.2.1")).isPresent();
    }

    /** The same settings as production, read the way the application reads them: nothing is set, the defaults count. */
    @Test
    void theDefaultSettingsLockAnAddressAtTheTenthFailureAndKeepTheCountForThirtyMinutes() {
        Login defaults = new Binder(new MapConfigurationPropertySource(java.util.Map.of()))
                .bindOrCreate("oks.identity", IdentityProperties.class)
                .login();
        ValkeyLoginAttemptGuard real = new ValkeyLoginAttemptGuard(redis, defaults);
        for (int i = 1; i <= 9; i++) {
            assertThat(real.admit(email, "198.51.100." + i)).isEmpty();
        }
        // The count of an address began with its first failure and lasts 30 minutes from then.
        long left = Objects.requireNonNull(redis.getExpire(ValkeyLoginAttemptGuard.emailKey(email)));
        assertThat(left)
                .isBetween(
                        Duration.ofMinutes(30).toSeconds() - 30,
                        Duration.ofMinutes(30).toSeconds());

        assertThat(real.admit(email, "198.51.100.10")).isEmpty();
        Duration refused = real.admit(email, "192.0.2.1").orElseThrow();

        // A later failure does not push the end of the count further out.
        assertThat(refused).isLessThanOrEqualTo(Duration.ofMinutes(30)).isGreaterThan(Duration.ofMinutes(29));
        assertThat(redis.getExpire(ValkeyLoginAttemptGuard.emailKey(email))).isLessThanOrEqualTo(left);
    }

    /** The count of an address is gone 30 minutes after its first failure: the time is shortened to see it end. */
    @Test
    void whenTheThirtyMinutesAreOverTheAddressIsLetInAgain() {
        for (int i = 1; i <= 10; i++) {
            assertThat(guard.admit(email, "198.51.100." + i)).isEmpty();
        }
        assertThat(guard.admit(email, "192.0.2.1")).isPresent();

        // What is left of the 30 minutes of the counter of the address, and of the pair, runs out.
        redis.expire(ValkeyLoginAttemptGuard.emailKey(email), Duration.ofSeconds(1));
        await().atMost(Duration.ofSeconds(5))
                .until(() -> guard.admit(email, "192.0.2.1").isEmpty());
    }

    @Test
    void successClearsPairCounter() {
        attempts(4, IP);
        // The fifth attempt is the one that is right.
        assertThat(guard.admit(email, IP)).isEmpty();

        guard.recordSuccess(email, IP);

        // Five in a row are allowed again, and the sixth is not.
        attempts(5, IP);
        assertThat(guard.admit(email, IP)).isPresent();
    }

    /**
     * A success from one place does not lift what many places together have counted against the address, but it gives
     * back the place it took itself: it is not a failure.
     */
    @Test
    void successDoesNotClearTheCounterOfTheAddressButGivesBackItsOwnAttempt() {
        for (int i = 1; i <= 9; i++) {
            assertThat(guard.admit(email, "198.51.100." + i)).isEmpty();
        }
        // One more, which is right: 10 taken, then one given back.
        assertThat(guard.admit(email, "198.51.100.10")).isEmpty();
        guard.recordSuccess(email, "198.51.100.10");
        assertThat(redis.opsForValue().get(ValkeyLoginAttemptGuard.emailKey(email)))
                .isEqualTo("9");

        // The 9 failures are still held against the address: one more failure reaches the limit.
        assertThat(guard.admit(email, "198.51.100.11")).isEmpty();
        assertThat(guard.admit(email, "192.0.2.1")).isPresent();
    }

    /** A count given back that nobody took would put the address below nothing, and so give it a free attempt. */
    @Test
    void aSuccessNeverTakesTheCounterOfTheAddressBelowZero() {
        assertThat(guard.admit(email, IP)).isEmpty();
        guard.recordSuccess(email, IP);
        assertThat(redis.opsForValue().get(ValkeyLoginAttemptGuard.emailKey(email)))
                .isEqualTo("0");

        guard.recordSuccess(email, IP);

        assertThat(redis.opsForValue().get(ValkeyLoginAttemptGuard.emailKey(email)))
                .isEqualTo("0");
    }

    @Test
    void successOfAnAddressThatWasNeverCountedCreatesNothing() {
        guard.recordSuccess(email, IP);

        assertThat(redis.hasKey(ValkeyLoginAttemptGuard.pairKey(email, IP))).isFalse();
        assertThat(redis.hasKey(ValkeyLoginAttemptGuard.emailKey(email))).isFalse();
    }

    @Test
    void keysDoNotContainRawEmail() {
        attempts(2, IP);
        guard.recordSuccess(email, IP);

        Set<String> keys = redis.keys("oks:login:fail:*");

        assertThat(keys).isNotEmpty().allSatisfy(key -> assertThat(key).doesNotContain("@"));
        assertThat(keys).noneMatch(key -> key.contains(email.localPart()));
        assertThat(ValkeyLoginAttemptGuard.pairKey(email, IP))
                .startsWith("oks:login:fail:pair:")
                .endsWith(":" + IP);
        assertThat(ValkeyLoginAttemptGuard.emailKey(email)).startsWith("oks:login:fail:email:");
    }

    /** Under other keys the instances of two versions would count apart during a deployment. */
    @Test
    void theKeysOfAnAddressStayTheSame() {
        String hash = "8b6e3cf68047faadb476a1a789404587d0efa0fa4d2cc4c63546732f7d06e116";

        assertThat(ValkeyLoginAttemptGuard.pairKey(Email.of("boss@oks.vn"), "192.0.2.1"))
                .isEqualTo("oks:login:fail:pair:" + hash + ":192.0.2.1");
        assertThat(ValkeyLoginAttemptGuard.emailKey(Email.of("boss@oks.vn"))).isEqualTo("oks:login:fail:email:" + hash);
    }

    @Test
    void everyCounterExpires() {
        attempts(2, IP);

        for (String key :
                List.of(ValkeyLoginAttemptGuard.pairKey(email, IP), ValkeyLoginAttemptGuard.emailKey(email))) {
            assertThat(redis.getExpire(key)).isPositive().isLessThanOrEqualTo(WINDOW.toSeconds());
        }
    }

    /** If the process died between counting and setting the expiry, the address would stay blocked for ever. */
    @Test
    void aCounterThatLostItsExpiryGetsOneAgainWhenItBlocks() {
        redis.opsForValue().set(ValkeyLoginAttemptGuard.pairKey(email, IP), "5");

        Optional<Duration> blocked = guard.admit(email, IP);

        assertThat(blocked).hasValue(WINDOW);
        assertThat(redis.getExpire(ValkeyLoginAttemptGuard.pairKey(email, IP))).isPositive();
    }

    @Test
    void aCounterThatLostItsExpiryGetsOneAgainWhenItCounts() {
        redis.opsForValue().set(ValkeyLoginAttemptGuard.pairKey(email, IP), "2");
        redis.opsForValue().set(ValkeyLoginAttemptGuard.emailKey(email), "1");

        assertThat(guard.admit(email, IP)).isEmpty();

        assertThat(redis.getExpire(ValkeyLoginAttemptGuard.pairKey(email, IP))).isPositive();
        assertThat(redis.getExpire(ValkeyLoginAttemptGuard.emailKey(email))).isPositive();
    }

    @Test
    void theWindowEnds() {
        ValkeyLoginAttemptGuard shortWindow = guardWith(2, 10, Duration.ofSeconds(1));
        assertThat(shortWindow.admit(email, IP)).isEmpty();
        assertThat(shortWindow.admit(email, IP)).isEmpty();
        assertThat(shortWindow.admit(email, IP)).isPresent();

        await().atMost(Duration.ofSeconds(5))
                .until(() -> shortWindow.admit(email, IP).isEmpty());
    }

    @Test
    void reportsTheLongerWaitOfTheTwoCounters() {
        assertThat(guardWith(1, 1, WINDOW).admit(email, IP)).isEmpty();
        redis.expire(ValkeyLoginAttemptGuard.pairKey(email, IP), Duration.ofSeconds(100));
        redis.expire(ValkeyLoginAttemptGuard.emailKey(email), Duration.ofSeconds(500));

        assertThat(guardWith(1, 1, WINDOW).admit(email, IP).orElseThrow())
                .isBetween(Duration.ofSeconds(498), Duration.ofSeconds(500));

        redis.expire(ValkeyLoginAttemptGuard.pairKey(email, IP), Duration.ofSeconds(700));
        assertThat(guardWith(1, 1, WINDOW).admit(email, IP).orElseThrow())
                .isBetween(Duration.ofSeconds(698), Duration.ofSeconds(700));
    }

    @Test
    void parallelAttemptsAreAllCounted() throws Exception {
        ValkeyLoginAttemptGuard roomy = guardWith(100, 1000, WINDOW);

        List<Optional<Duration>> answers = inParallel(100, i -> roomy.admit(email, IP));

        assertThat(answers).allSatisfy(answer -> assertThat(answer).isEmpty());
        assertThat(roomy.admit(email, IP)).isPresent();
    }

    /**
     * The check and the count are one step: attempts that arrive together cannot all pass a limit that is looked at
     * before any of them is counted. Whatever passed would be a password checked that the limit says is not to be.
     */
    @Test
    void attemptsThatArriveTogetherNeverPassTheLimitOfThePair() throws Exception {
        List<Optional<Duration>> answers = inParallel(80, i -> guard.admit(email, IP));

        assertThat(answers.stream().filter(Optional::isEmpty).count()).isEqualTo(5);
        assertThat(answers.stream().filter(Optional::isPresent).count()).isEqualTo(75);
    }

    @Test
    void attemptsThatArriveTogetherNeverPassTheLimitOfTheAddress() throws Exception {
        // One attempt from each of 60 places: no pair is anywhere near its limit, the address is.
        List<Optional<Duration>> answers = inParallel(60, i -> guard.admit(email, "198.51.100." + i));

        assertThat(answers.stream().filter(Optional::isEmpty).count()).isEqualTo(10);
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
            ValkeyLoginAttemptGuard unreachable = new ValkeyLoginAttemptGuard(template, new Login(5, 10, WINDOW));

            assertThatThrownBy(() -> unreachable.admit(email, IP)).isInstanceOf(LoginGuardUnavailableException.class);
            assertThatThrownBy(() -> unreachable.recordSuccess(email, IP))
                    .isInstanceOf(LoginGuardUnavailableException.class);
        } finally {
            dead.destroy();
        }
    }

    /** Attempts that are all let through, as are the first ones of any address. */
    private void attempts(int count, String ip) {
        for (int i = 0; i < count; i++) {
            assertThat(guard.admit(email, ip)).as("attempt %d", i + 1).isEmpty();
        }
    }

    /** All released at the same moment, which is how a burst of guesses arrives. */
    private static <T> List<T> inParallel(int count, IntFunction<T> work) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> all = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int number = i;
                all.add(pool.submit(() -> {
                    start.await();
                    return work.apply(number);
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> one : all) {
                results.add(one.get());
            }
            return results;
        }
    }

    private static ValkeyLoginAttemptGuard guardWith(int pair, int emailThreshold, Duration window) {
        return new ValkeyLoginAttemptGuard(redis, new Login(pair, emailThreshold, window));
    }
}
