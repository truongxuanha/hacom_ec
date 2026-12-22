package vn.oks.identity.adapter.out.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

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

    /** The same letters arrive composed or as letter and marks, depending on the keyboard and the input method. */
    @Test
    void aPasswordMatchesHoweverItsLettersWereTyped() {
        String composed = Normalizer.normalize("mật khẩu rất dài", Normalizer.Form.NFC);
        String decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD);
        assertThat(decomposed).isNotEqualTo(composed);

        assertThat(hasher.matches(decomposed, hasher.hash(composed))).isTrue();
        assertThat(hasher.matches(composed, hasher.hash(decomposed))).isTrue();
    }

    /** A hash that was damaged in storage is a password that does not match, not a failure of the sign-in. */
    @Test
    void aDamagedStoredHashDoesNotMatch() {
        assertThat(hasher.matches("correct horse battery", "{argon2}$argon2id$v=19$garbage"))
                .isFalse();
        assertThat(hasher.matches("correct horse battery", "no-prefix-at-all")).isFalse();
        assertThat(hasher.matches("correct horse battery", "{unknown}whatever")).isFalse();
    }

    /** Each hash needs 19 MiB, and requests run on virtual threads, so without a bound a burst would exhaust the heap. */
    @Test
    void hashesNoMoreAtOnceThanItMayAllow() throws Exception {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger mostAtOnce = new AtomicInteger();
        PasswordEncoder slow = new PasswordEncoder() {
            @Override
            public @Nullable String encode(@Nullable CharSequence raw) {
                return work("encoded");
            }

            @Override
            public boolean matches(@Nullable CharSequence raw, @Nullable String encoded) {
                work("");
                return true;
            }

            private String work(String result) {
                mostAtOnce.accumulateAndGet(running.incrementAndGet(), Math::max);
                try {
                    Thread.sleep(80);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    running.decrementAndGet();
                }
                return result;
            }
        };
        Argon2PasswordHasher bounded = new Argon2PasswordHasher(slow, 2);

        // Places that are never given back would make the others wait for ever: fail instead of hanging the build.
        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<?>> all = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    all.add(pool.submit(() -> bounded.matches("password", "hash")));
                    all.add(pool.submit(() -> bounded.hash("password")));
                    all.add(pool.submit(() -> bounded.burnTimeForUnknownUser("password")));
                }
                for (Future<?> one : all) {
                    one.get();
                }
            }
        });

        assertThat(mostAtOnce.get()).isEqualTo(2);
    }

    @Test
    void aFailingHashGivesItsPlaceBack() {
        AtomicInteger encoded = new AtomicInteger();
        PasswordEncoder failing = new PasswordEncoder() {
            @Override
            public @Nullable String encode(@Nullable CharSequence raw) {
                // The hasher makes one hash when it is created.
                if (encoded.getAndIncrement() == 0) {
                    return "hash of nobody";
                }
                throw new IllegalStateException("out of memory, say");
            }

            @Override
            public boolean matches(@Nullable CharSequence raw, @Nullable String encoded) {
                throw new IllegalStateException("out of memory, say");
            }
        };
        Argon2PasswordHasher single = new Argon2PasswordHasher(failing, 1);

        // A place that is not given back makes the next hash wait for ever: fail instead of hanging the build.
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            for (int attempt = 0; attempt < 3; attempt++) {
                assertThatThrownBy(() -> single.hash("password")).isInstanceOf(IllegalStateException.class);
            }
        });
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
