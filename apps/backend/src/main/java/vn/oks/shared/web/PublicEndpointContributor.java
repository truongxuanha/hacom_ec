package vn.oks.shared.web;

import java.util.List;

/**
 * Opens {@code POST} endpoints to callers who are not signed in. The public API accepts {@code GET} and {@code HEAD} on
 * any path, but no other method unless a module asks for it, so a module with a public form (a request for quote, say)
 * provides a bean of this type.
 * <p>
 * Such an endpoint has no session and no CSRF protection: it must not act on behalf of whoever is signed in, and it
 * needs its own protection against abuse (validation, rate limit, idempotency).
 */
public interface PublicEndpointContributor {

    /**
     * Path patterns under {@code /api/v1/}, such as {@code /api/v1/quote-requests}. Only {@code POST} is opened. A
     * pattern under {@code /api/v1/auth/} or {@code /api/v1/admin/} opens nothing: those paths belong to the admin chain.
     */
    List<String> publicPostPatterns();
}
