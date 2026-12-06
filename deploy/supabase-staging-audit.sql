-- Read-only metadata audit. Run as an authorized database administrator before setup,
-- then repeat as the restricted diagnostics/runtime role after grants are applied.
BEGIN READ ONLY;
SELECT current_user, current_database(), current_schema();

SELECT rolname, rolcanlogin, rolsuper, rolcreatedb, rolcreaterole, rolreplication, rolbypassrls
FROM pg_roles
WHERE rolname IN (
    'learnspace_staging_owner',
    'learnspace_staging_runtime',
    'learnspace_staging_diagnostics'
)
ORDER BY rolname;

SELECT to_regclass('learnspace_staging.flyway_schema_history') AS flyway_history;
SELECT name, COALESCE(has_schema_privilege(current_user, n.oid, 'CREATE'), false) AS may_create
FROM (VALUES ('learnspace_staging'), ('public')) AS schemas(name)
LEFT JOIN pg_namespace n ON n.nspname = schemas.name;
SELECT has_database_privilege(current_user, current_database(), 'CREATE') AS may_create_schema;

-- Rows here require review. These checks include inherited and PUBLIC access.
SELECT r.rolname AS reachable_role
FROM pg_roles r WHERE r.rolname <> current_user AND pg_has_role(current_user, r.oid, 'MEMBER');

SELECT n.nspname AS schema_name, c.relname AS relation
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname NOT IN ('learnspace_staging', 'extensions', 'information_schema')
  AND n.nspname NOT LIKE 'pg_%'
  AND c.relkind IN ('r', 'p', 'v', 'm', 'f')
  AND has_schema_privilege(current_user, n.oid, 'USAGE')
  AND (has_table_privilege(current_user, c.oid, 'SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER')
       OR has_any_column_privilege(current_user, c.oid, 'SELECT, INSERT, UPDATE, REFERENCES'))
ORDER BY 1, 2;

SELECT nspname AS creatable_schema FROM pg_namespace
WHERE nspname NOT LIKE 'pg_%' AND has_schema_privilege(current_user, oid, 'CREATE')
ORDER BY 1;

SELECT n.nspname AS schema_name, p.proname AS security_definer_function
FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
WHERE p.prosecdef AND n.nspname NOT IN ('learnspace_staging', 'extensions', 'information_schema')
  AND n.nspname NOT LIKE 'pg_%'
  AND has_schema_privilege(current_user, n.oid, 'USAGE')
  AND has_function_privilege(current_user, p.oid, 'EXECUTE')
ORDER BY 1, 2;

SELECT schemaname, tablename, policyname, roles, cmd
FROM pg_policies WHERE schemaname = 'learnspace_staging' ORDER BY tablename, policyname;
ROLLBACK;
