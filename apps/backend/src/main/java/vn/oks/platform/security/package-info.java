/**
 * The security filter chains that need no login (public API, actuator, API docs, and the refusal of everything else), the
 * problem responses of refused requests, and the rule that only the admin paths use the session. The admin and auth chain
 * belongs to the identity module, which takes the handlers from here as the Spring interfaces they implement.
 */
@NullMarked
package vn.oks.platform.security;

import org.jspecify.annotations.NullMarked;
