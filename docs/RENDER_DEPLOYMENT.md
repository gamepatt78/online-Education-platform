# Render Free release procedure

**Do not click Deploy web service yet.** The remote main branch at 50970835b985f3da87a9e31be319e7f51afccc82 lacks the Spring source and migrations. The worktree contains uncommitted changes. Existing Express infrastructure is reserved for recovery until an approved cutover.

| Setting | Target |
|---|---|
| Service | learnspace-backend, separate Spring staging service |
| Repository | gamepatt78/online-Education-platform |
| Branch | Reviewed, published release branch after approval. Do not select current main. |
| Region and runtime | Oregon, Docker |
| Root directory and build context | springboot-backend |
| Dockerfile | ./Dockerfile relative to the root |
| Docker Command | Leave blank to use the Dockerfile ENTRYPOINT |
| Instance | Free, 512 MB, 0.1 CPU, one instance. Confirm the dashboard quota. |
| Port | 8080, bind 0.0.0.0 |
| Health Check Path | /actuator/health/readiness |
| Auto-Deploy | Off |
| Build filters | Root directory scopes the image build. Leave additional filters blank while deploying manually. |
| Secret files | Supabase CA certificate exposed under /etc/secrets when required by verify-full. |
| Disk | None |

Runtime variables:

- SPRING_PROFILES_ACTIVE=prod and PORT=8080.
- FLYWAY_ENABLED=false after a separate authorized Flyway run. Keep runtime metadata access for validation. Never apply existing-schema migrations blindly.
- DATABASE_URL uses the authorized project session pooler with sslmode=verify-full and a trusted CA. DATABASE_USERNAME uses the verified least-privilege role. DATABASE_PASSWORD and JWT_SECRET are newly rotated secrets.
- CORS_ALLOWED_ORIGINS contains the exact approved Vercel preview origin and, after cutover, the production origin. LEARNSPACE_LEGACY_DATA_DIR=/tmp and LEARNSPACE_MONITOR_IMAGES_DIR=/tmp/monitor satisfy temporary directory configuration only.
- LEARNSPACE_REQUIRE_POSTGRES_ONLY=true makes startup reject disabled durable modes and validates the schema through Flyway without migrating. Render also sets RENDER=true, which activates the gate by default with the prod profile. Set LEARNSPACE_POSTGRES_SETTINGS, LEARNSPACE_POSTGRES_COURSES, LEARNSPACE_POSTGRES_ENROLLMENTS, LEARNSPACE_POSTGRES_ATTENDANCE, LEARNSPACE_POSTGRES_CERTIFICATES, LEARNSPACE_POSTGRES_MONITORING, LEARNSPACE_POSTGRES_USERS, LEARNSPACE_POSTGRES_EXTRAS, LEARNSPACE_POSTGRES_PRACTICE_RESULTS and LEARNSPACE_POSTGRES_FORMS to true only after migration and reconciliation. The gate covers the current flags and does not certify missing workflows.
- FRONTEND_URL is not consumed by the Java runtime. SUPABASE_URL, LEARNSPACE_STORAGE_BUCKET and LEARNSPACE_STORAGE_SERVICE_KEY are used by the private attachment Storage integration; configure them only after the private bucket and rotated backend credential are ready.

