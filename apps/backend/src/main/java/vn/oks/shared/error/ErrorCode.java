package vn.oks.shared.error;

/**
 * A stable, machine-readable reason for a failed request. Each module implements this with an enum.
 * <p>
 * Clients (the frontends translate messages by code) depend on the values, so a published code never changes meaning.
 */
public interface ErrorCode {

    /** {@code <module>.<kebab-name>}, for example {@code platform.validation-failed}. */
    String code();

    /** The HTTP status a response with this code has. */
    int httpStatus();

    /** A short English summary that is the same for every occurrence of the code. */
    String title();
}
