package vn.oks.platform.idempotency;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Makes a {@code POST} endpoint safe to send twice. Only for a controller method, neither private nor final, that returns
 * a {@code ResponseEntity} with a JSON body or none.
 * <p>
 * The client sends a UUID in the {@code Idempotency-Key} header: a new one for each thing it wants to happen, the same one
 * when it sends that again. The method runs in one transaction with the key, which gives these rules:
 * <ul>
 *   <li>Whatever {@code ResponseEntity} the method returns, a non-2xx one included, is stored and replayed to duplicates:
 *       status, body (as {@code application/json}) and {@code Location}, plus {@code Idempotent-Replayed: true}. Other
 *       headers are not kept.</li>
 *   <li>Only an exception rolls everything back and releases the key, so that the request can be sent again. A request
 *       that may be retried is therefore refused by throwing, not by returning an error response.</li>
 *   <li>A duplicate that arrives while the first request is running waits for it, then gets its response, or is processed
 *       itself if the first one failed. The wait is one SQL statement, so the statement timeout of the role bounds it: a
 *       duplicate that gives up gets {@code 409 platform.idempotency-request-in-progress} with {@code Retry-After}. The
 *       client then sends the same request with the same key again; a new key could create a second record.</li>
 *   <li>The same key with other content is refused ({@code 422}). The content is the {@code @RequestBody} argument as
 *       the {@code JsonMapper} writes it, the path variables and the request parameters. Uploaded files are not part of
 *       it, nor is a property the mapper reads but does not write (ignored or write-only). A method that takes its body
 *       as an {@code HttpEntity}, {@code RequestEntity} or {@code @RequestPart} is refused, as it would not be part of
 *       the content either.</li>
 *   <li>A replay is answered without calling the method, so nothing behind it runs. A permission check has to sit on
 *       the controller method or in the security filter chain: a {@code @PreAuthorize} on the use case is skipped on
 *       replay, also when the caller has lost the permission since the first request.</li>
 *   <li>A key is remembered for {@code oks.platform.idempotency.ttl} and is free again after that.</li>
 * </ul>
 * <p>
 * Only what is part of the transaction is protected. Work done in a {@code REQUIRES_NEW} transaction, outside the database
 * (an e-mail, a remote call) or on another thread is not undone by the rollback and happens again with the next attempt.
 * A controller that catches the exception of a {@code @Transactional} use case cannot answer normally: the transaction is
 * already marked for rollback, the commit fails with a {@code 500} and the key is released.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {}
