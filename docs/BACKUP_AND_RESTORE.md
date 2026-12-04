# Backup and restore

Production backup access and restoration have not been authorized. For an authorized rehearsal, establish a consistent export window, create a PostgreSQL custom-format dump, export legacy JSON and private objects, record digests and access controls, and keep the artifacts outside Git. Capture candidate and previous artifact identifiers. Restore SQL into an isolated authorized target using pg_restore --single-transaction --exit-on-error. Restore objects to private isolated buckets. Compare account identities, workbook record totals, ownership, associations and file digests. Run read-only account reconciliation first, then dry-run and repeat-apply synthetic migration fixtures. Preserve source exports and report discrepancies before cutover.

For historical monitoring rehearsal, keep the original image archive and exam_logs.json together. Run the [monitoring importer](MIGRATION_REPORT.md) against the isolated restore first and preserve its aggregate and conflict reports.

Resolve any historical credential exposure before restoring a production backup into a staging environment. Keep private objects and JSON exports outside Git, and retire legacy password reset tokens through the approved production account procedure. [Security review](SECURITY_AUDIT_REPORT.md)
