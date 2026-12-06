# Learnspace production-readiness audit

**3 December 2026 · NOT READY TO REDEPLOY**

Keep Express as the production frontend and API. The Spring Boot JAR starts successfully against PostgreSQL 18.7 and is suitable for an isolated staging service. Production traffic should stay on Express until the data, security, and rollback gates below are cleared. All database and application writes for this audit targeted synthetic data in a new loopback PostgreSQL cluster and temporary JSON directories. No production records, Render settings, Git index entries, remote refs, or deployed services were changed.

## Workspace and implementation

The checkout was on `feature/complete-lms-and-readme` at `da6d2a0`, with extensive staged and unstaged changes. The Spring backend was untracked, `node_modules` and legacy data files were staged for removal, and teacher assets were undergoing a case-only rename. Validate the exact eventual commit on a case-sensitive Linux filesystem before delivery. Windows tests can miss path casing mismatches. No Render blueprint was present. The tracked monitor artifacts and the historical commit that contained `.env` need review before publishing another build. Confirm and rotate any previously committed live credentials, and restrict existing monitor data to authorized storage.

- Express now exposes `/api/ready`. It returns 200 after a successful PostgreSQL query and 503 when the query cannot run. The existing `/api/health` response still supports the admin UI and can return 200 in JSON fallback mode. The readiness endpoint only checks PostgreSQL connectivity.
- Express preserves the existing duplicate-email response when racing registrations collide in PostgreSQL or the single-process JSON store. The test verifies that one account succeeds and one returns 400.
- Both backends use a populated legacy student email as the ownership identifier, with numeric-ID matching for rows without an email. This prevents a reused ID from granting access to a row with a different owner email while preserving access for email-matched records after ID remapping. Reconcile stale and conflicting emails before rollout.
- Spring now serializes PostgreSQL monitoring timestamps in the same UTC millisecond format as Express. The lockfile received compatible dependency updates, and the offline terms converter dependency moved to `devDependencies`. The Express regression suite passed using the clean production-only install. The Flask monitor tests now clean their temp directory safely even if setup fails.

## Executed checks

| Check | Passed | Failed | Scope |
|---|---:|---:|---|
| Maven `clean verify` on JDK 21 with PostgreSQL tests enabled | 39 | 0 | Includes 12 actual PostgreSQL tests, zero skipped. Packaged executable JAR and started it against the isolated database. |
| `npm test` after `npm ci --omit=dev` | 3 scripts | 0 | Date normalization across three time zones, Express HTTP/auth/storage regression, and development proxy behavior. The scripts use fail-fast assertions and have no individual test count. |
| Legacy Node API test entry point | 1 script | 0 | Runs the same Express API suite. |
| Node unit, integration, and E2E placeholders | 3 scripts | 0 | Each executed successfully and contains a trivial assertion. Excluded from workflow coverage. |
| Flask monitor authorization | 3 | 0 | Final run used isolated Flask dependencies and SQLite. The initial run had three setup errors because Flask-Cors was missing. |
| Paired Express and Spring HTTP contracts | 56 | 0 | One scenario per shared route pattern. Compared status and canonicalized JSON including validation and missing-resource responses. Excluded generated token values and `updated_at`. Verified token signatures separately. |
| Protected route authorization in the paired matrix | 184 | 0 | 46 protected patterns on two backends, each tested with missing credentials and with the wrong role. |
| Multi-role API workflow through the Spring development proxy | 36 | 0 | Final run against separate synthetic accounts and fixtures. The first run sent an incomplete attendance payload, which both implementations are designed to reject. The rerun used the documented payload. |
| Chromium through the Spring development proxy | 20 | 0 | Three role logins and 17 page loads. No same-origin response failures or uncaught JavaScript errors on those pages. Teacher home loads a static portal and does not call the teacher dashboard API. |
| Migration apply, rerun, and rollback probe | 3 | 0 | Applied `001` and `002`, reran and saw both skipped, and injected a failing migration only in a temporary copy. The failure rolled back its DDL and created no migration ledger entry. |
| Live service smoke assertions | 7 | 0 | Express readiness, Spring Actuator, preflight on both services, JWT acceptance in both directions, and Express concurrent registration against PostgreSQL with one SQL row and one JSON row. |

The paired matrix covers all shared HTTP method/path patterns with one request scenario per pattern. The [API compatibility inventory](../springboot-backend/docs/API_COMPATIBILITY.md) lists routes, roles, storage, and implementation status. Full success and boundary-value parity remains open. Express has two operational endpoints with separate contracts. Static frontend delivery and redirects also remain on Express. The table counts only this audit's executions.

## Verified workflows and gaps

| Role | Verified | Remaining gap |
|---|---|---|
| Student | Registration, login, dashboard, published-course catalog, enrollment, duplicate rejection, progress readback, pending assignments, practice result storage and history, profile update, billing read, certificate issue and retrieval following synthetic completion | Assignment submission and student attendance history did not complete end to end. The payment page has no payment provider or webhook. Practice exam scores are browser-calculated and unverified. The certificate check used a temporary completion fixture. |
| Teacher | Registration, rejection before approval, admin approval, login, dashboard API, pending course creation, assignment publication, course roster, attendance write/read and reports | The question bank is browser-local. The official exam lifecycle, live proctor integration, and teacher attribution of student proctor events remain incomplete. |
| Administrator | Login, dashboard, teacher approval, student listing and deactivation, course publishing, reports, and settings | Full live operations and recovery rehearsal on a Linux staging instance remain open. |

Authentication uses database-backed account state in Spring. Both processes verified each other's locally issued JWTs with the same synthetic secret. Deactivation invalidated an existing student token in the role workflow. Express can use the JSON account mirror when PostgreSQL is unavailable or the email is missing in SQL. Reconcile JSON-only accounts, inactive states, roles, IDs, and password hashes before changing routing. Verify that the account used by each backend has the minimum grants needed. No production grants or credentials were available to verify.

## Release blockers