After test, security and migration gates pass, prepare the exact file list and run the following only with the required publication approvals:

    Set-Location 'C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435'
    git switch codex/learnspace-render-release
    git diff --check
    git status --short
    git add -- deploy/learnspace-final-hosted-validation.ps1 deploy/learnspace-staging-api-rehearsal.ps1 deploy/learnspace-staging-database-cleanup-recovery.ps1 deploy/learnspace-staging-synthetic-cleanup.ps1 deploy/supabase-staging-audit.sql deploy/supabase-staging-bootstrap.sql deploy/supabase-staging-role-finalize.sql deploy/supabase-staging-synthetic-cleanup.sql docs/DATABASE_DOCUMENTATION.md docs/LEARNSPACE_REDEPLOYMENT_AUDIT.md docs/LEARNSPACE_STAGING_ATTACHMENT_REHEARSAL.md docs/RENDER_DEPLOYMENT.md docs/SETUP_AND_INSTALLATION.md docs/SUPABASE_SETUP.md docs/VERCEL_DEPLOYMENT.md
    git add -- springboot-backend/src/main/java/com/learnspace/backend/LearnspaceBackendApplication.java springboot-backend/src/main/java/com/learnspace/backend/bootstrap/StagingAdminBootstrapApplication.java springboot-backend/src/main/java/com/learnspace/backend/bootstrap/StagingAdminBootstrapConfiguration.java springboot-backend/src/main/java/com/learnspace/backend/bootstrap/StagingAdminBootstrapRunner.java springboot-backend/src/main/java/com/learnspace/backend/bootstrap/StagingAdminBootstrapService.java springboot-backend/src/main/java/com/learnspace/backend/security/AuthPasswordEncoder.java springboot-backend/src/main/java/com/learnspace/backend/service/AuthService.java springboot-backend/src/main/resources/application-staging-admin-bootstrap.yml springboot-backend/src/test/java/com/learnspace/backend/bootstrap/StagingAdminBootstrapPostgresTest.java springboot-backend/src/test/java/com/learnspace/backend/bootstrap/StagingAdminBootstrapServiceTest.java springboot-backend/src/test/java/com/learnspace/backend/service/AuthServiceTest.java
    git diff --cached --check
    git diff --cached --name-status
    git commit -m "Prepare verified Learnspace Spring Boot Render release" -m "Co-authored-by: Copilot <223556219+Copilot@users.noreply.github.com>"
    git push -u origin codex/learnspace-render-release
    git ls-remote --heads origin refs/heads/codex/learnspace-render-release

Verify the remote commit, select that branch and compare the dashboard settings. After separate deployment approval, trigger one build. Verify the actual host URL, readiness, logs, resource use and restart recovery before configuring the Vercel preview.


Use the CA path and exact verified pooler hostname in [Supabase setup](SUPABASE_SETUP.md). FRONTEND_URL remains unused by the Java backend. SUPABASE_URL is consumed by the private Storage client; use the approved project origin and keep the service key backend-only. Confirm runtime access with the rotated non-owner role before enabling the service.

