package vn.oks.identity.application.command;

import java.time.Duration;
import vn.oks.identity.domain.UserId;

/** How a sign-in ended. Whoever asks answers the client: it is not told more than {@link InvalidCredentials} says. */
public sealed interface LoginResult {

    /** Right address, right password. */
    record Success(UserId userId) implements LoginResult {}

    /** The address or the password is wrong, or the account is off. Which of them is not said. */
    record InvalidCredentials() implements LoginResult {}

    /** Too many failures: nothing was checked, and trying again before {@code retryAfter} has passed is no use. */
    record Throttled(Duration retryAfter) implements LoginResult {}

    /** The counters of failed sign-ins cannot be reached, so no one is let in. */
    record Unavailable() implements LoginResult {}
}
