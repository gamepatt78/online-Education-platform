# Learnspace staging attachment rehearsal

## Current gate

**Hosted attachment API rehearsal and cleanup: PASS, operator-reported.** The operator confirmed that the database-only transaction committed and its read-only postcondition returned zero for users, assignment work, attachment metadata, enrollments, assignment, and course. The exact private Storage object was deleted earlier, and authorized readback confirmed its absence; do not contact Storage again for this cleanup. The operator-reported role audit lists owner and diagnostics as `NOLOGIN` and runtime as `LOGIN`; this session did not independently reconnect. The reviewed release worktree is on `codex/learnspace-render-release` at base commit `f2c8a4350a3dee8004c0416e289b2de98b2e8b16`. The operator reports that the supported initializer created administrator ID `1` in `learnspace_staging`. This session inspected the operator-generated sanitized API results, but did not make authenticated HTTP requests or independently query Supabase.

The operator-run rehearsal created teacher `2`, students `3` and `4`, course `1`, and assignment `1` under marker `ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c`. The result file records successful authorized upload/download, PostgreSQL readback, anonymous rejection, cross-student rejection, and matching SHA-256 values. The separate read-only audit returned attachment object UUID `728bbf4d-73b9-443b-a426-2885de3a3983`. An earlier cleanup attempt stopped after PostgreSQL password authentication failed; a later database-only recovery succeeded with the zero-residual postcondition reported above. No Storage operation was repeated.

The Spring application has no administrator-creation endpoint or startup seeder. `/api/auth/register` always assigns `student`, even if a request includes a `role` field. `/api/auth/register-teacher` creates an inactive teacher. `/api/admin/login` only authenticates an existing administrator. The legacy `server/scripts/reset-admin-password.js` resets exactly one existing administrator and is not an initializer; it is not part of this Java staging procedure. Do not rely on older reports that claim a default admin exists.

Do not bypass registration restrictions or create an admin through the public registration APIs. The one-shot Java initializer in `springboot-backend/src/main/java/com/learnspace/backend/bootstrap/` reportedly completed against hosted staging and created admin ID `1`; **do not rerun it**. It starts a minimal non-web Spring context, excludes JPA and Flyway auto-configuration, uses the staging runtime JDBC identity, and refuses unless `current_schema()` is `learnspace_staging` and `current_user` is `learnspace_staging_runtime`. Its transactional insert uses an advisory lock, prevents duplicates, accepts only the synthetic `.admin@example.invalid` address format, and prompts using `Console.readPassword`. It has no HTTP endpoint and performs no migration. The hosted result is operator-reported; the local packaged JAR test independently verified the no-echo prompts and absence of password text in captured output.

The standalone context previously excluded Hibernate JPA auto-configuration but not Spring Data's separate repository auto-configuration. That auto-configuration discovered `UserRepository` and required an `entityManagerFactory`; the initializer now excludes `JpaRepositoriesAutoConfiguration` as well. The normal application still uses its existing JPA configuration. Full `mvn package` passed with 51 tests, 0 failures, and 16 environment-dependent skips. The rebuilt executable JAR has SHA-256 `FECB9AA9D9954D2CFCA51760E53851A2466EBE802D87F31BDC7B36C0E96C273C`.

The actual packaged JAR was then started against a disposable PostgreSQL 17 database with the required role and schema. An expect/PTTY check matched the email, password, and confirmation prompts, allowed the local initializer to create one synthetic record, verified the password was absent from captured terminal output, and verified there was no Flyway history table or migration. The disposable container was removed. This test used no hosted credentials and made no hosted changes. The exact-ID cleanup SQL had also passed a separate local rehearsal; runtime DELETE remained false, and no hosted cleanup was run.

### Latest operator-run attachment result · 6 December 2026

The sanitized result file reports `PASS` against `http://127.0.0.1:18123`. It records administrator login and identity verification; teacher creation and approval; two student registrations; course creation, publication and enrollment; assignment creation; and PostgreSQL-backed readback. The upload returned HTTP 201; student and teacher downloads returned HTTP 200; anonymous access returned HTTP 401; cross-student access returned HTTP 404. Upload, student-download and teacher-download SHA-256 values all matched (`e5bf4c68df25ecaa19921d1be4a4c3a40b80c6f2d3b22048316d762e7769b7eb`). The local PDF was deleted.

The API output itself has `attachmentObjectKey=null`; the operator separately ran `SELECT object_key::text FROM learnspace_staging.assignment_attachments WHERE assignment_id = 1 AND student_id = 3;` and reported UUID `728bbf4d-73b9-443b-a426-2885de3a3983`. The same read-only audit confirmed `current_user=learnspace_staging_runtime`, database `postgres`, and schema `learnspace_staging`. It reports diagnostics and owner `NOLOGIN`, runtime `LOGIN`, all three roles without superuser/createdb/createrole/replication/bypassrls, and no unauthorized schema creation or non-staging access. The earlier bucket metadata check returned `public=false`; no fresh bucket metadata query was performed.

