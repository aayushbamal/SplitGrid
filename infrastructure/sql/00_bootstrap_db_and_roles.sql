-- Bootstrap script run ONCE as YugabyteDB superuser (yugabyte) on an isolated lab cluster.
-- Supply passwords via ysqlsh -v flags (never commit real passwords):
--   ysqlsh -v owner_pw="..." -v setup_pw="..." -v app_pw="..." -f 00_bootstrap_db_and_roles.sql
-- Uses \gexec outside dollar-quoting so psql/ysqlsh variable interpolation works safely.

SELECT format('CREATE ROLE sg_owner LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', :'owner_pw')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sg_owner')\gexec

SELECT format('CREATE ROLE sg_setup LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', :'setup_pw')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sg_setup')\gexec

SELECT format('CREATE ROLE sg_app LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', :'app_pw')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sg_app')\gexec

SELECT 'CREATE DATABASE splitgrid OWNER sg_owner'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'splitgrid')\gexec

\connect splitgrid

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
REVOKE ALL ON DATABASE splitgrid FROM PUBLIC;

ALTER SCHEMA public OWNER TO sg_owner;
-- YugabyteDB 2024.2 compatibility: allow one-shot Flyway sg_owner migration to proceed without PG advisory locks.
-- Runtime role sg_app never holds this setting and never runs migrations.
ALTER ROLE sg_owner SET yb_silence_advisory_locks_not_supported_error = on;
GRANT CONNECT ON DATABASE splitgrid TO sg_owner, sg_setup, sg_app;
GRANT USAGE, CREATE ON SCHEMA public TO sg_owner;
GRANT USAGE ON SCHEMA public TO sg_setup, sg_app;
