-- The headers of the stored response that a replay repeats, as one JSON object of header name to value (an allowlist
-- the application chooses, today ETag and Content-Type; Location has its own column, from before this one).
-- Null for the rows written before this column existed and for responses with none of those headers: a replay of such a
-- row carries only its status, body and Location, as it always did. Nullable and without a default on purpose, so the
-- instances of the previous release keep working against this schema during a rolling deploy.
ALTER TABLE platform.idempotency_keys ADD COLUMN response_headers jsonb;
