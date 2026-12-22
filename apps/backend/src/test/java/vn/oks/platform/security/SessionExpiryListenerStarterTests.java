package vn.oks.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Objects;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import vn.oks.testsupport.TestContainers;

class SessionExpiryListenerStarterTests {

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;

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

    /** The Valkey of the tests is set as a deployment has to set its own, so tests see what production sees. */
    @Test
    void theServerOfTheTestsSendsWhatSessionsNeed() {
        String flags = Objects.requireNonNull(SessionExpiryListenerStarter.flagsOfTheServer(redis));

        assertThat(SessionExpiryListenerStarter.sendsWhatSessionsNeed(flags)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Egx", "xgE", "gxE", "AE", "EA", "KEA", "Eglx$", "Egxe"})
    void settingsThatSendTheEventsAreEnough(String flags) {
        assertThat(SessionExpiryListenerStarter.sendsWhatSessionsNeed(flags)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Ex", "Eg", "gx", "KEx", "Kgx", "A", "K$"})
    void settingsThatLeaveOutAnEventOrTheNamesOfKeysAreNot(String flags) {
        assertThat(SessionExpiryListenerStarter.sendsWhatSessionsNeed(flags)).isFalse();
    }

    /** No answer, or none that may be had (an account that may not run CONFIG), is not a failure of the start. */
    @Test
    void aServerThatDoesNotAnswerHasNoSettingToRead() {
        LettuceConnectionFactory dead = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration("localhost", 1),
                LettuceClientConfiguration.builder()
                        .commandTimeout(Duration.ofMillis(500))
                        .build());
        dead.afterPropertiesSet();
        try {
            StringRedisTemplate template = new StringRedisTemplate(dead);
            template.afterPropertiesSet();

            assertThat(SessionExpiryListenerStarter.flagsOfTheServer(template)).isNull();
        } finally {
            dead.destroy();
        }
    }
}
