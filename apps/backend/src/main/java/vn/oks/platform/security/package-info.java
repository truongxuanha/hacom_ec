/**
 * The security filter chains that need no login (public API, actuator, API docs, and the refusal of everything else), the
 * problem responses of refused requests, and the rule that only the admin paths use the session. The admin and auth chain
 * belongs to the identity module, which takes the handlers from here as the Spring interfaces they implement.
 * <p>
 * Other modules use {@link vn.oks.platform.security.Secrets} for the keys and tokens in their settings, and
 * {@link vn.oks.platform.security.Sha256} for fingerprints.
 */
@NullMarked
@NamedInterface("security")
package vn.oks.platform.security;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;
