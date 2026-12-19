-- Runs as the migrator role (it owns every schema). The app role only receives DML privileges, set up here.

-- Trigram matching for the PostgreSQL search fallback and admin search on normalised search keys.
-- Installed in public on purpose: without SCHEMA it would land in platform (Flyway's default schema), which is not on
-- the app role's search_path, so similarity() and the % operator would not resolve in application queries.
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;

-- Foundation schemas are created by Flyway (spring.flyway.schemas); grant the app role DML on whatever the migrator creates later.
GRANT USAGE ON SCHEMA platform TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA platform GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA platform GRANT USAGE, SELECT ON SEQUENCES TO ${app_role};

GRANT USAGE ON SCHEMA identity TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA identity GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA identity GRANT USAGE, SELECT ON SEQUENCES TO ${app_role};

GRANT USAGE ON SCHEMA jobrunr TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA jobrunr GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA jobrunr GRANT USAGE, SELECT ON SEQUENCES TO ${app_role};

-- The history table is created before this migration runs, so default privileges do not cover it.
-- The app role reads it at startup (flyway validate) and never writes to it.
GRANT SELECT ON platform.flyway_schema_history TO ${app_role};
