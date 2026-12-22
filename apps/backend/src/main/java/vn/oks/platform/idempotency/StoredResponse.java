package vn.oks.platform.idempotency;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The response of an {@code @Idempotent} request, as it is replayed to duplicates.
 *
 * @param status HTTP status
 * @param body the JSON body; empty when the response has none
 * @param location the {@code Location} header, or {@code null} when the response has none
 * @param headers the other headers that are replayed ({@code ETag} and {@code Content-Type}, when the response had
 *     them), by name; empty when there are none, and for a response stored before they were kept
 */
public record StoredResponse(
        int status, String body, @Nullable String location, Map<String, String> headers) {}
