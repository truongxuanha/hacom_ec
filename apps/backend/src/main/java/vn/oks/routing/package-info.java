/**
 * Routing module.
 * <p>
 * The one namespace of public addresses, {@code /<slug>}: which entity a slug belongs to, and where former slugs lead.
 * <p>
 * Types in this package are the module's public API. Put implementation details in sub-packages
 * (for example {@code internal}); other modules must not depend on them.
 */
@NullMarked
@ApplicationModule(displayName = "Routing")
package vn.oks.routing;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
