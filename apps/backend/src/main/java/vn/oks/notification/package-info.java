/**
 * Notification module.
 * <p>
 * Outgoing notifications to staff and customers (email, Zalo OA, Telegram).
 * <p>
 * Types in this package are the module's public API. Put implementation details in sub-packages
 * (for example {@code internal}); other modules must not depend on them.
 */
@NullMarked
@ApplicationModule(displayName = "Notification")
package vn.oks.notification;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
