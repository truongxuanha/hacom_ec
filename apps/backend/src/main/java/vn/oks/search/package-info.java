/**
 * Search module.
 * <p>
 * SearchPort with the Meilisearch adapter, the PostgreSQL fallback and index synchronisation.
 * <p>
 * Types in this package are the module's public API. Put implementation details in sub-packages
 * (for example {@code internal}); other modules must not depend on them.
 */
@NullMarked
@ApplicationModule(displayName = "Search")
package vn.oks.search;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
