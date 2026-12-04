# Rollback guide

Keep the existing Express service and Vercel deployment. Before cutover record both artifact identifiers and test the prior backend against a separately restored snapshot. Select an earlier Java image only after confirming Flyway and write compatibility. Restore Vercel traffic to the prior verified artifact if necessary. Preserve database and object writes, account for records created after cutover, and require separate authorization before any production restoration. Render Free documents rollback to the two previous deployments. Retain independent immutable build identifiers and backups. [Render Free](https://render.com/docs/free)

A monitoring rollback does not erase imported records. Review and preserve the import batch identifiers and source archive, and verify that the target release can read the PostgreSQL log rows and stored bytes.

If a release rollback is required after credential rotation, update the rollback artifact to use the current authorized credentials. Never restore a disclosed database or JWT credential.
