package vn.oks.identity.application.port.out;

/**
 * The counters of failed sign-ins cannot be reached. Signing in is refused then: without them nothing would stop the
 * guessing of passwords.
 */
public class LoginGuardUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public LoginGuardUnavailableException(Throwable cause) {
        super("The counters of failed sign-ins cannot be reached", cause);
    }
}
