/**
 * Platform module: technical infrastructure shared by all business modules
 * (persistence, web, security, jobs, cache, observability).
 * <p>
 * Business modules depend on platform capabilities; platform never depends on a business module.
 */
@NullMarked
@ApplicationModule(displayName = "Platform")
package vn.oks.platform;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
