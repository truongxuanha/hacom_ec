/**
 * Media module.
 * <p>
 * Uploads to object storage, presigned URLs and generation of image variants.
 * <p>
 * Types in this package are the module's public API. Put implementation details in sub-packages
 * (for example {@code internal}); other modules must not depend on them.
 */
@NullMarked
@ApplicationModule(displayName = "Media")
package vn.oks.media;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
