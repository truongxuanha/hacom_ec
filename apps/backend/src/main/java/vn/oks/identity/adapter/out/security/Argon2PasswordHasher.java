package vn.oks.identity.adapter.out.security;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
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

    private final PasswordEncoder encoder = new DelegatingPasswordEncoder(
            ID, Map.of(ID, new Argon2PasswordEncoder(SALT_BYTES, HASH_BYTES, LANES, MEMORY_KIB, ITERATIONS)));

    /** Of a password nobody has, made once: checking against it costs what checking a real one does. */
    private final String unknownUserHash = encode(UUID.randomUUID().toString());

    @Override
    public String hash(String raw) {
        return encode(PasswordPolicy.normalize(raw));
    }

    @Override
    public boolean matches(String raw, String hash) {
        return encoder.matches(PasswordPolicy.normalize(raw), hash);
    }

    @Override
    public void burnTimeForUnknownUser(String raw) {
        encoder.matches(PasswordPolicy.normalize(raw), unknownUserHash);
    }

    private String encode(String raw) {
        return Objects.requireNonNull(encoder.encode(raw));
    }
}
