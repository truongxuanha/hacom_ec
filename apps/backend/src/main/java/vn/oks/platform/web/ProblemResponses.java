package vn.oks.platform.web;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.platform.observability.TraceIds;
import vn.oks.shared.error.ErrorCode;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Builds the RFC 9457 body of every error response, and writes it for code that runs outside Spring MVC (filters,
 * security handlers).
 */
@Component
public class ProblemResponses {

    /** Error responses describe one request at one moment; no cache may keep them. */
    static final String NO_STORE = "no-store";

    /** All a client learns about a 5xx: the details belong in the log. */
    static final String INTERNAL_ERROR_DETAIL = "An unexpected error occurred.";

    private static final String TYPE_PREFIX = "urn:oks:error:";

    private final JsonMapper json;
    private final TraceIds traceIds;

    public ProblemResponses(JsonMapper json, TraceIds traceIds) {
        this.json = json;
        this.traceIds = traceIds;
    }

    /**
     * Writes the whole error response; the caller must not write anything else.
     *
     * @param detail English explanation sent to the client; no secrets or internals
     * @param instance path of the failed request, or {@code null} to leave it out
     */
    public void write(HttpServletResponse response, ErrorCode code, String detail, @Nullable String instance)
            throws IOException {
        write(response, code, HttpStatusCode.valueOf(code.httpStatus()), detail, instance);
    }

    /** As above, for an error that keeps a status other than the one of its code. */
    void write(
            HttpServletResponse response,
            ErrorCode code,
            HttpStatusCode status,
            String detail,
            @Nullable String instance)
            throws IOException {
        ProblemDetail problem = problem(code, status, detail, instance);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        response.getOutputStream().write(json.writeValueAsBytes(problem));
    }

    /**
     * The one place that shapes an error body. The status is separate from the code because Spring MVC's own errors
     * (405, 415, ...) keep their status under a general code.
     */
    ProblemDetail problem(ErrorCode code, HttpStatusCode status, String detail, @Nullable String instance) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_PREFIX + code.code()));
        problem.setTitle(code.title());
        if (instance != null) {
            problem.setInstance(toUri(instance));
        }
        problem.setProperty("code", code.code());
        traceIds.current().ifPresent(traceId -> problem.setProperty("traceId", traceId));
        return problem;
    }

    /** The code of an error that only has an HTTP status: one raised by Spring MVC or the servlet container. */
    static ErrorCode codeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 401 -> PlatformErrorCode.UNAUTHENTICATED;
            case 403 -> PlatformErrorCode.FORBIDDEN;
            case 404 -> PlatformErrorCode.NOT_FOUND;
            case 409 -> PlatformErrorCode.CONFLICT;
            case 412 -> PlatformErrorCode.PRECONDITION_FAILED;
            case 413 -> PlatformErrorCode.CONTENT_TOO_LARGE;
            case 428 -> PlatformErrorCode.PRECONDITION_REQUIRED;
            case 429 -> PlatformErrorCode.RATE_LIMITED;
            case 503 -> PlatformErrorCode.SERVICE_UNAVAILABLE;
            default ->
                status.is5xxServerError() ? PlatformErrorCode.INTERNAL_ERROR : PlatformErrorCode.MALFORMED_REQUEST;
        };
    }

    /** A path that is no valid URI is left out: failing to report an error would be worse. */
    private static @Nullable URI toUri(String path) {
        try {
            return new URI(path);
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
