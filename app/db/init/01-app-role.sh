#!/bin/sh
# The backend must not connect as the superuser POSTGRES_USER: superusers bypass row-level security even with FORCE (ADR 0016).
# It connects as workwheels_app, which can read and write rows but not change the schema; Flyway keeps migrating as POSTGRES_USER.
set -e
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" <<SQL
CREATE ROLE workwheels_app LOGIN NOSUPERUSER NOBYPASSRLS PASSWORD '$POSTGRES_PASSWORD';
GRANT USAGE ON SCHEMA public TO workwheels_app;
ALTER DEFAULT PRIVILEGES FOR ROLE $POSTGRES_USER IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO workwheels_app;
SQL
