-- Run with an authorized role administrator, in the target database.
-- Fresh staging only. A pre-existing role or schema aborts the transaction.
BEGIN;
CREATE ROLE learnspace_staging_owner NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
-- Spring connects directly as this least-privilege role. Set its password
-- separately with interactive `psql \password`; never store one in this file.
CREATE ROLE learnspace_staging_runtime LOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
CREATE ROLE learnspace_staging_diagnostics NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

CREATE SCHEMA learnspace_staging AUTHORIZATION learnspace_staging_owner;
REVOKE ALL ON SCHEMA learnspace_staging FROM PUBLIC, anon, authenticated;
ALTER ROLE learnspace_staging_owner SET search_path TO learnspace_staging, extensions;
ALTER ROLE learnspace_staging_runtime SET search_path TO learnspace_staging, extensions;
ALTER ROLE learnspace_staging_diagnostics SET search_path TO learnspace_staging;
GRANT USAGE ON SCHEMA extensions TO learnspace_staging_owner, learnspace_staging_runtime;

-- V1 uses CREATE EXTENSION IF NOT EXISTS. Provision it in extensions separately
-- before running Flyway. Never allow the migration account to install an extension.
DO $check$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_extension e JOIN pg_namespace n ON n.oid = e.extnamespace
        WHERE e.extname = 'uuid-ossp' AND n.nspname = 'extensions'
    ) THEN
        RAISE EXCEPTION 'Install or verify uuid-ossp in extensions before staging setup';
    END IF;
END
$check$;

DO $verify_role_policy$
BEGIN
    IF NOT (SELECT rolcanlogin FROM pg_roles WHERE rolname = 'learnspace_staging_runtime')
       OR (SELECT rolcanlogin FROM pg_roles WHERE rolname = 'learnspace_staging_owner')
       OR (SELECT rolcanlogin FROM pg_roles WHERE rolname = 'learnspace_staging_diagnostics') THEN
        RAISE EXCEPTION 'Staging login policy mismatch: runtime must LOGIN; owner and diagnostics must NOLOGIN';
    END IF;
END
$verify_role_policy$;
COMMIT;
