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
 * Counts sign-in attempts in two counters: one per address and place (the client's IP address), one per address. Both
 * start with the first attempt and end together with their window; neither is extended by later attempts.
 * <p>
 * An attempt is checked against the limits and counted in one script, so that attempts that arrive together cannot all
 * pass a limit that none of them has been counted against yet. A right password gives its count back
 * ({@link #recordSuccess}); everything else stays counted, and so does an attempt whose outcome is lost, such as one cut
 * short by a failing server: the error is on the safe side.
 * <p>
 * Keys hold a SHA-256 of the address, not the address. Setting the expiry is in the script as well: a
 * process that died between increasing a counter and setting its expiry would otherwise leave an address blocked for
 * ever. A counter found without an expiry gets one.
 */
@Component
class ValkeyLoginAttemptGuard implements LoginAttemptGuard {

    private static final String PREFIX = "oks:login:fail:";

    /**
     * KEYS: pair, address. ARGV: threshold of the pair, threshold of the address, window in milliseconds. Refuses with
     * the milliseconds left of the longest wait of the counters that reached their threshold; otherwise counts the
     * attempt in both and gives 0.
     */
    private static final RedisScript<Long> ADMIT = RedisScript.of("""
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
            if longest > 0 then
              return longest
            end
            for i = 1, 2 do
              local n = redis.call('INCR', KEYS[i])
              if n == 1 or redis.call('PTTL', KEYS[i]) == -1 then
                redis.call('PEXPIRE', KEYS[i], ARGV[3])
              end
            end
            return 0
            """, Long.class);

    /**
     * KEYS: pair, address. Forgets the pair, and takes one off the address when there is something to take: a counter
     * that is not there is not made.
     */
    private static final RedisScript<Long> SUCCEED = RedisScript.of("""
            redis.call('DEL', KEYS[1])
            local n = tonumber(redis.call('GET', KEYS[2]))
            if n ~= nil and n > 0 then
              redis.call('DECR', KEYS[2])
            end
            return 1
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
    public Optional<Duration> admit(Email email, String ip) {
        Long milliseconds = run(() -> redis.execute(
                ADMIT,
                List.of(pairKey(email, ip), emailKey(email)),
                Integer.toString(settings.pairThreshold()),
                Integer.toString(settings.emailThreshold()),
                Long.toString(settings.window().toMillis())));
        return milliseconds == null || milliseconds <= 0
                ? Optional.empty()
                : Optional.of(Duration.ofMillis(milliseconds));
    }

    @Override
    public void recordSuccess(Email email, String ip) {
        run(() -> redis.execute(SUCCEED, List.of(pairKey(email, ip), emailKey(email))));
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
