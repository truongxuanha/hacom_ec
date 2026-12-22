package vn.oks.identity.adapter.out.valkey;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import vn.oks.identity.IdentityProperties;
import vn.oks.identity.application.port.out.LoginAttemptGuard;
import vn.oks.identity.application.port.out.LoginGuardUnavailableException;
import vn.oks.identity.domain.Email;

/**
 * Counts failed sign-ins in two counters: one per address and place (the client's IP address), one per address. Both
 * start with the first failure and end together with their window; neither is extended by later failures.
 * <p>
 * Keys hold a SHA-256 of the address, not the address. Counting and reading are scripts, so that increasing a counter
 * and giving it an expiry happen together: a process that died between the two would otherwise leave an address blocked
 * for ever. A counter found without an expiry gets one.
 * <p>
 * The count is taken after a password has been checked, so attempts that are already being checked when the limit is
 * reached still go through: the number of failures can pass the limit by the number of sign-ins in flight at that moment.
 */
@Component
class ValkeyLoginAttemptGuard implements LoginAttemptGuard {

    private static final String PREFIX = "oks:login:fail:";

    /** KEYS: pair, address. ARGV: window in milliseconds. */
    private static final RedisScript<Long> COUNT = RedisScript.of("""
            for i = 1, 2 do
              local n = redis.call('INCR', KEYS[i])
              if n == 1 or redis.call('PTTL', KEYS[i]) == -1 then
                redis.call('PEXPIRE', KEYS[i], ARGV[1])
              end
            end
            return 1
            """, Long.class);

    /**
     * KEYS: pair, address. ARGV: threshold of the pair, threshold of the address, window in milliseconds. Gives the
     * milliseconds left of the longest wait of the counters that reached their threshold, 0 if none did.
     */
    private static final RedisScript<Long> WAIT = RedisScript.of("""
            local longest = 0
            for i = 1, 2 do
              local n = tonumber(redis.call('GET', KEYS[i]))
              if n ~= nil and n >= tonumber(ARGV[i]) then
                local ttl = redis.call('PTTL', KEYS[i])
                if ttl == -1 then
                  redis.call('PEXPIRE', KEYS[i], ARGV[3])
                  ttl = tonumber(ARGV[3])
                end
                if ttl > longest then
                  longest = ttl
                end
              end
            end
            return longest
            """, Long.class);

    private final StringRedisTemplate redis;
    private final IdentityProperties.Login settings;

    @Autowired
    ValkeyLoginAttemptGuard(StringRedisTemplate redis, IdentityProperties properties) {
        this(redis, properties.login());
    }

    ValkeyLoginAttemptGuard(StringRedisTemplate redis, IdentityProperties.Login settings) {
        this.redis = redis;
        this.settings = settings;
    }

    @Override
    public Optional<Duration> blockedFor(Email email, String ip) {
        Long milliseconds = run(() -> redis.execute(
                WAIT,
                List.of(pairKey(email, ip), emailKey(email)),
                Integer.toString(settings.pairThreshold()),
                Integer.toString(settings.emailThreshold()),
                Long.toString(settings.window().toMillis())));
        return milliseconds == null || milliseconds <= 0
                ? Optional.empty()
                : Optional.of(Duration.ofMillis(milliseconds));
    }

    @Override
    public void recordFailure(Email email, String ip) {
        run(() -> redis.execute(
                COUNT,
                List.of(pairKey(email, ip), emailKey(email)),
                Long.toString(settings.window().toMillis())));
    }

    @Override
    public void recordSuccess(Email email, String ip) {
        run(() -> redis.delete(pairKey(email, ip)));
    }

    static String pairKey(Email email, String ip) {
        return PREFIX + "pair:" + sha256(email) + ":" + ip;
    }

    static String emailKey(Email email) {
        return PREFIX + "email:" + sha256(email);
    }

    private static String sha256(Email email) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256").digest(email.value().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }

    private static <T> T run(java.util.function.Supplier<T> command) {
        try {
            return command.get();
        } catch (DataAccessException e) {
            throw new LoginGuardUnavailableException(e);
        }
    }
}
