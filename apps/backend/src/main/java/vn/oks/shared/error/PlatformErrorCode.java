package vn.oks.shared.error;

/** Error codes that are not specific to one business module. */
public enum PlatformErrorCode implements ErrorCode {
    VALIDATION_FAILED("platform.validation-failed", 400, "Validation failed"),
    MALFORMED_REQUEST("platform.malformed-request", 400, "Malformed request"),
    INVALID_PAGING("platform.invalid-paging", 400, "Invalid paging parameters"),
    INVALID_CURSOR("platform.invalid-cursor", 400, "Invalid cursor"),
    INVALID_SORT("platform.invalid-sort", 400, "Invalid sort parameter"),
    UNAUTHENTICATED("platform.unauthenticated", 401, "Authentication required"),
    FORBIDDEN("platform.forbidden", 403, "Access denied"),
    NOT_FOUND("platform.not-found", 404, "Resource not found"),
    CONFLICT("platform.conflict", 409, "Conflict"),
    PRECONDITION_FAILED("platform.precondition-failed", 412, "Precondition failed"),
    CONTENT_TOO_LARGE("platform.content-too-large", 413, "Content too large"),
    IDEMPOTENCY_KEY_REUSED("platform.idempotency-key-reused", 422, "Idempotency key reused"),
    PRECONDITION_REQUIRED("platform.precondition-required", 428, "Precondition required"),
    IDEMPOTENCY_KEY_MISSING("platform.idempotency-key-missing", 400, "Idempotency key missing"),
    IDEMPOTENCY_REQUEST_IN_PROGRESS("platform.idempotency-request-in-progress", 409, "Request still in progress"),
    RATE_LIMITED("platform.rate-limited", 429, "Too many requests"),
    INTERNAL_ERROR("platform.internal-error", 500, "Internal server error"),
    SERVICE_UNAVAILABLE("platform.service-unavailable", 503, "Service unavailable");

    private final String code;
    private final int httpStatus;
    private final String title;

    PlatformErrorCode(String code, int httpStatus, String title) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.title = title;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String title() {
        return title;
    }
}
