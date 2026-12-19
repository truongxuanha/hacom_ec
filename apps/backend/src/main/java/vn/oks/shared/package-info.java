/**
 * Shared kernel: cross-cutting types every module may use (runtime roles, common errors, value types).
 * <p>
 * Keep it small. Business logic never goes here.
 */
@ApplicationModule(displayName = "Shared", type = ApplicationModule.Type.OPEN)
package vn.oks.shared;

import org.springframework.modulith.ApplicationModule;
