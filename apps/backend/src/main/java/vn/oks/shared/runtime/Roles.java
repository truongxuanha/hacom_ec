package vn.oks.shared.runtime;

/**
 * Runtime roles of the backend, activated as Spring profiles.
 * <ul>
 *   <li>{@link #API}: serves REST requests for the storefront and the admin.</li>
 *   <li>{@link #WORKER}: runs background jobs (import, image processing, search sync, cache purge).</li>
 * </ul>
 * Production runs each role in its own container so they scale independently. {@link #MIGRATE} is not a service: it
 * applies the database migrations and exits, before the others are started.
 */
public final class Roles {

    public static final String API = "api";

    public static final String WORKER = "worker";

    public static final String MIGRATE = "migrate";

    private Roles() {}
}
