-- Dev/test bootstrap: the migrator owns the database and every schema; the app role only gets DML.
CREATE ROLE oks_migrator LOGIN PASSWORD 'oks_migrator';
CREATE ROLE oks_app LOGIN PASSWORD 'oks_app';
ALTER DATABASE oks OWNER TO oks_migrator;
GRANT CONNECT ON DATABASE oks TO oks_app;
