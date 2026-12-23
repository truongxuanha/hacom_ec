package vn.oks.identity.adapter.out.security;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.domain.PasswordPolicy;

/**
 * Argon2id with OWASP's minimum parameters: 19 MiB, two iterations, one lane. A hash carries its algorithm and parameters
 * ({@code {argon2}$argon2id$v=19$m=19456,t=2,p=1$...}), so they can be raised later and stored passwords still match.
 */
@Component
class Argon2PasswordHasher implements PasswordHasher {

    private static final String ID = "argon2";
    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;
    private static final int LANES = 1;
    private static final int MEMORY_KIB = 19 * 1024;
    private static final int ITERATIONS = 2;

    private static final Logger LOGGER = LoggerFactory.getLogger(Argon2PasswordHasher.class);

    private final PasswordEncoder encoder;

    /**
     * Each hash needs 19 MiB, and requests run on virtual threads, of which a burst has thousands: without a bound the
     * heap would be what limits the number of hashes at once, and it would run out. The others wait their turn.
     */
    private final Semaphore places;

    /** Of a password nobody has, made once: checking against it costs what checking a real one does. */
    private final String unknownUserHash;

    Argon2PasswordHasher() {
        this(
                new DelegatingPasswordEncoder(
                        ID,
                        Map.of(ID, new Argon2PasswordEncoder(SALT_BYTES, HASH_BYTES, LANES, MEMORY_KIB, ITERATIONS))),
                Runtime.getRuntime().availableProcessors());
    }

    Argon2PasswordHasher(PasswordEncoder encoder, int concurrency) {
        this.encoder = encoder;
        // Fair, so that no one waits for ever while others keep arriving.
        this.places = new Semaphore(concurrency, true);
        this.unknownUserHash = encode(UUID.randomUUID().toString());
    }

    @Override
    public String hash(String raw) {
        return encode(PasswordPolicy.normalize(raw));
    }

    @Override
    public boolean matches(String raw, String hash) {
        return check(PasswordPolicy.normalize(raw), hash);
    }

    @Override
    public void burnTimeForUnknownUser(String raw) {
        check(PasswordPolicy.normalize(raw), unknownUserHash);
    }

    /** A hash damaged in storage is a password that does not match, not a failure of the sign-in. */
    private boolean check(String composed, String hash) {
        places.acquireUninterruptibly();
        try {
            return encoder.matches(composed, hash);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("A stored password hash cannot be read, so no password matches it: {}", e.getMessage());
            return false;
        } finally {
            places.release();
        }
    }

    private String encode(String composed) {
        places.acquireUninterruptibly();
        try {
            return Objects.requireNonNull(encoder.encode(composed));
        } finally {
            places.release();
        }
    }
}
