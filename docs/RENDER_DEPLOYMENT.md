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

    git switch -c codex/learnspace-render-release
    git add --pathspec-from-file=<reviewed-manifest>
    git diff --cached --check
    git diff --cached --name-status
    git commit -m "Prepare verified Learnspace Spring Boot Render release"
    git push -u origin codex/learnspace-render-release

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
