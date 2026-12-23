/**
 * Observability helpers: access to the current trace id for logs, error responses and audit records.
 * <p>
 * This package is deliberately not a {@code @NamedInterface}, so it is internal to the platform module. Spring
 * Modulith's observability support wraps every call into an exposed bean from another module in a span of its own.
 * For {@code TraceIds.current()} that span would be the "current" one: outside a traced request (a background job, say)
 * the method would return the id of that throwaway span instead of an empty result. Exposing the package to other
 * modules needs a way around that first.
 */
@NullMarked
package vn.oks.platform.observability;

import org.jspecify.annotations.NullMarked;
