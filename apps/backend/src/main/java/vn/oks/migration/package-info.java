/**
 * Migration module.
 * <p>
 * Import from Sapo: batches, error reports, source id mapping and URL redirects.
 * <p>
 * Types in this package are the module's public API. Put implementation details in sub-packages
 * (for example {@code internal}); other modules must not depend on them.
 */
@NullMarked
@ApplicationModule(displayName = "Migration")
package vn.oks.migration;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
