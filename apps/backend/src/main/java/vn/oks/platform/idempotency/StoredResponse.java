package vn.oks.platform.idempotency;

import org.jspecify.annotations.Nullable;

/**
 * The response of an {@code @Idempotent} request, as it is replayed to duplicates.
 *
 * @param status HTTP status
 * @param body the JSON body; empty when the response has none
 * @param location the {@code Location} header, or {@code null} when the response has none
 */
public record StoredResponse(
        int status, String body, @Nullable String location) {}
