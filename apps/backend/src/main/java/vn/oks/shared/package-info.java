/**
 * Shared kernel: cross-cutting types every module may use (runtime roles, common errors, value types).
 * <p>
 * Keep it small. Business logic never goes here.
 */
@NullMarked
@ApplicationModule(displayName = "Shared", type = ApplicationModule.Type.OPEN)
package vn.oks.shared;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
