-- Admin accounts and what they may do. Foreign keys stay inside this schema.
CREATE TABLE identity.users (
    id                       uuid        NOT NULL,
    -- Normalised by the application (trimmed, lower case), so the constraint compares like with like
    email                    text        NOT NULL,
    display_name             text        NOT NULL,
    password_hash            text        NOT NULL,
    password_change_required boolean     NOT NULL,
    enabled                  boolean     NOT NULL DEFAULT true,
    last_login_at            timestamptz,
    -- Optimistic lock: every change raises it
    version                  bigint      NOT NULL,
    created_at               timestamptz NOT NULL,
    updated_at               timestamptz NOT NULL,
    -- The acting user, or empty for the system
    created_by               uuid,
    updated_by               uuid,
    PRIMARY KEY (id),
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT ck_users_email_lower_case CHECK (email = lower(email))
);

CREATE TABLE identity.roles (
    code         text NOT NULL,
    display_name text NOT NULL,
    PRIMARY KEY (code)
);

CREATE TABLE identity.permissions (
    -- "<module>:<action>"
    code        text NOT NULL,
    description text NOT NULL,
    PRIMARY KEY (code)
);

CREATE TABLE identity.role_permissions (
    role_code       text NOT NULL REFERENCES identity.roles (code),
    permission_code text NOT NULL REFERENCES identity.permissions (code),
    PRIMARY KEY (role_code, permission_code)
);

CREATE TABLE identity.user_roles (
    user_id   uuid NOT NULL REFERENCES identity.users (id) ON DELETE CASCADE,
    role_code text NOT NULL REFERENCES identity.roles (code),
    PRIMARY KEY (user_id, role_code)
);