For private assignment attachments set SUPABASE_URL to the actual project HTTPS origin, LEARNSPACE_STORAGE_BUCKET to the private bucket name, and LEARNSPACE_STORAGE_SERVICE_KEY as a backend-only secret. Create the bucket with a 5 MiB object limit and PDF, PNG and JPEG content types. Grant no public access and keep the project credential outside the Vercel artifact and Git. Downloads are mediated by the Spring backend, which checks current assignment ownership and returns no-store attachment responses. Do not use a public bucket. [Supabase private bucket behavior](https://supabase.com/docs/guides/storage/buckets/fundamentals)

Migrate and validate V13–V15 on the authorized target before starting this release with FLYWAY_ENABLED=false. The existing pooler and certificate settings remain unchanged.

### Assessment follow-up release settings

After publication approval, select codex/learnspace-render-release in the existing Spring staging dashboard and keep auto-deploy off. Keep the same Docker root, port and readiness settings above. V15 remains the schema target. The follow-up used no new environment flags. Keep LEARNSPACE_POSTGRES_EXTRAS=true so assignment history is reconciled with normalized submissions on reads.

Use a private bucket named learnspace-private. Set SUPABASE_URL, LEARNSPACE_STORAGE_BUCKET=learnspace-private and LEARNSPACE_STORAGE_SERVICE_KEY through backend runtime settings. Current `sb_secret_` keys use the Storage `apikey` header only; legacy JWT service-role keys also use `Authorization: Bearer`. Configure a 5 MiB object maximum and allow application/pdf, image/png and image/jpeg. Do not grant client-side SELECT, INSERT, UPDATE or DELETE policies on that bucket to anon or authenticated roles. The Spring endpoints enforce ownership. Storage success paths were exercised with a local double. Hosted uploads, permissions and production secret rotation remain release gates.

## Final staging setup

Use [the blank-secret Render environment template](../deploy/render-staging.env.example). The Docker service root is springboot-backend, Dockerfile ./Dockerfile, context ., port 8080, readiness /actuator/health/readiness, auto-deploy off, no disk, and no custom command or pre-deploy command. Leave build filters at their defaults. Render Docker secret files are mounted under /etc/secrets. Upload the verified Supabase root as supabase-ca.crt, so the JDBC URL resolves that exact path. Use the exact authorized Vercel preview origin in CORS_ALLOWED_ORIGINS. FRONTEND_URL is not used by the backend. Confirm Free capacity in the dashboard before any authorized deploy. [Render root paths](https://render.com/docs/monorepo-support) · [Render secret files](https://render.com/docs/configure-environment-variables)

The template targets an isolated schema named learnspace_staging and the proposed role learnspace_staging_runtime. It is unsuitable for a hosted database until both have been provisioned and independently verified. FLYWAY_ENABLED=false is the steady-state setting. Before that, apply and validate V1–V15 with the separate migration identity. Keep the existing Render Express service and production Vercel API routing for recovery.

After the candidate is approved for publication, run git push -u origin codex/learnspace-render-release. Compare git ls-remote --heads origin refs/heads/codex/learnspace-render-release with the reviewed local commit and inspect the Dockerfile on that remote commit. Only then select the branch in the separate staging service.

## Earlier candidate resource baseline · 6 December 2026

The local candidate image `learnspace-backend:staging-candidate-20261206` built successfully from `springboot-backend`; image ID `sha256:37418a09a02d27a294d06c9d9d50f028d98e125039b08cb6b724c6a7e6f51936` (Linux/amd64). Docker Maven `3.9.12-eclipse-temurin-21` ran `mvn -B -ntp package`: 51 tests, 0 failures, 16 environment-dependent skips.

A fresh application container constrained to 512 MiB memory, 512 MiB total memory plus swap, and 0.1 CPU reached local PostgreSQL readiness in 127.01 seconds. It used a new disposable PostgreSQL 17 database, `FLYWAY_ENABLED=false`, and a local-only `ddl-auto=none` override because no hosted credentials were inspected. Sampled memory peaked at 250 MiB; 15/15 readiness samples returned 200, and 15/15 anonymous attachment requests returned 401 over 46.5 seconds; median response times were 12.2 ms and 3 ms, respectively. No OOM occurred. This is a resource-only local smoke, not final hosted schema or Storage verification. The configured JVM maximum heap remains 75%; the 512 MiB cgroup estimate was 371.25 MiB. No JVM change is indicated by these measurements.

The operator-run hosted API rehearsal has a sanitized PASS result, including authorized upload/download, matching SHA-256 values, PostgreSQL readback, anonymous rejection, and cross-student rejection. The operator supplied the exact attachment UUID (`728bbf4d-73b9-443b-a426-2885de3a3983`) from a read-only query and a role audit reporting owner and diagnostics `NOLOGIN`, runtime `LOGIN`, and no elevated attributes. The operator subsequently confirmed that the database-only recovery committed and its read-only postcondition returned zero for users, work, attachment metadata, enrollments, assignment, and course. The exact private Storage object had already been deleted and authorized readback confirmed absence; no Storage operation was repeated. The recovery script contains no role changes, grants, or migration. The earlier bucket metadata check returned `public=false`; it has not been freshly rechecked. Role state remains based on the supplied read-only audit, not a new connection. Do not publish or deploy until final-image hosted schema/Storage checks and publication/deployment approvals are complete. No branch push, Render configuration change, or deployment has been performed.

The Render values remain those in `deploy/render-staging.yaml`: Free plan, Oregon, Docker root/context `springboot-backend`, readiness `/actuator/health/readiness`, `FLYWAY_ENABLED=false`, no disk, auto-deploy off, and no migration command. Keep Express production and existing Vercel production routing unchanged. After separate Render approval and a successful staging deploy, capture its actual HTTPS origin and follow [the Vercel preview procedure](VERCEL_DEPLOYMENT.md); do not substitute a guessed hostname.

## Final candidate rebuild and remaining gates · 6 December 2026

The final local image `learnspace-backend:render-final-20261206` built from `springboot-backend` as Linux/amd64, image ID `sha256:66546548cc06a2ff6ea3ff46f0c159f1f4981e1e88666311364b6334b6dc302d`, size 580,388,904 bytes. Docker Maven `3.9.12-eclipse-temurin-21` ran `mvn -B -ntp package`: 51 tests, 0 failures, 16 environment-dependent skips. The Docker image's 324 JAR entries are byte-identical to the Maven-tested JAR; the final image and the production-configured test image have identical root filesystem layers, user, and entrypoint.

The production-profile local test container reported `FLYWAY_ENABLED=false`, PostgreSQL-only mode enabled, and all ten durable PostgreSQL feature flags enabled. Its startup validation gate completed and readiness returned 200. Under 512 MiB memory, 512 MiB memory-plus-swap, and 0.1 CPU, 12/12 readiness probes returned HTTP 200 (109.6 ms median, 217 ms p95), and 12/12 anonymous attachment requests returned HTTP 401 (9.2 ms median). Sampled memory peaked at 297.9 MiB; the container remained running without OOM. The request was unauthenticated and did not access Storage. This is local PostgreSQL/resource evidence, not hosted validation.

The source contains exactly V1–V15. No hosted migrations were run; all 15 ran only on a disposable local database for integration testing. The operator-reported hosted history remains 15 successful migrations. There is no PostgreSQL connection profile in this session, so current hosted role state and final-image hosted JDBC validation could not be independently verified. The exact Storage object cleanup remains complete and will not be repeated; hosted bucket privacy remains unverified until the script's separate read-only metadata GET. The operator-reported cleanup and role results are recorded in the deployment audit. No commit, push, Render configuration change, Render deployment, or Vercel deployment has been performed.

### Final hosted validation procedure

The local disposable-PG run completed all 16 previously skipped PostgreSQL tests, applying V1–V15 only to a disposable database. Do not repeat this work during the normal hosted invocation. The reviewed script prompts securely for runtime database, JWT and Storage secrets; uses the verified Session Pooler and CA; performs read-only Flyway-history, effective-role and private-bucket metadata checks; starts the exact final image with 512 MiB/512 MiB/0.1 CPU and all PostgreSQL modes enabled; and removes its temporary container. Hosted Flyway remains disabled. No hosted database or Storage validation has been run from this session.

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File "C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435\deploy\learnspace-final-hosted-validation.ps1"

The procedure stops on any unexpected result. It does not initialize an administrator, rehearse attachments, clean up records or objects, alter roles, migrate the hosted database, commit, push, or deploy.

### Historical staging gate · 5 December 2026

The local release branch `codex/learnspace-render-release` exists at the reviewed image commit `f2c8a4350a3dee8004c0416e289b2de98b2e8b16`; it is not published to `origin`. The isolated worktree is `C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435`. It is separate from the dirty development worktree.

Do not publish or deploy yet. The staging operator reports that the dedicated non-web Java initializer completed against hosted Supabase and created synthetic administrator ID `1` under the rehearsal marker; this session has not independently queried or authenticated that account. The corrected packaged JAR passed local tests. The latest role status is unverified here; an earlier audit observed the diagnostics role as `LOGIN`. Authenticated attachment upload/download, integrity, authorization rejection, persistence, and cleanup remain untested. The local resource rehearsal passed at 512 MiB total memory/swap and 0.1 CPU, but it does not replace these gates.

This session verified the local staging backend readiness endpoint returned HTTP 200 and inspected only non-secret container flags: `SPRING_PROFILES_ACTIVE=prod`, `FLYWAY_ENABLED=false`, `LEARNSPACE_REQUIRE_POSTGRES_ONLY=true`, and PostgreSQL persistence enabled for settings, users, courses, enrollments, and extras. There is no configured PostgreSQL connection profile in this session, and no administrator password or JWT was entered; hosted row and role checks therefore remain blocked.

The exact Render Free configuration remains the separate Spring Docker service described above: root/build context `springboot-backend`, `./Dockerfile`, port 8080, readiness `/actuator/health/readiness`, Free instance only, no disk, no custom command, auto-deploy off, and no pre-deploy migration command. Keep the existing Express production service/database and Vercel production routing unchanged. Publish the reviewed branch only after the staging attachment, role, cleanup and credential-rotation gates pass and publication approval is explicit; deploy only after separate Render approval.
