package vn.oks.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The codes and statuses are part of the public API: clients branch and translate on them. */
class PlatformErrorCodeTests {

    @Test
    void codesAndStatusesAreStable() {
        assertThat(Arrays.stream(PlatformErrorCode.values())
                        .map(code -> code.name() + " " + code.code() + " " + code.httpStatus()))
                .containsExactly(
                        "VALIDATION_FAILED platform.validation-failed 400",
                        "MALFORMED_REQUEST platform.malformed-request 400",
                        "INVALID_PAGING platform.invalid-paging 400",
                        "INVALID_CURSOR platform.invalid-cursor 400",
                        "INVALID_SORT platform.invalid-sort 400",
                        "UNAUTHENTICATED platform.unauthenticated 401",
                        "FORBIDDEN platform.forbidden 403",
                        "NOT_FOUND platform.not-found 404",
                        "CONFLICT platform.conflict 409",
                        "PRECONDITION_FAILED platform.precondition-failed 412",
                        "CONTENT_TOO_LARGE platform.content-too-large 413",
                        "IDEMPOTENCY_KEY_REUSED platform.idempotency-key-reused 422",
                        "PRECONDITION_REQUIRED platform.precondition-required 428",
                        "IDEMPOTENCY_KEY_MISSING platform.idempotency-key-missing 400",
                        "IDEMPOTENCY_REQUEST_IN_PROGRESS platform.idempotency-request-in-progress 409",
                        "RATE_LIMITED platform.rate-limited 429",
                        "INTERNAL_ERROR platform.internal-error 500",
                        "SERVICE_UNAVAILABLE platform.service-unavailable 503");
    }
}
