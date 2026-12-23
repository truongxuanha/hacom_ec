/**
 * Delivery module.
 * <p>
 * Keeps cached copies fresh: Next.js revalidation, warm-up and Cloudflare purge.
 * <p>
 * Types in this package are the module's public API. Put implementation details in sub-packages
 * (for example {@code internal}); other modules must not depend on them.
 */
@NullMarked
@ApplicationModule(displayName = "Delivery")
package vn.oks.delivery;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
