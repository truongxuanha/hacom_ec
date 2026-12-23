package vn.oks.identity.domain;

import vn.oks.shared.error.ErrorCode;

public enum IdentityErrorCode implements ErrorCode {
    INVALID_EMAIL("identity.invalid-email", 400, "Invalid email address"),
    WEAK_PASSWORD("identity.weak-password", 400, "Password not accepted"),
    INVALID_CREDENTIALS("identity.invalid-credentials", 401, "Sign-in failed"),
    WRONG_CURRENT_PASSWORD("identity.wrong-current-password", 400, "Current password is wrong"),
    PASSWORD_CHANGE_REQUIRED("identity.password-change-required", 403, "Password change required"),
    TOO_MANY_ATTEMPTS("identity.too-many-attempts", 429, "Too many sign-in attempts"),
    LOGIN_UNAVAILABLE("identity.login-unavailable", 503, "Sign-in temporarily unavailable");

    private final String code;
    private final int httpStatus;
    private final String title;

    IdentityErrorCode(String code, int httpStatus, String title) {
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
