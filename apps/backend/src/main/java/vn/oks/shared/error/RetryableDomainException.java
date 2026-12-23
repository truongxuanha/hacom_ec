package vn.oks.shared.error;

import java.time.Duration;

/**
 * A refusal that goes away by itself: the client may send the same request again after a while. The web layer says how
 * long with {@code Retry-After}.
 */
public class RetryableDomainException extends DomainException {

    private final Duration retryAfter;

    /**
     * Refuses a request for the time being.
     *
     * @param code why the request was refused
     * @param detail as for {@link DomainException}
     * @param retryAfter how long the client should wait, in whole seconds
     */
    public RetryableDomainException(ErrorCode code, String detail, Duration retryAfter) {
        super(code, detail);
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