### Review-only execution procedure

The user confirmed that the exposed database password and other potentially exposed credentials were rotated and the staging configuration updated; no values were requested or reused. The operator reports the corrected hosted run authenticated through the Session Pooler with the project-suffixed username, resolved to `learnspace_staging_runtime` in `learnspace_staging`, used `sslmode=verify-full`, and created synthetic administrator ID `1`. This session did not independently verify the hosted result.

The corrected packaged JAR passed a disposable local PTY test: it reached both no-echo password prompts, created one local synthetic administrator, and the test verified the password did not appear in terminal output. For a hosted run, use the Supabase Session Pooler username with its `.project-ref` suffix; the server-side identity must still resolve to `learnspace_staging_runtime`. The manual preflight must verify `current_schema() = learnspace_staging` and TLS certificate/hostname verification before launching the JAR. Keep the password in the local process environment only; do not put credentials in the command, shell history, source files, or logs. Do not reuse any exposed password or use production credentials. The command accepts no other arguments:

    Set-Location .\springboot-backend
    $jar = (Resolve-Path .\target\learnspace-backend.jar).Path
    (Get-FileHash $jar -Algorithm SHA256).Hash
    java -jar $jar --run-staging-admin-bootstrap

The current reviewed local initializer JAR SHA-256 is `FECB9AA9D9954D2CFCA51760E53851A2466EBE802D87F31BDC7B36C0E96C273C`. Compare the displayed hash before invocation. Supply the Supabase Session Pooler username with its `.project-ref` suffix in `DATABASE_USERNAME`; the database session must resolve to `current_user=learnspace_staging_runtime`. The full credential-safe PowerShell preflight and launch sequence should prompt locally and verify the actual role, schema, and TLS before invoking this command.

The database credentials above are connection configuration, not the administrator password. The initializer prompts for the run-specific synthetic email and a new password twice without echo. Do not pipe or redirect input, run from an IDE console without `System.console()`, or pass secret values as JVM/system properties. If an administrator already exists, it makes no changes and prints no account details. No Flyway migrations run in this mode.

## Post-run cleanup and role gate

The API rehearsal has already created the synthetic records above. Do not rerun it or create additional records. The Storage object deletion is complete and must not be repeated. The operator confirmed the exact-ID database transaction committed and the read-only postcondition returned zero for all six residue checks. The runtime role must not receive `DELETE`.

The exact cleanup parameters for `deploy/supabase-staging-synthetic-cleanup.sql` are: marker `ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c`; administrator `1`; teacher `2`; students `3` and `4`; course `1`; assignment `1`; attachment UUID `728bbf4d-73b9-443b-a426-2885de3a3983`. The transaction verifies the marker, identities, attachment association, and cleanup postconditions, and rolls back on a mismatch. The database-only recovery helper's read-only identity/count query and the original transaction/postcondition were rehearsed against disposable PostgreSQL 17; expected synthetic counts were confirmed and final residual counts were zero. This was local only. Never delete directly from `storage.objects`.

