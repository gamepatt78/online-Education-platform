-- Run only after the approved staging attachment test and exact-ID cleanup.
-- Requires a separately approved database role administrator.
-- This does not enable migration-owner login or grant runtime DELETE.
BEGIN;

DO $preflight$
BEGIN
    IF current_user IN (
        'learnspace_staging_runtime',
        'learnspace_staging_diagnostics',
        'learnspace_staging_owner'
    ) THEN
        RAISE EXCEPTION 'Use an independently authorized staging role administrator';
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = 'learnspace_staging')
       OR NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'learnspace_staging_owner')
       OR NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'learnspace_staging_runtime')
       OR NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'learnspace_staging_diagnostics') THEN
        RAISE EXCEPTION 'Expected staging schema or role is missing';
    END IF;

    IF (SELECT count(*) FROM learnspace_staging.flyway_schema_history) <> 15
       OR EXISTS (
           SELECT 1 FROM learnspace_staging.flyway_schema_history WHERE NOT success
       ) THEN
        RAISE EXCEPTION 'Expected 15 successful staging migrations';
    END IF;

    IF has_schema_privilege('learnspace_staging_runtime', 'learnspace_staging', 'CREATE')
       OR has_table_privilege('learnspace_staging_runtime', 'learnspace_staging.users', 'DELETE')
       OR has_table_privilege('learnspace_staging_runtime', 'learnspace_staging.assignment_work', 'DELETE')
       OR has_table_privilege('learnspace_staging_runtime', 'learnspace_staging.assignment_attachments', 'DELETE') THEN
        RAISE EXCEPTION 'Runtime role has an unexpected privilege; refusing role finalization';
    END IF;
END
$preflight$;

ALTER ROLE learnspace_staging_diagnostics NOLOGIN;
ALTER ROLE learnspace_staging_owner NOLOGIN;

DO $verify$
BEGIN
    IF NOT (SELECT rolcanlogin FROM pg_roles WHERE rolname = 'learnspace_staging_runtime')
       OR (SELECT rolcanlogin FROM pg_roles WHERE rolname = 'learnspace_staging_diagnostics')
       OR (SELECT rolcanlogin FROM pg_roles WHERE rolname = 'learnspace_staging_owner') THEN
        RAISE EXCEPTION 'Staging login policy verification failed';
    END IF;
END
$verify$;

COMMIT;
