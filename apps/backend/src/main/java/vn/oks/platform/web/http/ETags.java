package vn.oks.platform.web.http;

import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.WebRequest;

/**
 * Strong entity tags built from a version, never from a hash of the response body. Admin clients send the tag back in
 * {@code If-Match} (see {@link IfMatch}); caches send it in {@code If-None-Match}.
 */
public final class ETags {

    private ETags() {}

    /** The entity tag of a version, quotes included: {@code "3"}. */
    public static String of(long version) {
        return "\"" + version + "\"";
    }

    /** {@code 200} with the body and the {@code ETag} of its version. */
    public static <T> ResponseEntity<T> versioned(T body, long version) {
        return ResponseEntity.ok().eTag(of(version)).body(body);
    }

    /**
     * The answer to a conditional {@code GET} or {@code HEAD}: {@code 304} when the client's {@code If-None-Match} names
     * {@code etag}, otherwise {@code 200}. Look up the version first (cheap) and load the rest in {@code body}, which
     * only runs when a body is sent.
     *
     * @param request the current request, which a controller method can declare as a parameter
     * @param etag entity tag of the current state, such as {@link #of(long)}
     */
    public static <T> ResponseEntity<T> conditional(WebRequest request, String etag, Supplier<T> body) {
        if (request.checkNotModified(etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
        }
        return ResponseEntity.ok().eTag(etag).body(body.get());
    }
}
