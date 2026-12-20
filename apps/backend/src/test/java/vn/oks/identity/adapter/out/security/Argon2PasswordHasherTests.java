package vn.oks.identity.adapter.out.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class Argon2PasswordHasherTests {

    private final Argon2PasswordHasher hasher = new Argon2PasswordHasher();

    /** OWASP's minimum: 19 MiB, two iterations, one lane. The hash names its parameters, so they can be raised. */
    @Test
    void hashesWithArgon2idAtTheOwaspMinimum() {
        assertThat(hasher.hash("correct horse battery")).startsWith("{argon2}$argon2id$v=19$m=19456,t=2,p=1$");
    }

    @Test
    void matchesOnlyTheRightPassword() {
        String hash = hasher.hash("correct horse battery");

        assertThat(hasher.matches("correct horse battery", hash)).isTrue();
        assertThat(hasher.matches("correct horse staple", hash)).isFalse();
    }

    @Test
    void saltsEveryHash() {
        assertThat(hasher.hash("correct horse battery")).isNotEqualTo(hasher.hash("correct horse battery"));
    }

    /** Signing in with an unknown address must not be answered faster than with a wrong password. */
    @Test
    void anUnknownUserCostsAboutAsMuchAsAWrongPassword() {
        String hash = hasher.hash("correct horse battery");

        long wrongPassword = fastestOfFive(
                () -> assertThat(hasher.matches("wrong password", hash)).isFalse());
        long unknownUser = fastestOfFive(() -> hasher.burnTimeForUnknownUser("wrong password"));

        assertThat(unknownUser).isGreaterThan(wrongPassword / 2);
    }

    private static long fastestOfFive(Runnable work) {
        long fastest = Long.MAX_VALUE;
        for (int run = 0; run < 5; run++) {
            long start = System.nanoTime();
            work.run();
            fastest = Math.min(fastest, System.nanoTime() - start);
        }
        return fastest;
    }
}
