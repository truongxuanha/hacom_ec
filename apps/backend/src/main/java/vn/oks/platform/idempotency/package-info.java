/**
 * Idempotency of write endpoints: a form submitted twice (double click, retry after a lost response) creates one record
 * and answers both times with the same response. A module marks its controller method with
 * {@link vn.oks.platform.idempotency.Idempotent}.
 */
@NullMarked
@NamedInterface("idempotency")
package vn.oks.platform.idempotency;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;
