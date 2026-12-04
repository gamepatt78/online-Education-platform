# Learnspace public deployment

Vercel Hobby serves the existing static frontend. Its API rewrites connect to a Java 21 Spring Boot Docker web service on Render Free. Supabase Free provides PostgreSQL and is the target for private object storage. Minikube and Kubernetes remain local. The target cost is ₹0/month within the plans' included usage. Check the workspace allowance before enabling the service. There is no public Java deployment approval or verified backend URL in this workspace.

- [Render service settings and deployment gates](RENDER_DEPLOYMENT.md)
- [Vercel preview and cutover](VERCEL_DEPLOYMENT.md)
- [Supabase setup and credential handling](SUPABASE_SETUP.md)
- [Test evidence](TEST_RESULTS.md)
- [Backups](BACKUP_AND_RESTORE.md) and [rollback](ROLLBACK_GUIDE.md)

Render Free provides 750 runtime hours per workspace each calendar month. An idle service sleeps after about 15 minutes, with a typical wake of about one minute. Its filesystem is ephemeral. Bandwidth and build usage also have workspace quotas. Without a payment method, quota exhaustion can suspend service or block builds. High external traffic can trigger suspension. Use the free service for a low-traffic staging or portfolio workload once gates pass. [Render Free documentation](https://render.com/docs/free)

Render staging, public demonstration and production are **NOT READY**. Unfinished official exams, assignment submissions, historical monitoring migration, persistent uploads, credential rotation, hosted database verification and backup reconciliation remain release blockers.

See [migration status](MIGRATION_REPORT.md) and [Supabase TLS evidence](SUPABASE_SETUP.md) for the current monitoring importer and certificate checks. Hosted staging remains blocked on application parity, authorized credentials, permissions and publication.

## Prepared release inputs

The blank-secret [Render environment file](../deploy/render-staging.env.example), [staging grants](../deploy/supabase-staging-grants.sql) and reviewed Render settings are ready for an authorized staging operator. Keep the PostgreSQL server identity verified with the Supabase CA. The exact pooled username and schema owner depend on authorized staging role provisioning. Public preview and cutover remain gated.
