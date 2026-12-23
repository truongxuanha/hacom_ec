-- Who did what. A row is written in the transaction of the action itself.
CREATE TABLE identity.audit_log (
    id          uuid        NOT NULL,
    occurred_at timestamptz NOT NULL,
    -- No foreign key: the trail outlives the account
    actor_id    uuid,
    actor_type  text        NOT NULL CHECK (actor_type IN ('USER', 'SYSTEM')),
    action      text        NOT NULL,
    entity_type text        NOT NULL,
    entity_id   text,
    -- Values before and after; never secrets, hashed or not
    changes     jsonb,
    ip          text,
    user_agent  text,
    trace_id    text,
    PRIMARY KEY (id),
    CONSTRAINT ck_audit_log_actor CHECK ((actor_type = 'USER') = (actor_id IS NOT NULL))
);

CREATE INDEX idx_audit_log_entity ON identity.audit_log (entity_type, entity_id, occurred_at DESC);
CREATE INDEX idx_audit_log_actor ON identity.audit_log (actor_id, occurred_at DESC);

-- Append only for the application: the default privileges of the schema grant more than a trail should allow.
REVOKE UPDATE, DELETE ON identity.audit_log FROM ${app_role};