To obtain the UUID and current role states without installing a local PostgreSQL client, run this from a separate interactive PowerShell terminal. `psql -W` prompts locally without echo; do not paste the password into chat or a command. Both mounted SQL files are read-only:

    $release = 'C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435'
    $ca = 'C:\Users\rainc\.config\learnspace\supabase-ca.crt'
    $keyQuery = 'C:\Users\rainc\AppData\Local\Temp\ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c-attachment-key-read-only.sql'
    $roleAudit = Join-Path $release 'deploy\supabase-staging-audit.sql'
    docker run --rm -it `
      --mount "type=bind,source=$ca,target=/run/secrets/supabase-ca.crt,readonly" `
      --mount "type=bind,source=$keyQuery,target=/tmp/attachment-key.sql,readonly" `
      --mount "type=bind,source=$roleAudit,target=/tmp/role-audit.sql,readonly" `
      --env PGSSLMODE=verify-full `
      --env PGSSLROOTCERT=/run/secrets/supabase-ca.crt `
      postgres:17-alpine `
      psql -X -v ON_ERROR_STOP=1 -W `
        -h aws-0-ap-southeast-2.pooler.supabase.com `
        -p 5432 `
        -U learnspace_staging_runtime.gllmcfchozsshhpwntpe `
        -d postgres `
        -f /tmp/attachment-key.sql `
        -f /tmp/role-audit.sql

Share only the returned object UUID and the `rolname`/`rolcanlogin` results for the three staging roles. Do not share the password or any credential. A missing row, unexpected object UUID count, wrong database role, or TLS failure is a stop condition.

The operator-run read-only role audit reports `learnspace_staging_owner` and `learnspace_staging_diagnostics` as `NOLOGIN`, and `learnspace_staging_runtime` as `LOGIN`, with no elevated role attributes or unauthorized grants. No role changes are needed; do not run `deploy/supabase-staging-role-finalize.sql`. Database-only recovery is complete. The operator confirmed zero synthetic database residues, and the exact Storage object is reported absent.

### Original combined helper (do not rerun)

The operator already ran `deploy/learnspace-staging-synthetic-cleanup.ps1`. Its database preflight returned `1`, its Storage API deletion succeeded, and authorized readback found the exact object absent. Its later PostgreSQL connection failed password authentication before SQL cleanup. **Do not rerun this combined helper:** it would attempt the Storage deletion again.

### Database-only recovery (no Storage operation)

`deploy/learnspace-staging-database-cleanup-recovery.ps1` has no Storage URL, key, or Storage API calls. It prompts for the authorized database administrator username, then uses `psql -W` for a no-echo password prompt. Both connections use the mounted Supabase CA and `PGSSLMODE=verify-full`. The first connection runs a read-only query that displays database/schema/effective role/session role and exact counts for the four marked users, course, assignment, two enrollments, the first student's submission and attachment metadata, and the second student's zero submission/attachment. It stops unless all values match the expected synthetic scope. The operator must then type the exact marker before the helper invokes the existing transaction with its original marker and ID safeguards. A final read-only query must return `0|0|0|0|0|0` for users, work, attachment metadata, enrollments, assignment, and course. No role grant, role login change, password reset, migration, or Storage action is performed.

Run only in an interactive PowerShell 5.1 terminal with Docker available, using the authorized PostgreSQL administrator credentials. The failed `postgres` password is not embedded or reused; enter the correct authorized password only at the local `psql -W` prompts. The helper asks for a password for both the read-only preflight and cleanup connection:

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File "C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435\deploy\learnspace-staging-database-cleanup-recovery.ps1" -ApproveDatabaseCleanup

No broad delete, cascade, table reset, repeated hosted migration, or runtime-role privilege change is permitted.

## Authorized test sequence

The following is the reviewed runbook for the operator-run rehearsal already completed above; do not rerun it with the existing marker. This session previously confirmed readiness HTTP 200, anonymous attachment HTTP 401, `FLYWAY_ENABLED=false`, profile `prod`, `LEARNSPACE_REQUIRE_POSTGRES_ONLY=true`, and PostgreSQL persistence flags. Current hosted role login states remain unverified. Use a local interactive terminal for any future credential prompt. Keep tokens in process memory, redact HTTP bodies and exception details, and never print authorization headers.

The PowerShell 5.1 script `deploy/learnspace-staging-api-rehearsal.ps1` implements the routes and payloads below. It checks registration is already open and refuses to change that platform setting; it refuses to overwrite a prior result for the fixed marker. It creates a valid temporary PDF, records only synthetic IDs, HTTP codes and hashes in `%TEMP%`, and deletes the local PDF afterward. It does not record passwords/JWTs or execute hosted cleanup. The operator already ran it; the invocation is retained for reference and must not be repeated with this marker:

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File "C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435\deploy\learnspace-staging-api-rehearsal.ps1"

The Java attachment controller does not return the generated `object_key`; the operator later retrieved the exact UUID using the prepared read-only SQL query. Do not rerun the API rehearsal or Storage deletion. The database-only recovery has completed. The helper is retained as historical evidence.

1. Log in to the dedicated synthetic staging administrator at `POST /api/admin/login`.
2. Register a synthetic teacher with `POST /api/auth/register-teacher`. Confirm it is inactive, then activate only that returned ID with `POST /api/admin/teachers/toggle-status`.
3. Log in the teacher through `POST /api/auth/login`. Create the marked course at `POST /api/teachers/courses` with title `<marker> course`; publish that exact course with `PUT /api/admin/courses/{courseId}/status`.
4. Register and log in two synthetic students through `POST /api/auth/register` and `POST /api/auth/login`. Enroll each via `POST /api/students/enroll` with `{"courseId": courseId}`.
5. Have the teacher create one assignment for that course using `POST /api/teachers/assignments`, with title `<marker> assignment` and a future deadline. Before upload, verify both students' `GET /api/students/assignment-work` responses contain no row for the assignment and verify the corresponding database lookup returns no work or attachment rows.
6. Submit a small synthetic PDF from student one using multipart `POST /api/students/assignments/{assignmentId}/submissions`. Keep the test bytes in memory and compute their SHA-256 before upload.
7. Download the same attachment as student one from `GET /api/students/assignments/{assignmentId}/attachment`; compare the response bytes' SHA-256 to the upload digest.
8. Request that student one's attachment as student two through `GET /api/students/assignments/{assignmentId}/attachment`; expect 404. Also request the teacher-only attachment route with student two's token; expect 403. Confirm an anonymous attachment request returns 401.
9. Historical procedure only: the API run and exact-ID review have already completed. The Storage object is already reported absent. Do not execute this combined sequence again; the database-only recovery has already supplied the zero-residual check.
10. The role audit reported diagnostics and migration owner as `NOLOGIN`, and runtime as `LOGIN` without elevated or unauthorized privileges. Leave the roles unchanged.

Use the route contracts in `springboot-backend/README.md`. Do not use production accounts, production tokens, or real learner data.
