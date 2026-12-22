package vn.oks.platform.idempotency;

import static vn.oks.jooq.platform.Tables.IDEMPOTENCY_KEYS;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.error.RetryableDomainException;

/**
 * The rows of {@code platform.idempotency_keys}.
 * <p>
 * A claim and its completion belong to the transaction of the business write, so that they are committed or rolled back
 * with it; both refuse to run without a transaction. The waiting of duplicates relies on the {@code READ COMMITTED}
 * isolation of PostgreSQL, its default: a stricter one would fail a duplicate instead of letting it replay.
 */
@Component
public class IdempotencyStore {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyStore.class);

    /** Short, because the next attempt waits for the key again and is answered as soon as the first request ends. */
    private static final Duration RETRY_AFTER = Duration.ofSeconds(1);

    private static final TypeReference<Map<String, String>> HEADERS = new TypeReference<>() {};

    private final DSLContext dsl;
    private final JsonMapper json;

    IdempotencyStore(DSLContext dsl, JsonMapper json) {
        this.dsl = dsl;
        this.json = json;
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
     * @throws RetryableDomainException {@link PlatformErrorCode#IDEMPOTENCY_REQUEST_IN_PROGRESS} when the wait for the
     *     transaction that holds the key runs into the statement timeout
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StoredResponse> claimOrReplay(UUID key, String scope, String requestHash, Instant expiresAt) {
        int claimed;
        try {
            claimed = insertOrTakeOverExpired(key, scope, requestHash, expiresAt);
        } catch (QueryTimeoutException e) {
            // This statement waits for the transaction that holds the key, so that one is still at work. Answering with
            // a server error would tell the client that the request failed, while it may still succeed. (A database too
            // slow to insert one row ends up here as well, and sending the same key again is right then too.)
            log.warn("Gave up waiting for an idempotency key held by another transaction", e);
            throw new RetryableDomainException(
                    PlatformErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS,
                    "A request with this Idempotency-Key is still being processed. Send it again with the same key.",
                    RETRY_AFTER);
        }
        if (claimed == 1) {
            return Optional.empty();
        }

        // A new statement, so under READ COMMITTED it sees the row of the transaction this one has waited for.
        var stored = dsl.select(
                        IDEMPOTENCY_KEYS.REQUEST_HASH,
                        IDEMPOTENCY_KEYS.RESPONSE_STATUS,
                        IDEMPOTENCY_KEYS.RESPONSE_BODY,
                        IDEMPOTENCY_KEYS.RESPONSE_LOCATION,
                        IDEMPOTENCY_KEYS.RESPONSE_HEADERS)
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
        JSONB headers = stored.value5();
        // Null for a row written before the column existed, and for a response without any of the replayed headers.
        return Optional.of(new StoredResponse(
                status,
                stored.value3(),
                stored.value4(),
                headers == null ? Map.of() : json.readValue(headers.data(), HEADERS)));
    }

    /**
     * One statement decides: it inserts the row, takes over an expired one, or changes nothing. In the last case it still
     * locks the existing row, so the cleanup cannot delete it before it is read.
     *
     * @return 1 when the key is claimed, 0 when a live row holds it
     */
    private int insertOrTakeOverExpired(UUID key, String scope, String requestHash, Instant expiresAt) {
        return dsl.insertInto(IDEMPOTENCY_KEYS)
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
                .setNull(IDEMPOTENCY_KEYS.RESPONSE_HEADERS)
                .where(IDEMPOTENCY_KEYS.EXPIRES_AT.lt(DSL.currentOffsetDateTime()))
                .execute();
    }

    /** Stores the response of the request that claimed the key, in the same transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(UUID key, String scope, StoredResponse response) {
        int completed = dsl.update(IDEMPOTENCY_KEYS)
                .set(IDEMPOTENCY_KEYS.RESPONSE_STATUS, response.status())
                .set(IDEMPOTENCY_KEYS.RESPONSE_BODY, response.body())
                .set(IDEMPOTENCY_KEYS.RESPONSE_LOCATION, response.location())
                .set(
                        IDEMPOTENCY_KEYS.RESPONSE_HEADERS,
                        response.headers().isEmpty()
                                ? null
                                : JSONB.valueOf(json.writeValueAsString(response.headers())))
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
