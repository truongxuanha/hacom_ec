package vn.oks.identity.application.port.out;

import java.time.Duration;
import java.util.Optional;
import vn.oks.identity.domain.Email;

/**
 * Counts failed sign-ins so that passwords cannot be guessed without limit. Two things are counted: failures for one
 * address from one place, and failures for one address from anywhere.
 */
public interface LoginAttemptGuard {

    /** How long until this address may try again from this place, or empty when it may try now. */
    Optional<Duration> blockedFor(Email email, String ip);

    void recordFailure(Email email, String ip);

    /** Forgets the failures of this address from this place. */
    void recordSuccess(Email email, String ip);
}
