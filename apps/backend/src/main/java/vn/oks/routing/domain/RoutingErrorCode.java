package vn.oks.routing.domain;

import vn.oks.shared.error.ErrorCode;

public enum RoutingErrorCode implements ErrorCode {
    INVALID_SLUG("routing.invalid-slug", 400, "Invalid slug"),
    SLUG_TAKEN("routing.slug-taken", 409, "Slug already in use");

    private final String code;
    private final int httpStatus;
    private final String title;

    RoutingErrorCode(String code, int httpStatus, String title) {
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
