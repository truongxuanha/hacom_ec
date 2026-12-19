-- Idempotency keys of @Idempotent endpoints. A row is written in the same transaction as the business data: a failed
-- request leaves no row, and a duplicate that arrives meanwhile waits on the primary key until the first one ends.
CREATE TABLE platform.idempotency_keys (
    key               uuid        NOT NULL,
    -- "<METHOD> <path pattern>|<user name or client IP>"
    scope             text        NOT NULL,
    -- SHA-256 of the request content, to refuse the same key for something else
    request_hash      text        NOT NULL,
    -- The response to replay; only empty inside the transaction that is still producing it
    response_status   int,
    response_body     text,
    response_location text,
    created_at        timestamptz NOT NULL,
    expires_at        timestamptz NOT NULL,
    PRIMARY KEY (scope, key)
);

-- For the cleanup of expired keys.
CREATE INDEX idx_idempotency_keys_expires_at ON platform.idempotency_keys (expires_at);
