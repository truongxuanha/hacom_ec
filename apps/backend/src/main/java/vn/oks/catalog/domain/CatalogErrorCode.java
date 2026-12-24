package vn.oks.catalog.domain;

import vn.oks.shared.error.ErrorCode;

public enum CatalogErrorCode implements ErrorCode {
    INVALID_PRODUCT("catalog.invalid-product", 400, "Invalid product"),
    INVALID_BRAND("catalog.invalid-brand", 400, "Invalid brand"),
    INVALID_CATEGORY("catalog.invalid-category", 400, "Invalid category"),
    UNKNOWN_BRAND("catalog.unknown-brand", 422, "Unknown brand"),
    UNKNOWN_CATEGORY("catalog.unknown-category", 422, "Unknown category"),
    UNKNOWN_VARIANT("catalog.unknown-variant", 422, "Unknown variant");

    private final String code;
    private final int httpStatus;
    private final String title;

    CatalogErrorCode(String code, int httpStatus, String title) {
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
