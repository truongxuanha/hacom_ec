package vn.oks.identity.application.port.out;

import java.time.Duration;
import java.util.Optional;
import vn.oks.identity.domain.Email;

/**
 * Limits how often passwords can be tried, so that they cannot be guessed without limit. Two things are limited: the
 * attempts for one address from one place, and the attempts for one address from anywhere.
 * <p>
 * An attempt is counted when it is let in, before its password is looked at, and the count is given back only for an
 * attempt that turns out to be right. Counting afterwards would leave a gap: every attempt that arrived before the
 * first failure was counted would get its password checked, however low the limit.
 */
public interface LoginAttemptGuard {

    /**
     * Lets one attempt in and counts it, or refuses it. Checking and counting are one step, so attempts that arrive
     * together cannot pass the limit between them. A refused attempt is not counted.
     *
     * @return empty when the attempt may go on, otherwise how long until this address may try again from this place
     * @throws LoginGuardUnavailableException when the counters cannot be reached
     */
    Optional<Duration> admit(Email email, String ip);

    /**
     * The attempt that was let in was right: forgets the failures of this address from this place, and gives back what
     * the attempt itself took from the count of the address.
     *
     * @throws LoginGuardUnavailableException when the counters cannot be reached
     */
    void recordSuccess(Email email, String ip);
}
