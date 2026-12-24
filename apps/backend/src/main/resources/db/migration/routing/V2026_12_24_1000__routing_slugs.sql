-- Flyway creates the schemas it is configured with only in a database it has never migrated, so an existing database gets
-- this one here.
CREATE SCHEMA IF NOT EXISTS routing;

GRANT USAGE ON SCHEMA routing TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA routing GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA routing GRANT USAGE, SELECT ON SEQUENCES TO ${app_role};

-- Every address of the site, /<slug>, that is or was in use. One table for the current and the former slugs: the primary
-- key alone then keeps a slug from being the page of one entity and the redirect of another, whatever runs concurrently.
CREATE TABLE routing.slugs (
    slug        text        NOT NULL,
    -- The name of an EntityType
    entity_type text        NOT NULL,
    -- No foreign key: the entity lives in the schema of another module
    entity_id   uuid        NOT NULL,
    -- False for a former slug, which redirects to the current one of the same entity
    is_current  boolean     NOT NULL,
    -- Whether the entity can be seen by the public. Only the value of the current slug counts
    visible     boolean     NOT NULL,
    assigned_at timestamptz NOT NULL,
    PRIMARY KEY (slug),
    CONSTRAINT ck_slugs_format CHECK (slug ~ '^[a-z0-9][a-z0-9-]{0,199}$')
);

CREATE UNIQUE INDEX uq_slugs_current ON routing.slugs (entity_type, entity_id) WHERE is_current;
