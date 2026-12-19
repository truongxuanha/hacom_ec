package vn.oks.platform.idempotency;

import static vn.oks.jooq.platform.Tables.IDEMPOTENCY_KEYS;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * The rows of {@code platform.idempotency_keys}.
 * <p>
 * A claim and its completion belong to the transaction of the business write, so that they are committed or rolled back
 * with it; both refuse to run without a transaction. The waiting of duplicates relies on the {@code READ COMMITTED}
 * isolation of PostgreSQL, its default: a stricter one would fail a duplicate instead of letting it replay.
 */
@Component
public class IdempotencyStore {

    private final DSLContext dsl;

    IdempotencyStore(DSLContext dsl) {
        this.dsl = dsl;
    }

    /**
     * Claims the key for this request, or returns the response of the request that has used it.
     * <p>
     * While another transaction holds a claim on the key, this call waits for it: after a commit its response is
     * returned, after a rollback the key is claimed here. An expired row that has not been deleted yet counts as free.
     *
     * @return empty when the key is now claimed, and the caller has to {@link #complete} it
     * @throws DomainException {@link PlatformErrorCode#IDEMPOTENCY_KEY_REUSED} when the key was used for a request with
     *     another hash
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StoredResponse> claimOrReplay(UUID key, String scope, String requestHash, Instant expiresAt) {
        // One statement decides: it inserts the row, takes over an expired one, or changes nothing. In the last case it
        // still locks the existing row, so the cleanup cannot delete it before it is read below.
        int claimed = dsl.insertInto(IDEMPOTENCY_KEYS)
                .set(IDEMPOTENCY_KEYS.KEY, key)
                .set(IDEMPOTENCY_KEYS.SCOPE, scope)
                .set(IDEMPOTENCY_KEYS.REQUEST_HASH, requestHash)
                .set(IDEMPOTENCY_KEYS.CREATED_AT, DSL.currentOffsetDateTime())
                .set(IDEMPOTENCY_KEYS.EXPIRES_AT, expiresAt.atOffset(ZoneOffset.UTC))
                .onConflict(IDEMPOTENCY_KEYS.SCOPE, IDEMPOTENCY_KEYS.KEY)
                .doUpdate()
                .set(IDEMPOTENCY_KEYS.REQUEST_HASH, DSL.excluded(IDEMPOTENCY_KEYS.REQUEST_HASH))
                .set(IDEMPOTENCY_KEYS.CREATED_AT, DSL.excluded(IDEMPOTENCY_KEYS.CREATED_AT))
                .set(IDEMPOTENCY_KEYS.EXPIRES_AT, DSL.excluded(IDEMPOTENCY_KEYS.EXPIRES_AT))
                .setNull(IDEMPOTENCY_KEYS.RESPONSE_STATUS)
                .setNull(IDEMPOTENCY_KEYS.RESPONSE_BODY)
                .setNull(IDEMPOTENCY_KEYS.RESPONSE_LOCATION)
                .where(IDEMPOTENCY_KEYS.EXPIRES_AT.lt(DSL.currentOffsetDateTime()))
                .execute();
        if (claimed == 1) {
            return Optional.empty();
        }

        // A new statement, so under READ COMMITTED it sees the row of the transaction this one has waited for.
        var stored = dsl.select(
                        IDEMPOTENCY_KEYS.REQUEST_HASH,
                        IDEMPOTENCY_KEYS.RESPONSE_STATUS,
                        IDEMPOTENCY_KEYS.RESPONSE_BODY,
                        IDEMPOTENCY_KEYS.RESPONSE_LOCATION)
                .from(IDEMPOTENCY_KEYS)
                .where(IDEMPOTENCY_KEYS.SCOPE.eq(scope), IDEMPOTENCY_KEYS.KEY.eq(key))
                .fetchSingle();
        if (!stored.value1().equals(requestHash)) {
            throw new DomainException(
                    PlatformErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used for a different request.");
        }
        Integer status = stored.value2();
        if (status == null) {
            // Only visible to the transaction that claimed the key and has not completed it: a nested use of one key.
            throw new IllegalStateException("Idempotency key claimed twice in one transaction, scope " + scope);
        }
        return Optional.of(new StoredResponse(status, stored.value3(), stored.value4()));
    }

    /** Stores the response of the request that claimed the key, in the same transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(UUID key, String scope, StoredResponse response) {
        int completed = dsl.update(IDEMPOTENCY_KEYS)
                .set(IDEMPOTENCY_KEYS.RESPONSE_STATUS, response.status())
                .set(IDEMPOTENCY_KEYS.RESPONSE_BODY, response.body())
                .set(IDEMPOTENCY_KEYS.RESPONSE_LOCATION, response.location())
                .where(IDEMPOTENCY_KEYS.SCOPE.eq(scope), IDEMPOTENCY_KEYS.KEY.eq(key))
                .execute();
        if (completed != 1) {
            throw new IllegalStateException("No claimed idempotency key to complete, scope " + scope);
        }
    }

    /**
     * Removes the keys that expired before {@code now}.
     *
     * @return how many were removed
     */
    public int deleteExpired(Instant now) {
        return dsl.deleteFrom(IDEMPOTENCY_KEYS)
                .where(IDEMPOTENCY_KEYS.EXPIRES_AT.lt(now.atOffset(ZoneOffset.UTC)))
                .execute();
    }
}
