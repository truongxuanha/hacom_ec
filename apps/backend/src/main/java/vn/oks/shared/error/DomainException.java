package vn.oks.shared.error;

/**
 * A request refused for a reason the caller can be told. The web layer answers with the status and code of the
 * {@link ErrorCode} and with the detail as written here.
 */
public class DomainException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * @param code why the request was refused
     * @param detail English explanation of this occurrence; it is sent to the client, so it must not contain secrets or
     *     internals
     */
    public DomainException(ErrorCode code, String detail) {
        super(detail);
        this.errorCode = code;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
