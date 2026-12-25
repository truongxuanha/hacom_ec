-- An existing database does not get new schemas from Flyway's configuration (see the routing schema).
CREATE SCHEMA IF NOT EXISTS media;

GRANT USAGE ON SCHEMA media TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA media GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA media GRANT USAGE, SELECT ON SEQUENCES TO ${app_role};

-- A picture in our storage, with every size made from it. Never changed: another content has another hash.
CREATE TABLE media.assets (
    -- SHA-256 of the original file; part of the public addresses
    hash           text        NOT NULL,
    -- Of the widest AVIF file, in pixels, the right way up: that of the original only up to a width of 1280
    width          integer     NOT NULL,
    height         integer     NOT NULL,
    -- The AVIF files there are, narrowest first
    widths         integer[]   NOT NULL,
    -- The one JPEG file
    fallback_width integer     NOT NULL,
    created_at     timestamptz NOT NULL,
    PRIMARY KEY (hash),
    CONSTRAINT ck_assets_hash CHECK (hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_assets_size CHECK (width > 0 AND height > 0 AND fallback_width > 0),
    CONSTRAINT ck_assets_widths CHECK (cardinality(widths) > 0)
);

-- An address a picture comes from, and the queue of those to fetch. Two addresses can lead to the same asset.
CREATE TABLE media.sources (
    id              uuid        NOT NULL,
    url             text        NOT NULL,
    status          text        NOT NULL CHECK (status IN ('PENDING', 'READY', 'REJECTED')),
    -- How often a worker has taken it, the running attempt included
    attempts        integer     NOT NULL,
    -- Why the last attempt failed
    reason          text,
    -- While a worker has it, the end of the lease
    next_attempt_at timestamptz NOT NULL,
    -- A worker has it until then. One that stopped in the middle never gives it back, so the time decides
    leased_until    timestamptz,
    asset_hash      text REFERENCES media.assets (hash),
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_sources_url UNIQUE (url),
    CONSTRAINT ck_sources_asset CHECK ((status = 'READY') = (asset_hash IS NOT NULL)),
    CONSTRAINT ck_sources_lease CHECK (leased_until IS NULL OR status = 'PENDING')
);

CREATE INDEX idx_sources_pending ON media.sources (next_attempt_at, id) WHERE status = 'PENDING';

-- Pictures that are ready while the pages that show them do not know it yet. A table of its own, because announcing must not
-- lock rows of sources: building a page holds on to those after it has locked its product, and taking the two locks the
-- other way round would end in a deadlock.
CREATE TABLE media.unannounced (
    source_id uuid NOT NULL REFERENCES media.sources (id),
    PRIMARY KEY (source_id)
);