1. **Data integrity and durability.** PostgreSQL and JSON writes have no shared transaction. SQL success followed by JSON failure, or fallback writes during PostgreSQL outages, can diverge. Separate Render services cannot share a service disk. Use one writer and a verified persistent store, and rehearse reconciliation from a consistent snapshot. Review teacher ownership and attendance matching under ID conflicts as part of reconciliation. Also verify retention and authorization for monitor images. [Render persistent disks](https://render.com/docs/disks)
2. **Production schema and security.** The baseline SQL inserts accounts with a documented demo password, and the workspace includes edits to an already numbered baseline. The runner tracks filenames, so an edit to a previously applied baseline will never be replayed. Inventory the live schema, ledger and demo accounts via an approved read-only review. Keep applied history stable, use a reviewed additive migration for upgrades, and keep demo data out of production provisioning. Verify and rehearse backups on an isolated restore.
3. **Public deployment controls.** The clean runtime install and `npm audit --omit=dev` returned zero known advisories after compatible updates and excluding the offline PDF converter. The dev-only `html-pdf`/PhantomJS tree still reports 8 advisories, including 2 critical. Verify ingress rate limits, secret rotation, and monitoring policy in staging. Spring API docs are enabled by default.
4. **Release artifact and environment.** Verify the exact candidate Git tree, case-sensitive asset paths, Render service settings, internal DB connectivity, persistent disk layout and permissions, and rollback artifact. The Docker daemon was unavailable locally, so the image build and mount behavior were not executed. No connected Render dashboard was available to verify the active service configuration or secret presence.
5. **Feature acceptance.** Resolve or explicitly approve the product scope for live checkout, official examinations and proctoring, and unfinished student assignment/attendance workflows. The tested local development proxy refuses to run in production by design. A reviewed routing and traffic-switch plan with staging parity is required before putting Spring behind existing frontend URLs.

## Render build and startup

| Setting | Existing service candidate | Separate Spring staging candidate |
|---|---|---|
| Runtime and source | Node from repository root. Clean local install used Node 24.19.0 and npm 11.17.0. | Docker from `springboot-backend`, with build context there and its existing `Dockerfile`. Java 21, Maven 3.9.12. |
| Build and start | `npm ci --omit=dev`, then `npm start`, which runs `node server/server.js` and listens on Render's `PORT` on `0.0.0.0`. | CI gate `mvn -B clean verify` with isolated DB tests enabled. Dockerfile builds via `mvn -B -DskipTests package`, launches `java -XX:MaxRAMPercentage=75.0 -jar /app/app.jar` as UID 10001 and uses Render's `PORT`. |
| Required environment | `NODE_ENV=production`, a strong `JWT_SECRET`, internal `DATABASE_URL`, persistent `DATA_DIR`, and explicit `CORS_ORIGIN` for any cross-origin client. Keep `LEARNSPACE_SPRING_STUDENT_ORIGIN` unset. | `SPRING_DATASOURCE_URL` in `jdbc:postgresql://...` format, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, staging `JWT_SECRET`, `CORS_ORIGIN`, and `LEARNSPACE_LEGACY_DATA_DIR` pointing to its own staging data. Make the directory writable by the container UID. Disable public OpenAPI and Swagger in exposed staging if unused. |
| HTTP health | `/api/ready` for PostgreSQL-backed service readiness after staging verification. `/api/health` remains available for diagnostics. | `/actuator/health` checks the Spring application and database. Separately smoke-test mounted data and its write permissions. |

[Render web services](https://render.com/docs/web-services) · [Render health checks](https://render.com/docs/health-checks)

## Deployment and rollback after explicit approval

1. Record the active Render deploy ID, runtime and environment variable names, internal database reference, origins, disk mount and health path. Confirm that the previous build artifact is available. Confirm backup access without logging secret values.
2. Take a coordinated PostgreSQL backup and legacy JSON/monitor backup with writes paused or consistently snapshotted. Rehearse restore to an isolated database and directory. Compare row counts and normalized identities, duplicate accounts, active statuses, legacy-only records, and orphaned course relationships. Keep the current production database in place.
3. Stage the exact candidate on Linux. Repeat dependency checks, migrations on the restored copy, cross-role smoke tests, and service restart tests. Verify schema compatibility with the current and previous Express releases. Enable the PostgreSQL-backed health path only after confirming the expected behavior during an outage. Keep all staging writes isolated from production.
4. After approval and when release blockers are cleared, deploy the verified Express candidate first, keep one writer for shared datasets, and verify health, browser smoke, data counts, and error rates. A separate Spring release remains a staging step until its own routing, reconciliation, and rollback gates pass.
5. On regressions, pause affected writes and preserve the current data state. Roll back the application artifact to the recorded working deploy after checking it can read the current schema and JSON format. Render does not roll back persistent disk data with the application. Reconcile any writes since the cutover before considering restores. Never restore over the live database or disk as a routine application rollback. [Render rollbacks](https://render.com/docs/rollbacks)

## Follow-up release gate verification · 3 December 2026

| Deployment decision | Status | Evidence |
|---|---|---|
| Express production redeployment | **NOT READY** | Clean production dependency installation, Node startup, PostgreSQL outage recovery and regressions passed. The current Render service configuration, production snapshots, and final Linux release commit remain unverified. |
| Spring Boot staging deployment | **NOT READY** | The JDK 21 executable JAR ran with the new staging profile, PostgreSQL 18.7 and Actuator. Render mount ownership and the Docker image still need execution on Linux. |
| Spring Boot production cutover | **NOT READY** | Production account and dataset reconciliation, single-writer routing, replay and rollback against a current production restore, and outstanding user workflows remain open. Express remains the production service. |

### Fixes in this pass

- Fresh schema bootstraps no longer provision demo accounts. Existing migration-ledger rows are preserved, and running the revised baseline does not change accounts in a database that previously applied it. Review any historical demo identities on a read-only production snapshot before deciding how to handle them.
- The migration runner serializes concurrent execution with a session advisory lock. Run it over a direct PostgreSQL connection so the lock remains bound to its session. The application continues to start with Hibernate schema validation and disabled automatic Spring migrations.
- Express readiness probes the pool even after it becomes unavailable and updates the connection state after recovery. The test stopped only the synthetic PostgreSQL cluster and observed HTTP 503, then HTTP 200 after database restart without restarting Express. The existing JSON fallback behavior is still available.
- Express and Spring use the email on a teacher-owned record before considering a legacy ID, preventing a reused ID from silently conferring ownership. Attendance lookup similarly uses a supplied email before an ID. Legacy ID-only records retain compatibility.
- A case-sensitive inventory found seven teacher pages referencing the guidance stylesheet under the intended lowercase directory. After normalizing the directory name, the scan found zero mismatches among 611 local HTML script, stylesheet and image references. That check used Git index path casing for tracked files and the workspace for new files. The eventual release commit still needs Linux verification.
- The Spring staging profile uses explicitly supplied database, CORS and storage settings and disables the API documentation endpoints. It neither provisions a Render service nor changes the production deployment.

### Current execution results

| Check | Passed | Failed |
|---|---:|---:|
| Java 21 Maven clean verify with PostgreSQL enabled | 39 | 0 |
| PostgreSQL-backed Java tests included above | 12 | 0 |
| Express regression script entry points after clean production install | 3 | 0 |
| Python monitor tests | 3 | 0 |
| Node placeholder scripts, excluded from workflow coverage | 3 | 0 |
| Paired API scenarios on equivalent synthetic snapshots | 56 | 0 |
| Protected-route checks across both APIs | 184 | 0 |
| Multi-role Spring proxy workflow | 36 | 0 |
| Chromium login and page checks | 20 | 0 |
| Local case-sensitive HTML asset references | 611 | 0 |
| Concurrent migration runner test and absence of demo users | 1 | 0 |
| Reconciliation success, drift detection and restored identity checks | 3 | 0 |
| Readiness during PostgreSQL outage and after restart | 2 | 0 |
| Physical PostgreSQL restart from a cold copy with matched JSON checksum | 1 | 0 |

The first paired rerun had seven body differences because the Spring fixture retained a previous synthetic workflow and the Express fixture did not. After seeding both from the same synthetic starting snapshot, all 56 matched. The workflow run also covered payments as read-only billing, certificate issuance after fixture completion, and saved practice results. Student assignment submission and attendance-history APIs are absent. The official exam question bank and scoring workflow, payment provider and webhook, and live proctoring remain unimplemented or unverified. No live payment or proctoring result was simulated.

### Isolated reconciliation and recovery

1. Pause writes during a coordinated snapshot. Save PostgreSQL and JSON from the same point in time, along with monitor files only where policy allows it. Keep backups encrypted and access-controlled. Record the deployed Git revision, migration ledger, backup timestamp and file checksums separately.
2. Use a Render export or a PostgreSQL custom-format dump to restore into a newly provisioned isolated database. With libpq service aliases stored securely, a logical rehearsal can use `pg_dump --dbname=service=learnspace_snapshot_source --format=custom --file=learnspace.dump` and `pg_restore --dbname=service=learnspace_isolated_restore --exit-on-error --single-transaction --no-owner --no-privileges learnspace.dump`. The aliases must be checked before execution. Restore JSON to a separate empty directory and verify checksums. [Render PostgreSQL backup and recovery](https://render.com/docs/postgresql-backups)
3. Set `LEARNSPACE_RECONCILE_DATABASE_URL` to the isolated restore and `LEARNSPACE_RECONCILE_DATA_DIR` to its absolute JSON directory. Run `node server/scripts/reconcile-accounts.js`. Exit 0 means the checked fields agree, 2 means drift or missing schema prerequisites, and 1 means the check could not complete. The command runs a read-only transaction and emits aggregates only. It checks account IDs, normalized emails, roles, activation, duplicates, reused IDs and schema prerequisites. It leaves all rows and files untouched.
4. Resolve unmatched accounts and ID conflicts before reusing data. Then separately verify orphaned enrollment/course/assignment records, password compatibility, payments and notification ownership, and counts across the restored stores. Do not blindly import or overwrite rows. Save a reviewed mapping and rehearse its application on staging only.
5. For an application rollback, preserve newer database and JSON writes and restore the previous artifact only if its schema and file formats are compatible. Restore backups to new isolated targets first. Decide how to replay or merge post-snapshot writes before any future traffic switch.

This pass rehearsed a cold PostgreSQL 18.7 physical copy on a second loopback port, verified a JSON copy by checksum, and matched one synthetic account on the restored pair. Managed Render PITR, logical `pg_dump`/`pg_restore`, and a restore of actual production data were not exercised here. Production SQL and JSON remain unreconciled.

### Exact Render settings for the next approved rehearsal

- **Express service** uses Node from repository root, build `npm ci --omit=dev`, start `npm start`, HTTP health `/api/ready`, platform-provided `PORT`, `NODE_ENV=production`, `JWT_SECRET`, the direct internal `DATABASE_URL`, explicit `CORS_ORIGIN` for cross-origin clients, and `DATA_DIR` set to a backed-up persistent mount. Keep the development proxy unset. Confirm the existing service settings before changing anything. A disk has one service owner and affects deploy downtime. [Render health checks](https://render.com/docs/health-checks) · [Render persistent disks](https://render.com/docs/disks)
- **Spring staging service** uses Docker, root and build context `springboot-backend`, Dockerfile `Dockerfile`, its existing Java 21 image entry point, platform `PORT` and HTTP health `/actuator/health`. Set `SPRING_PROFILES_ACTIVE=staging`, `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, staging-only `JWT_SECRET`, `CORS_ORIGIN`, `LEARNSPACE_LEGACY_DATA_DIR`, and `LEARNSPACE_MONITOR_IMAGES_DIR`. Use an isolated staging database, JWT secret, and writable service-owned disk for UID 10001. Its legacy and image directories must be separate from Express production.
- **Database network and SSL** use an internal endpoint in the same Render region and account wherever available. External connections require TLS. If internal TLS is required, Render uses a self-signed internal certificate, so configure each driver according to its Render-supported SSL mode and verify the negotiated connection using `pg_stat_ssl` in staging. Do not use a transaction pooler for the migration runner. The Windows synthetic loopback runs did not validate hosted TLS. [Render PostgreSQL connection and TLS requirements](https://render.com/docs/postgresql-creating-connecting)
- **Release sequence** first build the exact candidate on Linux and smoke-test the image and disk mount. Rehearse restore and reconcile isolated copies. Verify the active Express service and rollback artifact. After explicit approval, redeploy Express first as a single writer. Keep Spring on isolated staging until its write ownership and production cutover are separately approved. Docker Desktop's engine was unavailable and the Ubuntu WSL runtime did not provide an executable Linux environment here. No release artifact was built on Linux and no deployment settings were changed.

## Final Express production deployment gate · 3 December 2026

**EXPRESS PRODUCTION — NOT READY TO REDEPLOY**

The Express snapshot passed native WSL2 Linux rehearsal. The live Render configuration, production account reconciliation, and rollback to the previous live Render build are unverified. All writes in this gate used isolated synthetic databases and JSON.

### Candidate identity

- Branch feature/complete-lms-and-readme. Base commit da6d2a043d53281722e36e036a924be4c896d2ce. Existing staged, unstaged and untracked files are part of the tested snapshot. The base commit does not identify the tested bytes. No release commit was created.
- Tested archive express-candidate.tar, 45,977,600 bytes, 406 files. SHA-256 a540274d89c47446d09335bd6b6439eda89606535018be995f1783a80f309d2d. The per-file manifest matched all 406 files after extraction. The local archive and manifest are in the audit directory under the Windows temporary folder named learnspace-final-36ff8e0e7b8841d18e3f2081c6df0881.
- The snapshot contains the required Express server, frontend, migrations and tests. It excludes secrets, workspace runtime JSON, SQLite databases, monitor artifacts and installed dependencies. Git still tracks 20 monitor artifact paths. Keep those files out of the release tree and handle required retention separately.
- Added the Node 24.22.1 repository pin and bounded Express SIGTERM/SIGINT shutdown. Ubuntu 26.04.1 LTS under WSL2 used Node 24.22.1, npm 11.19.1 and PostgreSQL 18.6. A clean production install added 139 modules and reported zero known npm advisories. No Windows-only runtime dependency was encountered. PostgreSQL tools were installed in the local Ubuntu environment for these checks.

### Executed checks

| Check | Passed | Failed |
|---|---:|---:|
| Express regression script entry points | 3 | 0 |
| Legacy Express API test entry point, repeating the HTTP suite | 1 | 0 |
| Node placeholder scripts, excluded from workflow coverage | 3 | 0 |
| PostgreSQL-backed Express multi-role workflow | 36 | 0 |
| Express missing-token and wrong-role authorization | 92 | 0 |
| Allowed and denied CORS preflight | 2 | 0 |
| Chromium role logins and page loads | 20 | 0 |
| Case-sensitive frontend references | 611 | 0 |
| Unique HTTP asset responses | 133 | 0 |
| Flask monitor authorization on Windows with isolated SQLite | 3 | 0 |

Windows Chromium exercised the Linux server. npm start used the specified PORT. Readiness returned 200, then 503 after stopping the test database, then 200 again on the same Express process. The npm entry point exited zero after SIGTERM. The server rejected a short JWT secret. An unprivileged user wrote to its mode 0700 DATA_DIR and read a saved course after restarting. The actual Render mount and runtime identity were outside the test.

Concurrent migrations applied both files once, and the fresh schema contained zero users. Reconciliation matched three initial and five restored SQL/JSON identities. Injected drift in a disposable JSON copy produced exit 2 and detected duplicate email and ID, ID reuse, role mismatch and activation mismatch. No production reconciliation was attempted.

The role workflow covered account registration and approval, catalog publishing, enrollment, assignment publication, teacher attendance, practice results, billing reads, certificates after synthetic completion, profile and deactivation. Student assignment submission and attendance history, official server-scored exams, live payments and live proctoring remain separate feature gaps.

### Rollback verification

A custom-format PostgreSQL dump was restored into another synthetic database with a single transaction. The JSON copy compared byte-for-byte. The restored pair reconciled cleanly, and exam and migration ledger rows remained readable. The candidate started against the restored database and JSON, and all three roles logged in and loaded their course endpoint. The base Git revision also authenticated against the restored schema using the candidate dependencies. That smoke test provides limited source compatibility evidence. The exact previous live Render artifact and its dependencies are unavailable, so its compatibility is unverified.

### Render configuration and exact next steps

| Setting | Reviewed requirement | Live Render |
|---|---|---|
| Candidate and root | Reviewed Express release commit, repository root | **UNVERIFIED** |
| Build | npm ci --omit=dev | **UNVERIFIED** |
| Start and port | npm start, bind to the platform PORT on 0.0.0.0 | **UNVERIFIED** |
| Runtime | Node 24.22.1 from .node-version. Check for higher-priority NODE_VERSION. | **UNVERIFIED** |
| HTTP health | /api/ready for readiness, /api/health for diagnostics | **UNVERIFIED** |
| PostgreSQL | Direct internal DATABASE_URL, same Render region and account. External connections require TLS. Verify actual driver settings and pg_stat_ssl on a staging connection. | **UNVERIFIED** |
| Environment | NODE_ENV=production, existing valid JWT_SECRET of at least 32 bytes, explicit allowed CORS_ORIGIN where required, development proxy unset | **UNVERIFIED** |
| Data directory | Absolute DATA_DIR on a persistent disk, writable by the runtime identity and backed up with the database. A single service owns writes. | **UNVERIFIED** |

[Render Node runtime selection](https://render.com/docs/node-version) · [Render health checks](https://render.com/docs/health-checks) · [Render PostgreSQL connection and TLS](https://render.com/docs/postgresql-creating-connecting) · [Render persistent disks](https://render.com/docs/disks)

1. Review one Express release commit. Exclude secrets, runtime JSON and monitor artifacts. Compare the committed runtime files to the tested manifest and rerun Linux verification on any differences. Preserve unrelated work.
2. Inspect the current Render service read-only. Record the env variable names, configured runtime and build/start/health commands, internal DB reference, persistent mount, current deploy ID and retained prior artifact. Confirm that a new build will use the reviewed commit.
3. Rehearse the exact previous artifact against an isolated restore. After separate authorization for a production-derived snapshot, reconcile the coordinated SQL and JSON copies read-only and resolve conflicts without an in-place overwrite. Verify hosted TLS and the staging mount permissions.
4. After the gates clear and explicit production approval is recorded, deploy the reviewed commit to the existing Express service. Use the documented migration procedure if schema changes are needed. Verify readiness, the three role logins, durable storage and error rates. Keep Spring outside the production route.
5. If rollback is needed, pause writes, preserve current SQL and JSON, and restore the verified earlier Render build only when it can read the current data. Keep backups and reconcile writes since the cutover before considering a data restore. [Render rollback behavior](https://render.com/docs/rollbacks)

No Git commit or push, Render change, deployment, or production database access occurred during this gate.

## Express release proposal and final gate recheck · 3 December 2026

**EXPRESS PRODUCTION — NOT READY TO REDEPLOY**

### Gate 1 · Exact candidate prepared for approval

- Base commit: da6d2a043d53281722e36e036a924be4c896d2ce on feature/complete-lms-and-readme.
- Proposed Git tree: e3d7955f920580c004d0c2ea829fc9cb5dffccb3. Proposed commit subject: Prepare verified Learnspace Express release. There is no candidate commit SHA because the user reserved commit approval. The tree was materialized with a separate temporary Git index. No development-branch or primary-index changes were made.
- Archive SHA-256: a540274d89c47446d09335bd6b6439eda89606535018be995f1783a80f309d2d. File manifest SHA-256: 938c57a029defd1c13c244b2b0ca47a7238512c8ce3dc5fa652ddfe086a54acb.
- The current Express scope had zero added, removed or modified files relative to the tested 406-file archive. Each proposed blob matched the archive manifest and had regular file mode 100644. The path and credential-pattern review found synthetic fixture matches only. This was a targeted pattern check. Git still contains excluded artifacts in its history.
- Relative to base HEAD, the dedicated Express tree adds 244 paths, changes 113, preserves 49 byte-for-byte and omits 5,385 paths outside the release scope. The proposal belongs on a dedicated Express release branch after approval. Applying it to the development branch would remove unrelated material. The full per-path review and exact proposal are in the local temporary folder learnspace-release-proposal-60d7d72bee764861aa563207c839bfcf. Runtime JSON, secrets, test databases, monitor captures, installed dependencies and unrelated development trees are excluded.

### Gate 2 · Live Render configuration unverified

The Render dashboard redirected to sign-in. No authorized connected Render tool or CLI session was available. The live Node runtime, build and start commands, health path, branch, commit, supplied port, database connection and TLS, JWT settings, CORS origins, persistent mount, and deployed artifact were all **UNVERIFIED**. The target values remain Node 24.22.1, npm ci --omit=dev, npm start, /api/ready, Render PORT, same-region internal PostgreSQL, approved origins and a persistent DATA_DIR. No values or settings were changed.

### Gate 3 · Synthetic rollback reproved

The previous live Render artifact and its commit could not be identified. No authorized production snapshot was provided or accessed. The current candidate restored five matching synthetic identities from a fresh PostgreSQL dump and byte-matched JSON backup, then authenticated student, teacher and administrator and read their course endpoints. A disposable copy correctly flagged duplicate and conflicting identities. The local base source logged in against the restored schema using the candidate dependencies. This is a limited compatibility check. Dump, restore and JSON copy/compare took 389 ms for this tiny fixture. Restored database and app startup, three-role checks and shutdown took a further 2.06 s wall time. These timings are specific to the local synthetic test and establish no production recovery-time objective.

### Final rerun

| Check | Passed | Failed |
|---|---:|---:|
| Express regression entry points on Ubuntu WSL2 | 3 | 0 |
| Legacy Express API test entry point | 1 | 0 |
| Node placeholder entry points, excluded from workflow coverage | 3 | 0 |
| PostgreSQL-backed multi-role workflow | 36 | 0 |
| Missing-token and wrong-role checks | 92 | 0 |
| CORS preflights | 2 | 0 |
| Chromium role logins and page loads against Linux | 20 | 0 |
| Case-sensitive frontend asset references | 611 | 0 |
| Unique HTTP asset responses | 133 | 0 |
| Role logins after synthetic restore | 3 | 0 |

Clean production install and npm audit succeeded with zero known advisories. Linux startup, concurrent migration with zero demo users, readiness 200 to 503 to 200 on one process, SIGTERM, weak JWT secret rejection and JSON persistence after restart all passed.

### Deployment sequence after separate approvals

1. Approve the proposed Express tree and commit subject, then create one commit on the dedicated release branch. Verify its tree ID and file manifest before any separately approved push.
2. Provide authorized read-only Render access or a redacted export of service settings and deployment history. Identify the actual previous working artifact and record the active service settings and database and disk requirements.
3. Authorize a securely handled, isolated production-derived PostgreSQL and JSON snapshot before any access. Restore to new test targets only. Reconcile identities, run the exact previous artifact against those targets, and time startup, recovery and three-role reads. Confirm staging TLS and disk ownership.
4. Once all gates pass and deployment is explicitly approved, use the existing Express service with npm ci --omit=dev, npm start and /api/ready. Apply only any reviewed additive migration that still needs to run. Verify health, role workflows, persistence and errors. On regression, preserve newer writes and roll back only to the verified compatible build.

No commit, push, deployment, production settings change or production data access occurred.

## Render production and Spring staging verification · 3 December 2026

| Target | Decision | Blocking evidence |
|---|---|---|
| Express production | **NOT READY** | The revised Linux-tested tree has no approved release commit. The active Render configuration and logs, previous working artifact, and production-derived restore are unverified. |
| Spring Boot staging | **NOT READY** | The Java 21 JAR and Actuator passed locally. The Docker image, target Render service, isolated staging DB credentials and mounted writable storage have not been verified in Render. |
| Spring Boot production | **NOT READY** | Staging is unverified, PostgreSQL and legacy JSON still have separate write paths, and official exams, payments and proctoring remain incomplete. Keep Express in production. |

### Live service and source comparison

Read-only public requests returned HTTP 200 for the site and /api/health, and 404 for /api/ready. Health reported PostgreSQL connected using Direct DB Pool. This is the application's report at probe time. It does not establish the TLS mode or service configuration. No working authorized dashboard session was available, so the active deployment commit, branch, build and start logs, health-path configuration, environment variable presence, persistent disk, and deployment history are **UNVERIFIED**. The supplied npm install build command is user-reported. [Live site](https://online-education-platform-hyrj.onrender.com) · [Public health](https://online-education-platform-hyrj.onrender.com/api/health)

The supplied deployment reference 50970835b985f3da87a9e31be319e7f51afccc82 exists in Git and lacks /api/ready in its source. Compared with it, the curated candidate has 88 added Express paths, 235 changed, 83 unchanged and omits 126 paths from the supplied reference. The supplied commit adds a student login link to the main dashboard. The candidate already offers Back to Home at the same root URL. The per-path comparison is in render-source-comparison.json under the local candidate directory. [Supplied deployment commit](https://github.com/gamepatt78/online-Education-platform/commit/50970835b985f3da87a9e31be319e7f51afccc82)

### Fixes and exact tested artifacts

Express now disables its framework-identifying response header, sets no-sniff, same-origin frame protection and a strict-origin-when-cross-origin referrer policy, and returns 403 when a browser origin is denied. Added HTTP assertions cover the headers and denial. Only server/server.js and test/api/api.test.js changed in the 406-file Express release scope. The previous release tree is superseded. No lockfile change was needed.

- Express Git tree 5fac0e43018443d386c69eb1d9ab7df156261af6. Base checkout da6d2a043d53281722e36e036a924be4c896d2ce. No release commit was created.
- Express archive SHA-256 e69433c053ede444cb9e9bcba58a3f86761614aa20d003b268d505018d1b2867. Manifest SHA-256 91c3a6340c66bc2b74afa3adcad64b7a5b5e49c8f428d97d012dd406012bd4dd. The archive, manifest and path comparison are in the local temporary folder learnspace-render-review-03f0727874e447259cefae41887d01bc. All 406 manifest hashes matched on Linux.
- Spring Boot JAR SHA-256 e2ef508ac975fab43111997ba53e95f6e3c20283e74dcd9ebae88bd370c7780d. Maven built it under Java 21, and the staging profile started locally against synthetic PostgreSQL and separate JSON. Actuator returned UP. The Docker engine was unavailable. No image build or Render deployment was performed.

### Dependency checks

| Lockfile reviewed | Moderate | High | Critical |
|---|---:|---:|---:|
| Supplied deployment source, all dependencies and production-only | 4 | 7 | 4 |
| Candidate, all dependencies | 3 | 3 | 2 |
| Candidate, production-only lockfile and clean installed audit | 0 | 0 | 0 |

The remaining findings trace to the development-only html-pdf and PhantomJS conversion chain, including request and form-data. The candidate excludes it from the production install. Keep the offline converter out of production and replace it before relying on it for maintained development workflows. Production ingress rate limiting and monitoring image retention and access scope still need verification. Existing authentication uses bcrypt and signed, expiring JWTs with role and live account-state checks. Both APIs rejected an expired synthetic JWT. Parameterized PostgreSQL queries and transaction handling were reviewed on the exercised paths. Production TLS and access grants were not tested.

### Executed verification and recovery

| Check | Passed | Failed |
|---|---:|---:|
| Ubuntu WSL2 Express regression entry points | 3 | 0 |
| PostgreSQL-backed Express role workflow | 36 | 0 |
| Linux Express missing-token and wrong-role checks | 92 | 0 |
| Linux CORS preflights | 2 | 0 |
| Desktop and mobile-width Chromium role logins and page loads | 40 | 0 |
| Case-sensitive frontend asset references and local navigation targets | 1,545 | 0 |
| Unique HTTP asset responses | 133 | 0 |
| Paired Express and Spring API patterns | 56 | 0 |
| Paired protected-route checks | 184 | 0 |
| Expired JWT rejection across both APIs | 2 | 0 |
| Java Maven tests, including 12 PostgreSQL integration tests | 39 | 0 |
| Python monitor authorization tests | 3 | 0 |
| Role logins after restored SQL and JSON | 3 | 0 |

Node 24.22.1 clean production install and npm start passed on Linux. Concurrent fresh migrations applied once, provisioned zero demo users and passed duplicate-registration checks. PostgreSQL readiness changed 200 to 503 to 200 on the same process, and Express terminated cleanly under SIGTERM. JSON persisted after restart. A logical PostgreSQL restore and matching JSON copy reconciled five synthetic accounts. A separate altered JSON copy detected identity drift. The current candidate read restored courses for all roles, and the base Git source logged in against the restored schema using the candidate dependencies. The supplied deployment reference was compared as source. The actual previous successful Render build and a production-derived restore were unavailable.

The browser checks cover selected pages and role workflows at desktop and mobile widths. The navigation check validates static local link targets. Full interactive lesson, logout and form coverage across every page is unverified. Student assignment submission and attendance history, official server-scored examinations, live payment processing, and live proctoring remain incomplete or unverified. Practice exam results are browser-scored. Billing reads were tested, and certificate issuance used a synthetic completion fixture.

### Manual Render verification and deployment order

1. In Render, open the existing Express service. In Settings, record repository, branch, root, build command, start command and health check path. In Events, record the active deploy ID and commit and the last successful deploy eligible for rollback. In Logs, inspect build resolution, Node version, PostgreSQL startup and bind messages. Redact connection URLs, keys and tokens.
2. In Environment and Disks, verify the names and presence of NODE_ENV, DATABASE_URL, JWT_SECRET, CORS_ORIGIN and DATA_DIR. Confirm NODE_VERSION does not override the tested 24.22.1 pin, PORT is Render-provided, and the app user can write to the mounted DATA_DIR. Review the direct internal database endpoint and TLS policy. Verify negotiated TLS in staging without printing connection details. [Render Node runtime](https://render.com/docs/node-version) · [Render PostgreSQL connectivity](https://render.com/docs/postgresql-creating-connecting)
3. Approve the revised tree and create its release commit before any separately approved push. Obtain separate authorization for a production-derived coordinated PostgreSQL and JSON backup and restore it only to isolated targets. Reconcile accounts and rehearse the actual previous Render artifact. Keep newer live writes intact during any rollback. [Render backups](https://render.com/docs/postgresql-backups) · [Render rollbacks](https://render.com/docs/rollbacks)
4. After approval and successful gates, keep the existing Express web service in place. Use Node 24.22.1, build npm ci --omit=dev, start npm start, and health path /api/ready. Preserve its PostgreSQL database and persistent JSON directory. Deploy Spring only to separately approved staging with its own database, JWT key and storage. [Render health checks](https://render.com/docs/health-checks)

No commit, push, deployment, production settings change, production authentication test, or production database access occurred.

## Final Express Render preparation · 3 December 2026

**EXPRESS PRODUCTION — NOT READY TO REDEPLOY**

### Readiness route and exact release

- Public probes returned HTTP 404 for /api/ready and HTTP 200 for /api/health. The supplied deployment commit 50970835b985f3da87a9e31be319e7f51afccc82 (tree 1a5662fe238419f42de48bce474aea7ae6473fae) registers /api/health but has no /api/ready handler. The observed 404 is consistent with that older source. The currently active Render commit remains unverified.
- The candidate registers GET /api/ready before static handling. It queries PostgreSQL with SELECT 1 and a three-second query timeout, returning 200 on success or 503 when unavailable. A Linux rehearsal returned 200 → 503 → 200 across a database outage on the same process. A missing route explains a 404 more closely than a failed readiness query.
- HEAD remains da6d2a043d53281722e36e036a924be4c896d2ce on feature/complete-lms-and-readme. The exact proposed Express tree is 5fac0e43018443d386c69eb1d9ab7df156261af6. All 406 candidate paths still match the tested archive and manifest. Archive SHA-256 e69433c053ede444cb9e9bcba58a3f86761614aa20d003b268d505018d1b2867. Manifest SHA-256 91c3a6340c66bc2b74afa3adcad64b7a5b5e49c8f428d97d012dd406012bd4dd.
- Proposed commit subject: Prepare verified Learnspace Express Render release. Use a dedicated release branch with the reviewed tree, retaining the development branch separately. Candidate commit SHA is pending approval. Compared with the supplied deployment reference, the proposal adds 88 paths, changes 235, preserves 83 byte-for-byte and omits 126 outside the proposed release.

### Build, settings and rollback evidence

The exact archive was reinstalled on WSL2 with Node 24.22.1 and npm 11.19.1 using npm ci --omit=dev. It installed 139 packages, and the production audit returned zero known advisories. The three Express regression scripts, 36 multi-role checks, 92 authorization checks and two CORS checks passed. Startup on PORT, SIGTERM, weak JWT key rejection and JSON persistence after restart passed. The earlier full audit for these same bytes reports eight development-only advisories and 15 advisories in the supplied deployment source.

The actual previous successful Render deployment is **UNVERIFIED**. I replayed the supplied deployment commit's Express source using the candidate dependency installation and a synthetic PostgreSQL/JSON restore. Five restored identities reconciled, and the supplied source authenticated a synthetic student against the restored schema. This is source-level compatibility evidence. It does not establish that the exact previous live artifact or historical dependency tree can run against a restore of production data.

### Manual Render checklist

- **Settings and Events.** On the existing Express service, confirm repository, branch and root, then capture the active commit and deployment ID and the previous successful deploy eligible for rollback. Compare the active commit with the supplied reference. Check the current health path and build/start instructions.
- **Environment and disk.** Verify Node 24.22.1 with no conflicting NODE_VERSION override, Render-provided PORT, NODE_ENV=production, the direct internal DATABASE_URL and applicable TLS policy, an existing strong JWT_SECRET, approved CORS_ORIGIN values, and an absolute DATA_DIR on a disk writable by the runtime user. Keep the development Spring proxy unset. Record only presence and status for secrets. Review the existing build/start logs for the runtime and actual install command.
- **Rollback gate.** Obtain separate authorization for a production-derived coordinated SQL and JSON snapshot and restore it to isolated targets. Verify the exact previous artifact against that restore, including three-role reads and persistence. Leave live SQL and JSON in place.
- **After separate approval.** Commit the reviewed tree, then verify the resulting Git tree ID. After any approved push and deployment, use Node 24.22.1, npm ci --omit=dev and npm start on the existing Express service. Use /api/ready as the Render health check when the selected build contains it. Avoid changing the health check to a route the old active artifact still returns as 404; verify the candidate returns 200 on that endpoint in staging first. Preserve the database and disk and verify health, authorization, persistence, and role smoke tests. Keep Spring out of production routing.

Live Render settings, active commit, rollback build, TLS, and deployment logs remain **UNVERIFIED**. No commit, push, Render change, deployment or production database access occurred.

## Render Free storage gate · 4 December 2026

**Express production: NOT READY**
**Spring Boot staging: NOT READY**
**Spring Boot production: NOT READY**

Render Free cannot mount persistent disks. Local writes are lost on restart, redeploy or spin-down. The older persistent DATA_DIR instructions above apply only to a disk-backed service. Free PostgreSQL is a separate plan with a 30-day expiry and no managed backups. The actual database plan, startup logs, active commit, auto-deploy setting and previous rollback artifact remain unverified. Public probes returned 200 from /api/health and 404 from /api/ready. [Render Free limits](https://render.com/docs/free)

### Express storage inventory

| Data | Current storage and JSON dependency | PostgreSQL coverage | Free-tier risk and migration |
|---|---|---|---|
| Student, teacher and admin identities, profiles, roles and activation | SQL-first account lookup, users.json mirror and fallback. Admin rosters and status changes depend on the mirror. The reset script can update both stores. | users stores hashes, profile, qualifications and activation. | JSON-only identities and admin visibility can disappear. Compare normalized identities, IDs, roles, activation and password compatibility before making SQL authoritative. |
| Courses, categories and lessons | courses.json and categories.json. Student lesson pages and media references ship with frontend assets. | Tables exist, but catalog writes and reads use JSON. | Created courses, categories and publish changes can disappear. Preserve existing IDs and ownership when migrating catalog rows. |
| Enrollment and progress | enrollments.json | Table exists. Express enrollment/progress routes use JSON. | Enrollment and completion can disappear. Map course and user IDs, and use the SQL uniqueness constraint after reconciliation. |
| Assignments and submissions | assignments.json is writable. Reports and dashboard consume submissions.json. Student submission flow is incomplete. | No equivalent persistence for these Express records. | Assignment history and any submission fixtures can disappear. Define versioned tables with course, assignment and student ownership. |
| Attendance | attendance.json for teacher writes and reports. Student history is incomplete. | No attendance table in the current migrations. | Teacher attendance and reports can lose historical data. Add attendance records with course, date, student and unique keys. |
| Exams, quizzes and results | exam_results.json supplies practice history. quizzes.json is read by the dashboard. Some practice attempts and the teacher question bank are browser-local. | exams and exam_submissions exist. Practice summary writes are best effort and do not preserve the full JSON result contract. | Practice history and JSON quiz state can disappear. Migrate full practice records with provenance. Official server-scored exams remain incomplete. |
| Billing | SQL payments when connected, payments.json fallback and JSON enrollments/courses for context. | payments stores history. No live checkout or webhook. | SQL payment history can survive, but course context and fallback history can disappear. Reconcile transaction IDs and migrate related context. |
| Certificates | certificates.json and completion in enrollments.json. | No issued-certificate table in the current migrations. | Issued IDs and verification can disappear. Persist issuance and its completion reference with a uniqueness constraint. |
| Admissions, feedback and monitoring events | JSON copies or fallbacks, and JSON-backed admin/teacher reductions. | admissions, feedback and exam_logs have best-effort SQL writes. | Fallback-only entries and local report inputs can disappear. Reconcile both streams and migrate readers to SQL. |
| Password reset | PasswordResets storage supports SQL and password_resets.json. Public reset reports that email delivery is unavailable. | password_resets table exists. | Local-only records can disappear. Treat reset delivery as incomplete and review token retention separately. |
| Notifications and settings | notifications.json and settings.json | No corresponding tables in current migrations. | Announcements disappear and settings can revert to defaults, including registration policy. Add durable storage for both. |
| Uploads, generated files and browser-only state | Webcam images under design/monitor_events/images. Standalone Flask monitor writes SQLite. Offline converter can write a terms PDF. Browser storage holds drafts, photos and preferences on some pages. | Exam log SQL keeps an image reference. No image bytes are stored there. | Uploaded bytes can disappear. Use authorized external object storage with explicit ownership and retention. Generated static files can be built before release. Browser-only state needs its own product migration if it must follow users across devices. |

Spring staging also reads and writes legacy JSON. Keep its database, file fixtures and credentials separate until the migration and single-writer cutover are verified.

### Replacement rehearsal and release evidence

The WSL2 rehearsal extracted the candidate into a fresh Linux directory, reused only installed dependency files, and supplied a new empty DATA_DIR while retaining synthetic PostgreSQL. Readiness and three SQL-backed role logins succeeded. Four populated admin lists became empty in the replacement instance: courses, students, enrollments and assignments. The original synthetic directory was retained. This is a failed persistence gate even with passing readiness.

The unchanged runtime candidate is tree 5fac0e43018443d386c69eb1d9ab7df156261af6, based on da6d2a043d53281722e36e036a924be4c896d2ce. All 406 archive files matched the Linux manifest. Fresh Node 24.22.1 production install and audit returned zero known advisories. The run completed three regression scripts, 36 role workflow checks, 92 authorization checks, two CORS checks, 611 asset references and 133 HTTP asset loads. Fresh migrations created no demo users. Readiness recovered after a database outage, SIGTERM passed, and JSON survived a process restart with its original directory. A separate synthetic SQL and JSON restore reconciled five accounts and detected intentionally conflicting identities. The previous section records the earlier browser, paired API and 39 Maven results. Those suites were not rerun in this storage-focused pass. Exact production rollback compatibility remains unverified.

### Migration stop and safe restart point

There is no authorized, safely accessible production JSON snapshot. Stop the migration here. No schema, storage code, production data or Git history was changed. Before proceeding, establish whether a verified archive already exists or whether an approved capture can still retrieve the running instance's files. Render Free does not provide a service shell. Avoid triggering a restart or build just to collect files. If a dataset cannot be recovered, record the scope before making a cutover decision.

1. Obtain authorization for a coordinated PostgreSQL and JSON snapshot and the current Render Settings and Events evidence. Verify the database plan, logical backup access, TLS, active and previous build IDs and auto-deploy behavior.
2. Restore to isolated targets. Run the read-only reconciliation script and check non-account ownership and record counts separately. Preserve PostgreSQL rows and existing IDs. Review conflicts before writing any historical values.
3. Implement additive migrations and transactional SQL writes using the reconciled data model. Require an explicit cutover and remove production fallback only after all required readers and writers have been verified. Store required uploads externally.
4. Repeat the replacement test with no old app files or data directory. Require all important role data to survive from external stores and verify the exact rollback artifact against the restored schema.
5. After explicit commit and deployment approval, use Node 24.22.1, npm ci --omit=dev, npm start and /api/ready on the existing Express service. Treat local DATA_DIR as disposable. Preserve newer writes during rollback. Keep Spring staged separately.

## SnapDeploy Free, Vercel and Supabase preparation

The Java Maven module uses PostgreSQL JDBC and PostgreSQL Flyway support. Keep both declarations. PostgreSQL detection describes the real driver. The SnapDeploy deployment should use an external Supabase connection without a managed add-on. Repository inspection found no Compose database container to remove. The Java-only Dockerfile builds the Spring Boot JAR and runs it as a non-root user. Use its own directory as the Docker build context. [SnapDeploy deployment guide](https://snapdeploy.dev/docs/deployment)

Removed unused Node mongoose, mysql, mysql2 and pg-hstore declarations from the root manifest and lockfile. Removed the nested mongoose declaration and regenerated its lockfile. The historical design/app.py still imports and uses MySQL. The legacy Flask monitor also has a SQLite path. Preserve these sources outside the Java and static deployment packages. Deploying the Java build context and the generated frontend keeps Python dependencies and Node manifests out of the hosted application packages.

### Configure a staging rehearsal

1. On SnapDeploy Free, select springboot-backend as the GitHub app root and use its Dockerfile, with internal port 8080. Use an isolated Java-only source tree with the same Dockerfile at the root if the dependency scanner still scans the entire monorepo. Leave database add-ons unlinked. Confirm account limits before deploying. Free services sleep and can require a direct browser visit to wake. A Vercel proxy request may not wake a sleeping service. [SnapDeploy Free rules](https://snapdeploy.dev/docs/free-tier)
2. Set SPRING_PROFILES_ACTIVE=snapdeploy and supply SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME and SPRING_DATASOURCE_PASSWORD through runtime secrets. Use the Supabase shared **session** pooler at port 5432 for IPv4 hosting. Set the JDBC URL to jdbc:postgresql://POOLER_HOST:5432/postgres?sslmode=verify-full with the appropriate trust configuration from Supabase. Set the pooler username shown under Connect. Use separate Supabase staging data. The profile reuses staging configuration, limits Hikari to four connections and leaves Hibernate schema validation enabled. Apply the reviewed SQL migrations to the authorized staging database before starting the JAR. [Supabase PostgreSQL connection modes](https://supabase.com/docs/guides/database/connecting-to-postgres)
3. Supply JWT_SECRET and the exact HTTPS CORS_ORIGIN for the Vercel frontend. Spring still needs LEARNSPACE_LEGACY_DATA_DIR and LEARNSPACE_MONITOR_IMAGES_DIR. For smoke tests use disposable staging directories writable by UID 10001. The database URL and password belong exclusively on the backend. Verify Actuator and the platform memory limit on the Java container before proceeding.
4. Generate a clean Vercel static project with node deploy/prepare-vercel.js HTTPS_BACKEND_ORIGIN NEW_OUTPUT_DIR. Configure the generated project for static hosting without a framework build. It includes the frontend and generated external rewrites for API requests and legacy aliases. Use the actual SnapDeploy HTTPS origin and verify the hosted rewrite behavior and provider free-plan eligibility before publishing. Admin health display and monitoring image access need separate integration checks because the generated health rewrite points to Actuator and image delivery remains a backend gap. [Vercel external rewrites](https://vercel.com/docs/routing/rewrites)

### Evidence and cutover blocker

Local verification passed all 39 Java tests with PostgreSQL integration enabled. The snapdeploy profile connected to PostgreSQL 18.7 on loopback. A clean Express production install added 100 packages, returned zero known production npm advisories and passed all three npm test scripts. The Vercel generator produced a clean static directory with eight rewrites for a synthetic HTTPS origin. Docker daemon, hosted Supabase TLS, the actual SnapDeploy dependency scan and Vercel rewrites remain unverified.

This is staging preparation. Spring still reads and writes application data through LegacyReadStore and writes monitoring images to disk. Catalog, enrollment, attendance, certificates and other file-dependent workflows need an audited import and durable replacements. Obtain the authorized legacy snapshot, reconcile it with PostgreSQL on isolated targets and repeat the fresh-instance persistence checks before switching user traffic. No deployment attempts were triggered.

## Java migration and Render Free staging

**Safe to click Deploy web service now: NO.**

GitHub main resolves to 50970835b985f3da87a9e31be319e7f51afccc82 and lacks springboot-backend. The Java work is in the local feature/complete-lms-and-readme workspace. Review, commit and publish a verified migration branch before selecting it. No branch was pushed and no service was created.

The prod profile consumes DATABASE_URL, DATABASE_USERNAME, DATABASE_PASSWORD, CORS_ALLOWED_ORIGINS, FLYWAY_ENABLED, JWT_SECRET and PORT. Hikari is capped at four connections. Hibernate validates the schema. Readiness includes the database. FRONTEND_URL and SUPABASE_URL currently have no consumer in this Java profile. Keep actual credentials in the service's runtime environment and rotate the previously exposed database and JWT secrets before deploying.

Flyway now packages the existing PostgreSQL bootstrap and teacher qualification migrations as V1 and V2. The original Express migration files remain intact. Flyway defaults to disabled in prod and baseline-on-migrate is false. On an empty isolated PostgreSQL database, explicitly enable Flyway under a migration role and verify the ledger, constraints and Hibernate validation. For an existing Supabase schema, inventory tables, privileges and migration history and reconcile the difference before applying or baselining anything. Use FLYWAY_ENABLED=false at runtime once the reviewed schema exists. A database dump and a coordinated legacy snapshot are still required before an approved production import.

| Check | Evidence |
|---|---|
| Maven with PostgreSQL integration | 39 passed, including 12 database-backed tests |
| Fresh Flyway schema | V1 and V2 applied on a new loopback database. No user rows were seeded. |
| Prod profile | Executable JAR started, PostgreSQL-backed readiness returned UP, and API docs returned 404. |
| Supabase endpoint | DNS and TCP 5432 from this machine passed. JDBC authentication, Supabase schema and TLS verification remain untested. |
| Docker and Render Free limits | Docker engine unavailable. Image build, execution, 512 MB and 0.1 CPU tests remain unexecuted. |
| Persistence migration | LegacyReadStore and monitoring image writes still use the filesystem. Normalized schema extensions, importer, Supabase Storage and fresh-container persistence are incomplete. |
| Hosted backup and cutover | Authorized source artifacts, verified production restore and deployment approval remain pending. |
| CI, Render, Vercel | CI and Blueprint prepared locally. Hosted workflow, Render staging, Vercel preview, and production cutover remain unexecuted. |

Use deploy/render-staging.yaml as the reviewed configuration template. Blueprint creation itself can deploy, so leave it unapplied until approval. The documented Docker paths are relative to the service root. [Render Blueprint reference](https://render.com/docs/blueprint-spec)

| Render field | Value after verification and approval |
|---|---|
| Name and region | learnspace-backend, Oregon |
| Branch | Approved migration branch containing the tested Spring module |
| Runtime and plan | Docker, Free |
| Root, Dockerfile and context | springboot-backend, ./Dockerfile, . |
| Port, health, command | 8080, /actuator/health/readiness, leave Docker command blank |
| Auto-deploy and profile | Off, prod |
| Database variables | DATABASE_URL using the shared session pooler JDBC URL, DATABASE_USERNAME and DATABASE_PASSWORD |
| Other variables | JWT_SECRET, CORS_ALLOWED_ORIGINS, PORT=8080, FLYWAY_ENABLED=false, LEARNSPACE_LEGACY_DATA_DIR=/tmp and LEARNSPACE_MONITOR_IMAGES_DIR=/tmp/learnspace-monitor for disposable staging only |

The Vercel generator can target the actual approved Render HTTPS origin after it exists. Validate through a preview before changing the existing frontend routing. Express remains the rollback service while Java persistence and cutover are incomplete.

## Java migration follow-up

**NOT SAFE FOR STAGING DEPLOYMENT**

GitHub main resolves to 50970835b985f3da87a9e31be319e7f51afccc82 and has no Spring module. Local branch feature/complete-lms-and-readme remains at da6d2a0 with extensive existing uncommitted changes. The architecture, API, database, project structure and remaining-issues documents are under docs. The testing checklist is under docs/reports. Review and stage only the intended changes in a migration branch after approval. The preceding Render table remains the proposed staging setup. Use the staging frontend origin for a preview test.

### Database and API changes in this pass

- Flyway V3 adds platform_settings with a constrained singleton key and a JSON object payload. The Java administrator settings endpoint merges validated updates atomically using a parameterized PostgreSQL upsert. Java registration reads the same settings source. Concurrent updates to different fields combine without a file read-modify-write cycle.
- This is an opt-in migration for one dataset. In the prod profile, keep LEARNSPACE_POSTGRES_SETTINGS=false until Flyway V3 and the authorized settings import are verified. In an isolated restore, validate the saved settings object and import it into the empty settings table in a transaction with a parameterized insert. Preserve an existing SQL row and report conflicts for manual reconciliation. Verify the resulting registration policy and administrator readback before enabling the flag. The SQL mode returns 503 when settings storage is unavailable.
- Java attendance now matches the saved student email before falling back to a legacy ID from a record without an email. The teacher API test uses swapped legacy IDs to verify that each student still receives their own recorded status.

| Area | Evidence | Remaining work |
|---|---|---|
| Authentication and roles | Existing Java suite covers signed JWTs, roles and account state. Express regression scripts also passed. | Hosted role and frontend round-trips require an approved preview. |
| Settings and registration policy | V3 ran on isolated PostgreSQL. Concurrent HTTP edits survived a fresh Java process with a different legacy data directory and Flyway disabled. | Reconcile the authorized source settings and verify policy during cutover. |
| Courses, enrollments, attendance, certificates and other business data | Existing contracts and tests remain in the repository. The attendance identity fix is covered by the Java suite. | Replace remaining file-backed records with PostgreSQL and run the entire fresh-instance workflow matrix. |
| Monitoring assets | Existing image write path is file-backed. | Configure durable object storage with access controls and test uploads and retrieval. |
| Production backup and importer | Earlier synthetic recovery evidence remains above. | Authorized coordinated snapshot, complete importer, reconciliation, and rollback rehearsal remain pending. |

Final regression run in this pass: 39 Java tests passed, including 12 PostgreSQL-backed tests, with zero failures or skips. Three Express regression scripts passed. A separate localhost HTTP settings rehearsal passed on both Java starts. Hosted Supabase JDBC authentication, TLS certificate verification, Render and Vercel preview, and full role and frontend parity were not rerun. The Docker daemon was unreachable, so build, startup limits and replacement-container tests remain unexecuted. No Git push, deployment, production import or cutover occurred.

For a reviewable Git release, first inspect git status --short and git diff --check, then create a dedicated migration branch from the current workspace using git switch -c codex/learnspace-java-migration after reviewing the existing changes. Inspect git diff --cached before any authorized commit. Verify the published branch contains springboot-backend and select that exact branch in Render only after staging approval.

## Java durable learning data and monitoring follow-up

**NOT SAFE FOR STAGING DEPLOYMENT.**

Flyway V4 through V7 add PostgreSQL-backed storage for courses, enrollments, attendance and certificates. Each existing dataset remains an ordered JSONB array in a constrained singleton database row. This preserves IDs, ownership fields, unknown legacy fields and response ordering. The design is a transitional snapshot store. It does not provide normalized per-record foreign keys or per-record throughput. Admin and teacher course writes, student enrollment, teacher attendance and certificate issuance lock their dataset row inside a transaction before allocating IDs, checking duplicates or changing records. The new reads have no file fallback when enabled. V9 enables RLS on these new tables without public policies. Verify the hosted JDBC role can perform the required operations without granting frontend roles access.

Flyway V8 adds a dedicated RLS-protected monitoring table linked to exam_logs by a foreign key. New bounded image bytes and log metadata persist atomically. The authorized administrator retrieval endpoint is GET /api/logs/images/{name}; the log list retains its existing response shape and excludes bytes. Hybrid historical monitoring file import and teacher association remain separate work. PostgreSQL byte storage is a bounded per-image solution for this workflow. Establish a retention and database-quota policy before production use.

The prod profile exposes independently opt-in flags LEARNSPACE_POSTGRES_COURSES, LEARNSPACE_POSTGRES_ENROLLMENTS, LEARNSPACE_POSTGRES_ATTENDANCE, LEARNSPACE_POSTGRES_CERTIFICATES and LEARNSPACE_POSTGRES_MONITORING. They default to false. Enable only after the corresponding authorized import, permission checks and restore rehearsal. Keep LEARNSPACE_POSTGRES_SETTINGS=false until the separately authorized V3 settings import is verified.

### Isolated restore and import procedure

1. Use an authorized, consistent PostgreSQL dump, legacy JSON export and monitoring-file archive. Record timestamps and SHA-256 checksums, restrict access and restore only into new isolated targets. Restore PostgreSQL with pg_restore --single-transaction --exit-on-error where appropriate. Keep the source backup immutable. Verify role, activation and identity reconciliation with the existing read-only account script before importing learning records.
2. Apply reviewed Flyway migrations to the isolated clone using an authorized migration identity. Inspect migration history before adopting Flyway for an existing schema. For a new empty target, apply the full history before restoring selected data. Establish an explicit validated baseline for an older clone outside the app.
3. Export the absolute snapshot directory as LEARNSPACE_IMPORT_DATA_DIR and put the isolated connection URI in LEARNSPACE_IMPORT_DATABASE_URL using a secure environment. Supply courses.json, enrollments.json, attendance.json and certificates.json, using explicit empty arrays only for datasets confirmed empty. Run node server/scripts/import-legacy-learning.js for a read-only dry run.
4. Review aggregate source/destination counts, repeated IDs, duplicate owners, role and email conflicts and missing course references. Resolve conflicts on copies with a reviewed mapping. On the approved isolated target, run the same command with --apply. It locks and processes the four destinations in one transaction, skips identical snapshots and rejects differences in populated destinations. Exit 2 means validation or reconciliation conflicts, and exit 1 means an operational error.
5. Repeat the dry run to confirm equality. Start the test app with the five reviewed flags and an empty local directory, then repeat role readbacks and writes. Preserve the old source and rollback artifacts. Reconcile any newer records before switching writers. The importer covers only the four structured datasets and requires accounts to exist already. It leaves monitoring history, settings and other datasets outside its scope.

### Verification

| Check | Result |
|---|---|
| Java regression and PostgreSQL integration | 39 passed, including 12 PostgreSQL-backed tests. Zero failures or skips. |
| Express regression | All three scripts passed in the isolated Express test tree. |
| Course writes | Eight concurrent teacher/admin creates produced eight distinct IDs. The first fixture omitted a required admin category and was rejected by validation. The corrected fixture passed. |
| Enrollment, attendance, certificate concurrency | Six duplicate enrollments yielded one create. Concurrent attendance writes for two dates both persisted. Six certificate requests yielded one issuance and five reads of the existing certificate. |
| Importer | Dry-run, apply, repeat apply and conflict refusal passed on isolated synthetic data with 12 courses, two enrollments, two attendance sessions and one certificate. |
| Restart | A fresh Java process with a different legacy directory and Flyway disabled read back all four datasets and byte-identical monitoring content. Student access to the image was rejected, and log list responses excluded image bytes. |
| External verification | Rotated Supabase credentials were unavailable. Hosted JDBC authentication and certificate validation were not executed. Docker daemon unavailable, so image build, container replacement and memory/CPU constrained tests were not executed. |

Remaining file-backed workflows include user mirrors and admin identity lists, assignments, submissions, quizzes, exam result details, notifications, categories, admissions and feedback. Historical monitoring files and JSON logs require a separate authorized import. Production snapshot, hosted access grants, verified staging branch, Render and Vercel checks all remain open. No production access, push or deployment occurred.

## Kubernetes and SQL account follow-up

Local branch feature/kubernetes was created from the existing workspace without discarding or staging user changes. V10 adds PostgreSQL compatibility snapshots for assignments, submissions, categories, notifications and quizzes. Java account lists and roster lookups can now read SQL directly without a file mirror. The SQL-mode activation update is atomic. Registrations and profile updates continue to persist through the existing user repository and skip the mirror only when the independent SQL account flag is enabled. Assignment, category and notification writes lock their snapshot rows inside transactions. V1 through V9 were preserved.

The importer supports --include-supporting with validation of IDs and course, assignment and learner links. No production flags were enabled. Exam result detail, admissions and feedback file paths, legacy uploads and historical monitoring import remain open. Submission and quiz snapshots make existing read paths durable but do not add missing submission or official exam workflows. Default production grants and Supabase Data API exposure still require review.

Compose, Kubernetes local and external-database overlays, secret example, and opt-in scaling examples were prepared and remain local. Kubernetes uses a single backend replica and Recreate while file-backed writers remain. PostgreSQL in the local overlay uses a StatefulSet PVC. The hosted overlay supplies no database workload. See [local setup](KUBERNETES_SETUP.md), [architecture](KUBERNETES_ARCHITECTURE.md), [migration status](DATABASE_MIGRATION_STATUS.md), [Docker setup](DOCKER_SETUP.md), [test evidence](KUBERNETES_TEST_RESULTS.md), and [readiness](PRODUCTION_READINESS.md).

Express production and Spring staging and production remain NOT READY for a new release. Local Java is READY for isolated development. Docker and Kubernetes local execution are NOT VERIFIED. The unavailable Docker engine, absent Minikube context, missing authorized production snapshots and missing rotated hosted staging credentials are the outstanding external gates. No push, hosted deploy or production data access occurred.

## 4 December 2026 local Docker and Kubernetes execution

The existing learnspace cluster and Docker Linux engine were available. The Java 21 source image built and ran on Kubernetes. Both local databases applied Flyway through V11. The Kubernetes Deployment and StatefulSet were Ready, and the same Bound 2 GiB PVC retained records after PostgreSQL pod replacement. The loopback preview passed desktop and mobile smoke checks for student, teacher and administrator. Full local evidence and the exact image ID are recorded in [Kubernetes test results](KUBERNETES_TEST_RESULTS.md).

V11 adds opt-in PostgreSQL persistence for practice exam result details. The API saves details and the SQL summary in one transaction. Five writes produced distinct IDs, and the same records survived Compose backend replacement and Kubernetes backend and PostgreSQL pod replacement. The extended importer reconciled one populated record per dataset across the ten learning, supporting and practice snapshots. A synthetic SQL dump restored successfully onto a separate local database. Admissions, feedback, historical monitoring and legacy media still have outstanding storage or import work. Official exam and assignment submission parity remains incomplete.

See [production readiness](PRODUCTION_READINESS.md) for verdicts. Hosted Supabase TLS, hosted authorization grants, the actual prior production artifact and authorized production backup/restore remain outstanding. No production service or data was accessed or modified.

The local Deployment also rolled back to the previous V11-compatible image revision and passed role and record checks. A separate restore pod started the source-built image against a freshly restored synthetic database and passed all three login and data checks. These checks leave historical production image and backup compatibility open.

## Public deployment preparation and local V12 rehearsal

The V12 candidate fixed the broken homepage brand link and decorative mobile overflow. Chromium checked the homepage and five authentication pages at all eight requested viewport widths. Maven verify passed 39 tests, including 12 PostgreSQL-backed tests, and all three Express scripts passed. The one-replica local Kubernetes replacement ran the rebuilt image against the existing 2 GiB PVC. Health, readiness and liveness returned HTTP 200. Concurrent synthetic admissions and feedback writes were verified in the normalized PostgreSQL tables with the opt-in V12 mode enabled.

See [public deployment preparation](LEARNSPACE_PUBLIC_DEPLOYMENT.md) for the provider comparison, exact activation steps, release checks and rollback gates. Local Kubernetes passed the synthetic V12 rehearsal. Public demo, staging and production remain NOT READY. Official exam and assignment submission workflows, historical monitoring, uploads, remaining legacy data, and authorized Supabase TLS and permissions checks remain open.

## Render Free release direction

The active target is Render Free, Vercel Hobby and Supabase Free. Earlier hosting research is historical. GitHub main still lacks the Spring candidate. Use the [Render dashboard guide](RENDER_DEPLOYMENT.md) and [test results](TEST_RESULTS.md) for the current gates. No hosted build, production access or cutover was authorized.

The isolated Docker rehearsal verified PostgreSQL form persistence across independent backend containers at 512 MiB and 0.1 CPU, with about two minutes to readiness in the constrained run. The final Render-detected image validated Flyway with migrations disabled and rejected a missing durable-mode flag. Supabase DNS and TCP passed. Certificate verification failed with the available trust store, and authentication and grants remain blocked. See the [history security review](SECURITY_AUDIT_REPORT.md) for impacted paths and commits.

Monitoring import has passed an isolated synthetic fixture, and the Supabase session pooler now passes certificate and hostname verification with the official root. The staged environment template was sanitized after finding that it matched the historical environment blob. Keep Render deployment blocked until the official exam and assignment submission flows, private upload storage, authorized monitoring reconciliation, credential rotation, JDBC grants, release publication and final staging tests are complete. [Migration report](MIGRATION_REPORT.md) · [Supabase setup](SUPABASE_SETUP.md) · [Security audit](SECURITY_AUDIT_REPORT.md)

## Assessment implementation

New Spring routes include /api/teachers/official-exams, /api/admin/official-exams, /api/students/official-exams and the per-exam start, answer, submit, result and publication actions. Assignment routes add student listing, submission, own work and attachment download, plus teacher review, grading and admin review. V13–V15 hold the new results, assignment work and attachment metadata. The existing practice workflow and legacy monitoring importer were preserved. Student Exams and Status and Teacher Questions and Assignments have connected panels.

Readiness remains conditional on verified private Supabase upload and download, authenticated PostgreSQL role grants, credential rotation, coherent legacy assignment counters, the release branch and approved staging. Local tests use a storage double and an intentionally unavailable storage backend for rollback behavior. They provide no evidence of an authorized hosted Storage operation.

## Assessment management and assignment counters

The V15 follow-up adds a question editor for teachers and administrators. It accepts reordered question sets and weighted marks until an attempt begins. The admin exam page lists exams, filters by text and status, shows participation and publishes results. Assignment dashboard and course report reads now include normalized PostgreSQL submissions with precedence over duplicate legacy rows. No new migration was needed.

The current runtime upload audit found private assignment attachments and legacy monitoring image writes. The strict hosted persistence gate already requires PostgreSQL monitoring mode, which stores those images in PostgreSQL. No additional permanent upload writer was found in the Java module. The existing Kubernetes 2 GiB PVC remains Bound. The follow-up image ran in isolated Docker. Render and Supabase account access, credential rotation, a full release secret review and branch publication remain pending.

## Local release rehearsal

The source snapshot was tested from a clean export, using PostgreSQL V15 and a restricted local runtime role. The published Supabase CA passed a fresh hostname check. Render and Vercel remote settings, production data and hosted approvals remain untouched. The release branch is prepared locally only. See [release settings](RENDER_DEPLOYMENT.md), [test evidence](TEST_RESULTS.md) and [credential review](SECURITY_AUDIT_REPORT.md).

## Staging administrator, roles and attachment gate · 5 December 2026

**Spring Boot Render staging: NOT READY**

All review, initializer, test, SQL and documentation changes for this gate are in the isolated release worktree on local branch `codex/learnspace-render-release`, based at `f2c8a4350a3dee8004c0416e289b2de98b2e8b16`. These changes are uncommitted. The dirty development worktree was not used for edits. This session made no commit, push, Render change, hosted or production database write, or migration. A disposable local PostgreSQL 17 container was used for initializer and cleanup tests, then removed.

| Check | Result | Evidence |
|---|---|---|
| Staging administrator inventory | USER REPORTED; NOT INDEPENDENTLY VERIFIED | The staging operator reports that the corrected initializer created one administrator in `learnspace_staging`: ID `1`, email `ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.admin@example.invalid`. The prior read-only count (before this run) found zero. No hosted query or login was available in this session. |
| Supported first-admin initialization | HOSTED SUCCESS REPORTED; LOCAL FIX VERIFIED | The operator reports the corrected JAR passed integrity, database identity/TLS preflight, Hikari connection, and the interactive initializer, creating ID `1`. The earlier JPA repository startup failure was fixed and the actual packaged JAR also passed the disposable local PostgreSQL prompt test. This session made no hosted write. |
| Initializer context wiring | FIX VERIFIED | The standalone context excluded Hibernate JPA auto-configuration but not the separate Spring Data `JpaRepositoriesAutoConfiguration`. It discovered `UserRepository` and attempted to create `jpaSharedEM_entityManagerFactory` without an `entityManagerFactory`. The initializer now excludes both JPA auto-configurations; no explicit `@EnableJpaRepositories`, broad component scan, or changes to the main backend's JPA setup were needed. |
| Automated validation | PASS | Full `mvn package`: 51 tests, 0 failures, 16 environment-dependent skips; executable JAR built. New JAR SHA-256: `FECB9AA9D9954D2CFCA51760E53851A2466EBE802D87F31BDC7B36C0E96C273C`. |
| Packaged JAR interactive smoke test | PASS, LOCAL ONLY | Ran the built executable JAR against disposable PostgreSQL 17 as `learnspace_staging_runtime` with `learnspace_staging` current schema. It reached both password prompts, created one local synthetic administrator, and an expect/PTTY capture confirmed the generated password did not echo. Follow-up queries found one admin row, only the one fixture table, and no Flyway history table. This did not connect to hosted Supabase or run migrations; the disposable database container was removed. |
| PowerShell API rehearsal script | PREPARED; NOT EXECUTED | `deploy/learnspace-staging-api-rehearsal.ps1` uses the reviewed Java controller routes and payloads, saves only sanitized IDs/status codes/hashes, and does not execute cleanup. Windows PowerShell 5.1 parser validation passed; the generated minimal PDF and phone/hash helpers passed local checks without contacting the backend. The user will run the credential-gated API rehearsal in a separate terminal. |
| Disposable PostgreSQL cleanup rehearsal | PASS, LOCAL ONLY | The exact-ID cleanup SQL passed in an earlier disposable PostgreSQL 17 rehearsal. Follow-up counts showed zero synthetic users, course/assignment/enrollment entries, work, or attachment metadata. Runtime DELETE remained false and the local owner role remained `NOLOGIN`; its named test container was removed. |
| Staging attachment workflow | NOT RUN; CREDENTIAL GATED | No teacher, student, course, assignment, enrollment, submission, attachment, JWT, or test credential was created by this session. The synthetic administrator ID is user-reported above. Authorized upload/download, SHA-256 integrity, anonymous and cross-student rejection, and exact cleanup remain unverified. |
| Supabase storage and anonymous guard | PASS, LIMITED | Earlier hosted bucket metadata returned HTTP 200 with `public=false`, and anonymous Storage access returned 401. This session also requested the local staging attachment endpoint without credentials and observed HTTP 401. Authorized upload/download, SHA-256 integrity, and cross-student checks remain unverified. |
| Runtime role and TLS preflight | USER REPORTED PASS; NOT REPEATED HERE | The operator reports the successful initializer used the project-suffixed Supabase Session Pooler username, resolved to `learnspace_staging_runtime` in `learnspace_staging`, with TLS `verify-full`. This session has no configured PostgreSQL connection profile and did not reconnect. |
| Diagnostics role | UNVERIFIED IN THIS SESSION | An earlier audit observed `learnspace_staging_diagnostics` with LOGIN enabled, contrary to the intended `NOLOGIN` policy. Its current status was not rechecked; no hosted role change was made. |
| Migration owner | PRIOR PASS; CURRENT STATUS UNVERIFIED | An earlier audit observed `learnspace_staging_owner` with LOGIN disabled. Its current status was not rechecked; no attempt was made to enable it. |
| Migration state | PASS | Live read-only verification found 15 successful Flyway history rows and zero failures. Spring `prod` has `FLYWAY_ENABLED=false`; startup schema validation calls `validate()` only. |
| Credential rotation and connection preflight | USER REPORTED PASS | The user confirmed that rotated credentials were used for the latest session-pooler authentication and the role/schema/TLS checks passed. No values were requested, printed, or inspected in this session. |
| Interactive initializer prompt | LOCAL PACKAGED TEST PASS; HOSTED SUCCESS REPORTED | The packaged JAR reached both password prompts under a PTY; the locally generated synthetic password was absent from captured terminal output. The operator reports the hosted initializer also completed successfully; its password was not requested or received here. |
| Cleanup readiness | LOCAL REHEARSAL PASS; HOSTED EXECUTION BLOCKED | The exact-ID transaction passed against disposable local synthetic rows. Hosted administrator ID `1` and its marker are known from the operator report; teacher, student, course, assignment, enrollment, work, and attachment IDs do not yet exist. Populate and review the exact-ID script only after the authorized API run, then obtain separate administrator approval before deleting the private object or executing SQL. No broad cleanup or runtime DELETE grant was added. |
| Publication and Render | NOT APPROVED | The local release branch exists at the reviewed image commit; only `origin/main` was listed as a remote branch. No push or deploy was attempted. |

Latest runtime update, reported by the staging operator: the container was recreated with rotated credentials; Spring Boot started in 173.697 seconds under configured resource restrictions; HikariCP connected to PostgreSQL 17.12; and Flyway validated the existing 15 migrations. This session did not inspect container environment values, repeat migrations, or independently measure those runtime claims.

This session confirmed the existing local staging container is running and `/actuator/health/readiness` returned HTTP 200. Only non-secret configuration flags were checked: profile `prod`, `FLYWAY_ENABLED=false`, `LEARNSPACE_REQUIRE_POSTGRES_ONLY=true`, and PostgreSQL persistence enabled for settings, users, courses, enrollments, and extras (including assignments). This supports using the current backend for a later authorized synthetic rehearsal; it does not verify the hosted database rows or role policy.

The fresh-staging bootstrap matches the runtime role's reported `LOGIN` requirement and preserves owner and diagnostics `NOLOGIN` policy. Earlier hosted evidence found diagnostics `LOGIN=true` and migration owner `LOGIN=false`; the current statuses are not independently verified. The read-only audit SQL reports role login and capability flags. A separate transactional `deploy/supabase-staging-role-finalize.sql` is prepared to set diagnostics and owner to `NOLOGIN` and verify runtime has no DELETE; it has not been executed and requires separate database-administrator approval. The exact-ID cleanup template is constrained to the initializer-created administrator, exact synthetic IDs, and the unique `.invalid` marker; local rehearsal passed.

The corrected initializer's hosted success and administrator ID `1` are operator-reported, not independently confirmed. No PostgreSQL MCP profile is configured in this session, and no administrator password or JWT was entered here. Consequently, no authenticated API writes, Storage upload/download, persistence readback, role query, hosted cleanup, or role change occurred. Current Maven tooling is also unavailable in this PowerShell environment; the earlier full packaged validation remains the recorded evidence (51 tests passed, zero failures, 16 environment-dependent skips). `git diff --check` passes for the current uncommitted release worktree. The attached [staging attachment rehearsal](LEARNSPACE_STAGING_ATTACHMENT_REHEARSAL.md) records the current status and exact follow-up gates.

The constrained-container measurements remain as recorded above: startup 142.68 seconds, peak sampled RSS 315.3 MiB, 12/12 readiness probes, 45 seconds with 13/13 successful probes and no OOM. No JVM memory percentage change is indicated by the observed peak. These results do not clear the functional or credential gates.

**Final result: NOT READY for GitHub publication or Render staging.** The hosted administrator creation is now reported successful, but not independently verified. Continue only after supported admin login and the authenticated attachment workflow pass, current diagnostics and migration-owner statuses are verified as `NOLOGIN`, and the exact-ID cleanup is separately reviewed and approved before execution.

## Final candidate validation and remaining gates · 6 December 2026

| Check | Result | Evidence |
|---|---|---|
| Operator-run hosted attachment rehearsal | PASS; sanitized output inspected | The saved result reports successful administrator authentication/identity, teacher approval, two student registrations, course/assignment creation, enrollment, PostgreSQL readback, upload and authorized downloads. Upload was HTTP 201; student/teacher downloads were HTTP 200; anonymous access was HTTP 401; cross-student access was HTTP 404. Upload and both download SHA-256 values matched. Synthetic IDs are admin `1`, teacher `2`, students `3` and `4`, course `1`, assignment `1`. |
| Hosted synthetic cleanup | PASS, OPERATOR-CONFIRMED | The initial attempt's read-only database preflight returned `1`; its exact private Storage object `assignments/728bbf4d-73b9-443b-a426-2885de3a3983` was deleted and authorized readback confirmed absence. The subsequent database connection initially failed password authentication for `postgres`, so that attempt did not run SQL cleanup. The corrected database-only recovery helper uses Docker `-i` without `-t`, keeps stderr diagnostics separate from stdout, and rejects anything other than one result row before applying the original exact identity/count safeguards. The operator then confirmed the exact-ID transaction committed and the read-only postcondition returned zero for users, work, attachment metadata, enrollments, assignment, and course. No Storage operation was repeated. This session did not independently connect to hosted PostgreSQL. |
| Cleanup SQL safety rehearsal | PASS, DISPOSABLE LOCAL ONLY | Windows PowerShell parsing passed. A disposable PostgreSQL 17 container was configured with a temporary local certificate; the client connected using TLS `verify-full` and hostname validation. Captured `docker exec -it` failed without a terminal, while no-TTY `-i` preserved a visible psql password prompt and NOTICE on stderr and returned one SQL row on stdout. The helper's extracted preflight query returned all 15 expected fixture fields; the existing exact-ID transaction plus read-only postcondition returned `0|0|0|0|0|0`. Its parser rejects empty, extra, or multiline stdout rather than filtering unexpected output. No hosted database role, password, privilege, or migration was changed. |
| Hosted role login and grants | OPERATOR-SUPPLIED READ-ONLY AUDIT: PASS | The supplied audit reports `learnspace_staging_owner` and `learnspace_staging_diagnostics` as `NOLOGIN`, `learnspace_staging_runtime` as `LOGIN`, all three without elevated attributes, and no unauthorized grants. This session did not reconnect independently. No role change is needed; do not run the role finalizer. |
| Maven regression and package | PASS | Docker Maven `3.9.12-eclipse-temurin-21`, `mvn -B -ntp package`: 51 tests, 0 failures, 16 environment-dependent skips; `BUILD SUCCESS`. A follow-up targeted run enabled those 16 PostgreSQL-dependent tests against disposable local databases: 16 passed, 0 skipped, 0 failures, 0 errors. Previously passing non-PostgreSQL tests were not rerun in that follow-up. |
| Final Docker image | PASS, local build | `learnspace-backend:render-final-20261206`, Linux/amd64, image ID `sha256:66546548cc06a2ff6ea3ff46f0c159f1f4981e1e88666311364b6334b6dc302d`, 580,388,904 bytes. Its 324 JAR entries match the Maven-tested JAR byte-for-byte; root filesystem layers match the production-configured test image. |
| Fresh constrained JVM | PASS, JVM only | A fresh image container with 512 MiB memory, 512 MiB total memory+swap, and 0.1 CPU reported an estimated 371.25 MiB maximum heap under `MaxRAMPercentage=75.0`. |
| Fresh constrained application smoke | PASS, local PostgreSQL scope | The production-profile test container ran with PostgreSQL-only mode enabled and all ten durable PostgreSQL flags true. Its startup validation completed and readiness returned HTTP 200. At 512 MiB memory, 512 MiB total memory plus swap, and 0.1 CPU, 12/12 readiness samples returned 200 (109.6 ms median, 217 ms p95), and 12/12 anonymous attachment requests returned 401 (9.2 ms median). Sampled memory peaked at 297.9 MiB; the container remained running without OOM. This test container's root filesystem and JAR content match the final image. It used local PostgreSQL and did not access Storage; it is not hosted validation. |
| Flyway | PASS for disposable local validation; hosted history remains operator-reported | The final image source contains V1–V15. The final image applied them only to a disposable local PostgreSQL database for the 16 integration tests; all 15 succeeded. The production-configured local startup gate also validated the existing schema with `FLYWAY_ENABLED=false`. No hosted migration was executed. The 15-successful-migration hosted history remains operator-reported until the prepared read-only validation is run. |
| JVM memory configuration | No change recommended | The configured 75% maximum heap is 371.25 MiB at the tested 512 MiB cgroup limit. The current constrained local sample peaked at 297.9 MiB; earlier local samples were lower. This is not a production workload estimate. |
| Secret review, final documentation and publication | Local review PASS; publication not approved | `git diff --check` passes. A value-redacted scan of tracked and untracked release text found no Supabase key, private key, embedded-password URI, or AWS key. It found one JWT-shaped value only in the existing PostgreSQL authentication test source; no match values were printed. `.env.example` files are tracked templates. No commit, push, Render deployment, hosted cleanup, or role change occurred. The existing Express service and production database were not changed. |

The operator-generated sanitized API results were inspected from the Windows TEMP directory. They report the fixed marker `ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c`; the temporary local PDF was deleted. The operator supplied attachment UUID `728bbf4d-73b9-443b-a426-2885de3a3983` and the read-only role-audit results above. The earlier Storage bucket metadata check reported `public=false`; this session did not re-query bucket metadata.

The earlier constrained smoke used a disposable local database with schema validation disabled; it is bounded resource evidence, not hosted validation. The operator subsequently confirmed that database-only cleanup committed with zero residual records in all six reported categories, and that authorized readback found the exact private Storage object absent. Do not repeat cleanup or contact Storage. The operator-supplied role audit remains the latest role evidence; this session could not independently reconnect, and the earlier bucket `public=false` observation has not been freshly checked. Final-image hosted PostgreSQL/Storage validation, a fresh role check, and publication/deployment approvals remain outstanding.

**Earlier result: NOT READY for Render staging.** See the subsequent cleanup confirmation below.

## 6 December 2026 hosted cleanup confirmation

The operator confirmed that the exact-ID database-only transaction committed and the read-only postcondition returned zero for users, assignment work, attachment metadata, enrollments, the assignment and the course. The operator previously confirmed deletion and absence of the exact private Storage object. These are operator-reported hosted results for the completed synthetic rehearsal. Do not repeat administrator initialization, the rehearsal, cleanup or Flyway migration for that run.

The last operator-run role audit reported runtime LOGIN, owner and diagnostics NOLOGIN, no elevated attributes and no unauthorized grants. The cleanup used a transaction-scoped SET LOCAL ROLE and did not alter login attributes or privileges. A PostgreSQL profile listing returned no configured profiles, so a fresh hosted role audit and final-image JDBC validation remain unverified. The private Storage object was already deleted and authorized readback confirmed absence; no object operation was repeated. Hosted bucket privacy validation remains outstanding. The value-redacted release scan covered 612 tracked/untracked non-ignored files: no private key, Supabase secret key, AWS key, GitHub token, or embedded PostgreSQL password URI was found. One JWT-shaped fixture was found only in the existing `PostgresAuthTest.java`; no value was printed. The release worktree is isolated on `codex/learnspace-render-release`, and both staged and unstaged `git diff --check` pass. No commit, push, Render configuration change, Render deployment, or Vercel deployment was performed. **NOT READY** until hosted role/database/Storage validation and explicit publication/deployment approvals are complete.

## Local release recheck · 6 December 2026

The running local candidate `learnspace-backend:final-staging-20261206` has image ID `sha256:ad8b54dbaef4cb3f7a0a8eeee9a738350d7a0a5e3ec4aebb20f11794a18dc23f`. Only non-secret runtime settings were inspected: profile `prod`, `FLYWAY_ENABLED=false`, PostgreSQL-only mode enabled, and all ten PostgreSQL persistence flags enabled. Docker reports a 512 MiB memory limit, 512 MiB memory-plus-swap limit, 0.1 CPU, and no OOM. During a 12-sample local probe, readiness returned HTTP 200 in 12/12 samples (109.6 ms median, 217 ms p95), anonymous attachment requests returned HTTP 401 in 12/12 samples (9.2 ms median), and sampled memory peaked at 297.9 MiB. The unauthenticated route check stopped before attachment authorization or Storage access. This candidate uses local PostgreSQL; these results do not validate hosted PostgreSQL, hosted Storage, or role grants.

The session has no configured PostgreSQL connection profile, so it cannot independently verify hosted role state or inspect hosted Flyway history. The supplied operator report remains the evidence for 15 successful hosted migrations; no hosted migration was rerun. The final image and Maven regression results are recorded in the preceding validation table. The release worktree is isolated on `codex/learnspace-render-release`; diff checks pass. No commit, push, Render deployment, or Vercel deployment was performed. Publication and both deployments remain unapproved.

## Final hosted validation procedure prepared · 6 December 2026

`deploy/learnspace-final-hosted-validation.ps1` is the single interactive Windows PowerShell 5.1 procedure. Its local-only test mode was run successfully against disposable PostgreSQL: the final image applied V1–V15 only to that throwaway database, and all 16 previously skipped PostgreSQL-dependent tests passed. The normal invocation will not repeat those local tests.

The normal invocation prompts with hidden input for the runtime database password, JWT secret, and Storage key. It uses the verified Session Pooler identity (`learnspace_staging_runtime.gllmcfchozsshhpwntpe`), hostname, and CA file (`C:\Users\rainc\Downloads\don\prod-ca-2021.crt`), writes only non-secret configuration into temporary environment files under a current-user-only ACL (deleted during cleanup), and passes secrets exclusively in child-process environment variables (`--env`). Windows PowerShell 5.1 parsing passed. Hosted database checks are read-only (`BEGIN READ ONLY;` ... `ROLLBACK;`) and use TLS `verify-full`; they verify the runtime identity and effective role permissions, exact successful/checksummed V1–V15 history, and Flyway validation by the final image while `FLYWAY_ENABLED=false`. Storage validation is a read-only bucket metadata GET that must confirm `learnspace-private` is private; it does not inspect, upload, download, or delete objects. The final image then runs with 512 MiB memory, 512 MiB memory-plus-swap, 0.1 CPU, and all PostgreSQL persistence flags enabled. The script removes its temporary container and local test resources. This hosted procedure has not yet been executed to completion; no hosted credentials were entered in this session.

### Validation script fix · 6 December 2026

An operator run after direct Session Pooler verification (`current_user=learnspace_staging_runtime`, `current_schema=learnspace_staging`, TLS `verify-full`) failed at `Invoke-ReadOnlyPsql` with `Hosted PostgreSQL read-only validation failed (Docker exit code 2)` and `NativeCommandError` at lines 91 and 113. The following fixes were applied in the isolated release worktree (`codex/learnspace-render-release`):

- **Session Pooler compatibility and read-only SQL**: Removed `PGOPTIONS=-c default_transaction_read_only=on -c search_path=learnspace_staging,extensions` from `psql` connection startup parameters and wrapped the validation query in `BEGIN READ ONLY;` ... `ROLLBACK;` executed via `psql -f -`, preserving the Session Pooler username `learnspace_staging_runtime.gllmcfchozsshhpwntpe`, `transaction_read_only=true`, and natural `current_schema()` resolution (`learnspace_staging`).
- **Verified CA path**: Updated `$caPath` to `C:\Users\rainc\Downloads\don\prod-ca-2021.crt`.
- **Windows PowerShell 5.1 native stream handling**: Replaced `& docker ... 1> ... 2> ...` and `2>&1` with `System.Diagnostics.Process` (`Invoke-DockerProcess`) capturing UTF-8 stdout and stderr separately without generating `NativeCommandError` `ErrorRecord`s or truncating safe diagnostics (`Select-Object -Last 6` removed), with secret redaction applied to diagnostics.
- **In-memory child-process secret transfer**: Transferred `PGPASSWORD` (for `psql`) and `DATABASE_PASSWORD`, `JWT_SECRET`, and `LEARNSPACE_STORAGE_SERVICE_KEY` (for the final image container) solely through child-process `ProcessStartInfo.EnvironmentVariables` with `--env <NAME>` rather than writing secrets to `.env` files on disk or passing them on command lines.
- **Resource-check fixes**: Wrapped single-line `Invoke-Docker` calls in `@(...)` in `Get-ContainerStats` and container resource inspection to prevent PowerShell scalar string unwrapping, and corrected `CpuPercent` to use capture group `$matches[5]`.

Verification in this pass (Windows PowerShell 5.1): AST parse passed (`1,070` lines, zero errors). Against a disposable local PostgreSQL 17 container configured with TLS `verify-full` and `scram-sha-256` password authentication (including special-character passwords), the extracted script functions passed all `HOSTED DATABASE`, `HOSTED FLYWAY`, and `HOSTED ROLE AUDIT` checks; a wrong-password probe returned Docker exit code 2 with full untruncated `psql` diagnostics and zero `NativeCommandError`; an unexpected SQL `NOTICE` on stderr was rejected without truncation; secret redaction, `Get-ContainerStats`, and `--env` secret transfer passed with zero `NativeCommandError` records. The 16 PostgreSQL-dependent Maven tests were not rerun; no hosted credentials were entered, and no passwords were reset, no migrations or cleanup were repeated, no roles or production were modified, and no commit, push, or deployment occurred.

### Password-transfer investigation and early authentication gate

The `Read-Host -AsSecureString` conversion to a BSTR-backed .NET string and the `ProcessStartInfo.EnvironmentVariables` → Docker `--env PGPASSWORD` pass-through were inspected. A synthetic `SecureString` was converted with the same BSTR code, and a separate local disposable-PostgreSQL check using a synthetic password with punctuation, whitespace, quotes, and a backslash passed through that environment-transfer path and authenticated successfully. This confirms the tested transfer mechanism but does not validate or expose the hosted password; the reported hosted failure cannot be attributed to that mechanism without handling the actual secret.

The script now prompts for only the database password first, then performs a standalone `BEGIN READ ONLY` identity/schema/TLS preflight before asking for the JWT or Storage secrets. This preflight and the subsequent full read-only role/Flyway query use one shared psql argument builder, preserving the verified pooler host, port, database, project-suffixed runtime username, CA certificate, and `sslmode=verify-full`. A failed authentication exits before the other secret prompts. No hosted authentication, regression suite, migration, or cleanup was run for this change.

### Session Pooler TLS and per-check validation fix · 6 December 2026

A subsequent operator run authenticated successfully against Supabase PostgreSQL and failed at `Test-HostedPostgresAuthentication` (`Hosted PostgreSQL authentication succeeded, but database identity, schema, TLS, or read-only validation failed.`). Inspection found two issues:

1. **Session Pooler `pg_stat_ssl` vs client TLS**: Behind the Supabase Session Pooler (Supavisor), `pg_stat_ssl WHERE pid = pg_backend_pid()` inspects the internal pooler-to-PostgreSQL socket rather than the client-to-pooler connection, returning `false` even when the client enforces `PGSSLMODE=verify-full` with `C:\Users\rainc\Downloads\don\prod-ca-2021.crt`. Both `Test-HostedPostgresAuthentication` and `Assert-HostedDatabaseFacts` rejected `-not $facts.tls` on that backend view.
2. **Combined opaque failure and loose boolean checks**: All six session assertions were combined into a single exception without reporting expected vs actual values or enforcing strict JSON `[bool]` type checks.

Both `Test-HostedPostgresAuthentication` and `Get-HostedDatabaseFacts` now use `Invoke-HostedSessionJsonQuery` (`\conninfo` + `BEGIN READ ONLY;` ... `ROLLBACK;`), which requires exact 3-line stdout, verifies the `libpq` client-to-pooler `SSL connection (protocol: TLSv1.2/TLSv1.3, ...)` negotiated under `PGSSLMODE=verify-full` and `prod-ca-2021.crt`, and parses the JSON record with strict `[bool]` checks (`Test-JsonBooleanTrue`/`Test-JsonBooleanFalse`). `Assert-HostedSessionFacts` reports each individual check (`current_user`, `session_user`, `current_database()`, `current_schema()`, `transaction_read_only`, and `TLS verification` showing both client `verify-full` protocol/cipher and backend `pg_stat_ssl`) with expected and actual values.

Verification in this pass (Windows PowerShell 5.1): AST parse passed (`1,236` lines, zero errors) and `git diff --check` passed. Against disposable local PostgreSQL 17 (`scram-sha-256` password auth and TLS `verify-full`), `Test-HostedPostgresAuthentication`, `Get-HostedDatabaseFacts`, and `Assert-HostedDatabaseFacts` passed; a simulated pooler `pg_stat_ssl=false` record with active client TLS `verify-full` passed; string-encoded booleans and mismatched `session_user` were strictly rejected with per-field expected/actual output; non-TLS `psql` connections lacked `SSL connection` in `\conninfo`; wrong-password checks exited with Docker code 2 and full diagnostics; and `$Error` contained zero `NativeCommandError` records. The 16 PostgreSQL-dependent tests, migrations, administrator initialization, and synthetic cleanup were not rerun; no role changes, credential exposure, commits, pushes, or deployments occurred.

Run once from an interactive PowerShell terminal. Do not copy secret prompts or values into chat:

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File "C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435\deploy\learnspace-final-hosted-validation.ps1"

The expected outcome is a sequence of `HOSTED ...=PASS` lines. Any mismatch or failed check stops without database, Storage, role, migration, cleanup, publication, or deployment writes. Record sanitized pass/fail evidence from the operator run below.

## Final hosted validation and release preparation · 6 December 2026

**Spring Boot Render staging: READY FOR STAGING DEPLOYMENT (pending explicit commit, push, and deploy approval).**
**Express production service and production database: UNCHANGED (kept untouched for fallback/rollback).**

### Confirmed hosted validation evidence

The operator executed `deploy/learnspace-final-hosted-validation.ps1` against hosted Supabase PostgreSQL, Supabase private Storage, and the final Docker image `learnspace-backend:render-final-20261206` (`sha256:66546548cc06a2ff6ea3ff46f0c159f1f4981e1e88666311364b6334b6dc302d`) with zero database or Storage writes, migrations, role changes, synthetic setup, or cleanup:

| Check | Result | Observed Evidence |
|---|---|---|
| Local PostgreSQL suites | PASS | `LOCAL POSTGRES TESTS=PASS, 16/16` |
| Hosted PostgreSQL authentication | PASS | `HOSTED POSTGRES AUTHENTICATION=PASS` |
| Hosted database & TLS | PASS | `HOSTED DATABASE=PASS`, TLS `verify-full` using TLS 1.3 (`C:\Users\rainc\Downloads\don\prod-ca-2021.crt`, Session Pooler user `learnspace_staging_runtime.gllmcfchozsshhpwntpe`) |
| Hosted Flyway history | PASS | `HOSTED FLYWAY=PASS`, 15 successful migrations (`V1`–`V15`), `FLYWAY_ENABLED=false` |
| Hosted role & grant audit | PASS | `HOSTED ROLE AUDIT=PASS` (expected `LOGIN`/`NOLOGIN` states, no elevated attributes/memberships, no destructive or non-staging grants) |
| Hosted private Storage | PASS | `HOSTED STORAGE=PASS`, bucket `learnspace-private`, `public=false` |
| Hosted Spring Boot readiness | PASS | `HOSTED APP=PASS`, `/actuator/health/readiness` HTTP 200 |
| Constrained container stability | PASS | `HOSTED STABILITY=PASS`: readiness `12/12`, `p50=589.1 ms`, `p95=1247.6 ms`, peak memory `309.4 MiB` (< 512 MiB limit), peak CPU `0.41%` |
| End-to-end hosted validation | PASS | `HOSTED VALIDATION=PASS` |

### Final Git release review and image parity

- **Isolated worktree and branch**: `C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435` on local branch `codex/learnspace-render-release` (base commit `f2c8a4350a3dee8004c0416e289b2de98b2e8b16`). The separate development worktree (`feature/kubernetes`) was not modified.
- **Intended release files**: 25 staged files across `deploy/`, `docs/`, and `springboot-backend/`, 4 unstaged documentation updates (`docs/LEARNSPACE_REDEPLOYMENT_AUDIT.md`, `docs/LEARNSPACE_STAGING_ATTACHMENT_REHEARSAL.md`, `docs/RENDER_DEPLOYMENT.md`, `docs/SUPABASE_SETUP.md`), and 1 untracked script (`deploy/learnspace-final-hosted-validation.ps1`). Zero `.env` secrets, temporary logs, or unrelated development files are included (`springboot-backend/target/` remains gitignored).
- **Credential scan and diff checks**: A value-redacted scan across all 612 tracked/untracked non-ignored release files found zero real credentials, private keys, Supabase secret keys, AWS keys, GitHub tokens, or embedded-password URIs (only `.env.example` empty templates, script env-var names, and the existing `PostgresAuthTest.java` test fixture). `git diff --check` and `git diff --cached --check` passed.
- **Docker image vs release source parity**: `learnspace-backend:render-final-20261206` (`sha256:66546548cc06a2ff6ea3ff46f0c159f1f4981e1e88666311364b6334b6dc302d`, Linux/amd64, 580,388,904 bytes) contains `/app/app.jar` (363 entries, SHA-256 `C3D0AE122731A67FFD8927C14751B39CAF0A0C78AEF57D714C5A72D009F2C664`), with `BOOTSTRAP_CLASSES=5`, `RESOURCE_MISMATCHES=0` across all 15 `V1`–`V15` Flyway migration files and `application*.yml` files, and zero unstaged changes under `springboot-backend/`.

### Exact Git staging, commit, and push commands (approval-gated)

Run only after explicit approval to publish `codex/learnspace-render-release` to `origin`:

    Set-Location 'C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435'
    git switch codex/learnspace-render-release
    git add -- deploy/learnspace-final-hosted-validation.ps1 docs/LEARNSPACE_REDEPLOYMENT_AUDIT.md docs/LEARNSPACE_STAGING_ATTACHMENT_REHEARSAL.md docs/RENDER_DEPLOYMENT.md docs/SUPABASE_SETUP.md
    git diff --cached --check
    git diff --cached --name-status
    git commit -m "Prepare verified Learnspace Spring Boot Render staging release"
    git push -u origin codex/learnspace-render-release
    git ls-remote --heads origin refs/heads/codex/learnspace-render-release

### Render Free, SSL, Vercel Hobby, and CORS staging configuration

- **Render Free web service (`deploy/render-staging.yaml`)**: Docker runtime, service `learnspace-backend`, region `oregon`, plan `free` (512 MB / 0.1 CPU), branch `codex/learnspace-render-release`, rootDir `springboot-backend`, dockerfilePath `./Dockerfile`, dockerContext `.`, blank Docker Command, `autoDeployTrigger: 'off'`, `healthCheckPath: /actuator/health/readiness`, zero persistent disk.
- **Render environment variables (`deploy/render-staging.env.example`)**: `SPRING_PROFILES_ACTIVE=prod`, `PORT=8080`, `FLYWAY_ENABLED=false`, `DATABASE_URL=jdbc:postgresql://aws-0-ap-southeast-2.pooler.supabase.com:5432/postgres?sslmode=verify-full&sslrootcert=/etc/secrets/supabase-ca.crt&currentSchema=learnspace_staging,extensions`, `DATABASE_USERNAME=learnspace_staging_runtime.gllmcfchozsshhpwntpe`, rotated `DATABASE_PASSWORD`, 32+ byte `JWT_SECRET`, `JWT_EXPIRES_IN=PT8H`, `SUPABASE_URL=https://gllmcfchozsshhpwntpe.supabase.co`, `LEARNSPACE_STORAGE_BUCKET=learnspace-private`, rotated `LEARNSPACE_STORAGE_SERVICE_KEY`, `LEARNSPACE_LEGACY_DATA_DIR=/tmp`, `LEARNSPACE_MONITOR_IMAGES_DIR=/tmp/learnspace-monitor`, `LEARNSPACE_REQUIRE_POSTGRES_ONLY=true`, and all ten `LEARNSPACE_POSTGRES_*` flags set to `true`.
- **Render Secret File (SSL)**: Upload `C:\Users\rainc\Downloads\don\prod-ca-2021.crt` in Render Dashboard Secret Files as `supabase-ca.crt` so Docker mounts it at `/etc/secrets/supabase-ca.crt`.
- **Staging CORS (`SecurityConfiguration.java`)**: `CORS_ALLOWED_ORIGINS` must be a non-empty, non-wildcard (`*`) comma-separated list of explicit origins (`GET, POST, PUT, PATCH, DELETE, OPTIONS`; allowed headers `Authorization, Content-Type, Accept`; exposed header `Location`; `allowCredentials=false`). For the initial Render deploy before the Vercel preview exists, set `CORS_ALLOWED_ORIGINS=https://staging-placeholder.invalid`, capture the live Render `https://...onrender.com` origin, generate the Vercel preview, and then update `CORS_ALLOWED_ORIGINS` on Render to the exact Vercel preview `https://...vercel.app` origin and redeploy/restart.
- **Vercel Hobby preview (`deploy/prepare-vercel.js`)**: After Render staging returns HTTP 200 on `/actuator/health/readiness`, run `node deploy\prepare-vercel.js <verified-render-https-origin> <new-temp-dir>` and deploy that generated static directory as a Vercel **preview** (do not use `--prod` and do not alter production routing). Verify static assets, CORS preflight (`OPTIONS`), student/teacher/admin login, course/assignment workflows, private Storage attachment upload/download, and cold-start behavior.

### Rollback procedure

- **Staging application rollback**: Pause or revert the Render staging service (`learnspace-backend`) to the prior working manual deploy or disable/suspend the staging service (`autoDeployTrigger: 'off'` prevents unwanted rebuilds). Delete or roll back the separate Vercel preview deployment without touching the Vercel production alias.
- **Production isolation and protection**: Keep the existing Express production service, production database, and Vercel production routing completely separate and unmodified. Never run `FLYWAY_ENABLED=true`, destructive cleanup, or `supabase-staging-role-finalize.sql` against staging or production during rollback.
