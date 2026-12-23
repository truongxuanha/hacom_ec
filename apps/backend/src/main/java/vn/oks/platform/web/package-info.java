/**
 * Conventions of the HTTP API: errors as RFC 9457 problem details, and the JSON form of the shared value types.
 * <p>
 * Controllers only throw; {@code ProblemDetailsAdvice} writes the response. Filters and security handlers run outside
 * Spring MVC and write the same response with {@link vn.oks.platform.web.ProblemResponses}. What is left to the servlet
 * container ({@code sendError}, an exception from a filter) is answered by {@code ProblemErrorController}, and what Tomcat
 * refuses by itself by {@code ProblemErrorReportValve}.
 */
@NullMarked
@NamedInterface("web")
package vn.oks.platform.web;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;
