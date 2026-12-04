# Learnspace Backend Migration Plan

## Repository findings

The public `main` branch and this workspace contain the same Express-based
application shape. The workspace itself has substantial pre-existing
uncommitted changes, including frontend deletions and edits. Migration work
must remain isolated to `springboot-backend/`; do not clean up or restore
unrelated files.

The primary application is a static HTML/CSS/JavaScript frontend in `design/`
served by Express 5 from `server/server.js`. Route handlers are in
`server/routes/`; authentication and admin/academic logic are in
`server/controllers/`; persistence is split between `server/services/` and
`server/config/db.js`. The root `package.json` starts and tests the existing
Node application. A separate Flask monitor exists under `design/` and is not
the primary API.

### Verified API surface

All paths below are relative to the application origin.

| Area | Routes |
|---|---|
| System | `GET /api/health` |
| Authentication | `POST /api/auth/register` and legacy `POST /register`; `POST /api/auth/register-teacher`; `POST /api/auth/login` and legacy `POST /login`; `POST /api/auth/forgot-password` and legacy `POST /forgot-password` |
| Student | `GET/PUT /api/students/profile`; `GET /api/students/billing`, `/dashboard`, `/courses`, `/exam-results`, `/certificates`, `/certificate/{courseId}`, `/progress/{courseId}`; `POST /api/students/enroll`, `/exam-results`, `/certificates` |
| Teacher | `GET /api/teachers/dashboard`, `/courses`, `/assignments`, `/students`, `/attendance`, `/reports`, `/proctor-logs`; `POST /api/teachers/courses`, `/assignments`, `/attendance` |
| Admin | `POST /api/admin/login`; `GET /api/admin/stats`, `/students`, `/teachers`, `/courses`, `/categories`, `/enrollments`, `/assignments`, `/reports`, `/notifications`, `/settings`; `POST /api/admin/students/toggle-status`, `/teachers/toggle-status`, `/courses`, `/categories`, `/notifications`, `/settings`; `PUT /api/admin/courses/{id}/status`; `DELETE /api/admin/courses/{id}`, `/categories/{id}` |
| Academic and monitoring | `POST /api/feedback` and legacy `POST /submit-feedback`; `POST /api/admission` and legacy `POST /submit-admission`; `POST /api/log` and legacy `POST /monitor-event`; admin-only `GET /api/logs` |

The frontend calls these APIs using same-origin `fetch` and Bearer JWTs.
Student/auth/teacher clients live under `design/student/js/` and
`design/Teacher/js/`; admin calls are centralized in
`design/admin/js/common.js`. Preserve existing URL, JSON, status-code, and
browser localStorage contracts unless a verified incompatibility requires an
explicitly coordinated change.

### Verified persistence and security

The SQL schema in `db/schema.sql` defines 12 tables: `users`,
`password_resets`, `admissions`, `categories`, `courses`, `lessons`,
`enrollments`, `exams`, `exam_submissions`, `exam_logs`, `feedback`, and
`payments`. It includes SERIAL primary keys, foreign keys, uniqueness,
indexes, role/status/level checks, timestamps, and a `users.qualifications`
JSONB field (also added by migration `002_teacher_qualifications.sql`).
`db/migrations/001_initial_schema.sql` is the initial schema; migration
`002` adds qualifications. The schema seeds categories and demonstration
accounts; production migrations must not re-seed those accounts or alter
production data.

The Node data layer is dual-mode, but only selected operations use PostgreSQL.
Most course, enrollment, assignment, attendance, certificate, notification,
settings, and admin data paths use JSON files. The current SQL schema has no
tables for several of those records. Student billing combines PostgreSQL
payments with JSON enrollments/courses. Practice result writes are mirrored
to JSON and optionally written to `exam_submissions`, but the SQL table does
not store the answer payload and scores are explicitly browser-calculated
and unverified. A Spring deployment must not silently use JSON fallback or
pretend this split is already normalized.

Authentication uses bcrypt cost 10 and seven-day HS256 JWTs with `id`,
`email`, `role`, and `name` claims. Middleware reloads the account and checks
active status and current role on each request. Preserve BCrypt hashes and
JWT compatibility by using the existing secret and compatible claims during
the transition; do not expose secrets or change production values. The
password-reset endpoint returns HTTP 501 because outbound email is not
configured. Teacher applications are inactive until an administrator
activates them. CORS is origin-allowlisted through `CORS_ORIGIN`; the server
also uses its local and Render origins.

Environment configuration uses `PORT`, `DATABASE_URL` or `PGHOST`, `PGPORT`,
`PGDATABASE`, `PGUSER`, `PGPASSWORD`, `JWT_SECRET`, `JWT_EXPIRES_IN`,
`CORS_ORIGIN`, `NODE_ENV`, and Render-provided origin variables. At the time
of initial analysis, the repository had no Java/Maven project or deployment
descriptor. The isolated `springboot-backend/` module now contains the Maven
project and Dockerfile; no Render deployment descriptor has been added. Do
not update the live Render service or connect migration scripts to its
database as part of this migration.

## Supported migration scope

Migrate only verified, existing behavior:

- Shared student/teacher/admin login, student registration, inactive teacher
  applications, account activation, JWT authorization, and password checks.
- Student profile, dashboard, course listing/enrollment/progress, billing
  read-only view, browser-scored practice results, and completion-gated
  certificate records.
- Teacher dashboard, owned course and assignment creation/listing, enrolled
  students, attendance entry/read, reports, and available proctoring logs.
- Admin dashboard, user status toggles, course/category administration,
  enrollment/assignment lists, summary reports, notifications, and settings.
- Admissions, student feedback, monitoring events, and health reporting.

The following requested features are not verified as functioning end-to-end
and must not be represented as completed without separate requirements and
implementation: assignment submissions/grading, student attendance views,
official server-scored examinations, payment processing or invoices,
administrator billing, password-reset email delivery, lesson-management
endpoints, and full user CRUD. UI screens or SQL tables alone do not prove an
API workflow exists. These can be proposed separately after the existing
flows are migrated.

## Target Spring Boot structure

```text
springboot-backend/
  pom.xml
  Dockerfile
  src/
    main/
      java/com/learnspace/backend/
        LearnspaceBackendApplication.java
        controller/
        service/
        repository/
        entity/
        dto/
        security/
        config/
        exception/
        mapper/
      resources/
        application.yml
        db/migration/
    test/java/com/learnspace/backend/
  docs/
    MIGRATION_PLAN.md
    README.md
```

Keep controllers thin, use DTOs at HTTP boundaries, put business rules in
services, persistence behind repositories, and map existing database objects
without changing their schema. Use Flyway for additive, reviewed migrations;
configure Hibernate to validate rather than generate schema changes. Start
with explicit role-based security and a stateless API. Health and API
documentation are public; application routes remain closed until migrated.

## Incremental roadmap

The data mapping and authentication phases were verified on a separate
PostgreSQL 18.7 database loaded from the checked-in migrations. See the
[Spring Boot README](../README.md) for the endpoint contracts, verification
commands, and remaining JSON storage and teacher approval dependencies.

### Current implementation status: student dashboard and courses

Spring now implements student profile reads/updates through the existing
PostgreSQL `users` table and the read-only billing view using PostgreSQL
payments plus JSON course/enrollment data. The dashboard, course catalog,
progress lookup, and enrollment workflows also preserve the existing JSON
data source.
MockMvc tests cover response shapes, student role/token checks, profile
validation, ownership by user ID or email, enrollment validation/duplicate
handling, and writes against temporary fixture files. A PostgreSQL-backed
profile persistence test is present but is skipped unless the dedicated
development test database is enabled. This work does not change the frontend,
PostgreSQL schema, production data, or deployment settings. A later DOB
compatibility fix did change Express profile date serialization and added
timezone regression tests; it did not alter the frontend or production.

The enrollment write atomically replaces `enrollments.json`, but Express does
not share a write lock with Spring. With the development proxy disabled,
Express remains the active writer. When the proxy is enabled, Spring handles
proxied writes. Never run both backends as writers to the same JSON datasets.
This is not a production cutover.

### Current development proxy and verification state (2026-12-03)

The Express API inventory has 57 method/path patterns, counting legacy
aliases and `GET /api/health`. Spring implements 56; the development-only
proxy is configured to forward those 56 to a loopback Spring origin.
`GET /api/health`, static assets, and unknown routes remain on Express. Reads
may fall back to Express during an upstream outage; writes fail closed and do
not retry through Express. Configured forwarding is not equivalent to
endpoint-by-endpoint compatibility certification.

The student-profile DOB mismatch was fixed by preserving the PostgreSQL
calendar date in Express and using Spring's `LocalDate` response. Regression
tests cover UTC, positive and negative timezone offsets, and profile updates.
The current full Maven run passed 39 tests, including 12 against the dedicated
local PostgreSQL migration-test database; `npm.cmd test` also passed. A live
browser profile GET/PUT through the expanded proxy returned the corrected
date and identified Spring in `X-Learnspace-Backend`.

Representative browser/API workflows now cover student registration, login,
course listing/enrollment, profile editing, practice-exam results,
certificates, and billing; teacher registration/approval, course and
assignment operations, attendance, reports, dashboard, and student roster;
and administrator dashboard, approval, course/category administration,
enrollment/assignment lists, notifications, settings, and reports. The latest
live check compared all 26 proxied GET API patterns and matched status codes and
canonicalized response bodies. Seventeen representative mutation requests
across student, teacher, admin, and academic APIs also matched after generated
timestamps and time-based IDs were excluded. That exercise found and fixed a
stale JSON profile name affecting teacher attendance rosters; Spring profile
updates now refresh the legacy user mirror. Not every mutation or browser
workflow has a paired compatibility test, so configured forwarding and these
representative checks are not complete endpoint-by-endpoint certification.
Remaining unsupported or unverified behavior, production data reconciliation,
and production cutover are documented in
[the latest local verification](LOCAL_VERIFICATION.md) and
[API compatibility inventory](API_COMPATIBILITY.md).

1. **Foundation (this step):** add an isolated Java 21 Maven/Spring Boot
   project, externalized PostgreSQL/JWT/CORS configuration, health and OpenAPI
   support, Docker packaging, and a protected-by-default security baseline.
   Leave Node, frontend, SQL schema, and deployment untouched.
2. **Data mapping:** verify the actual development database schema and
   migration history; map existing tables and bcrypt-compatible user records.
   Add no destructive DDL and no automatic production seeding.
3. **Authentication:** implement login/registration/teacher application,
   JWT filter/token service, active-account and role checks, validation, and
   compatibility tests for existing BCrypt and JWT data.
4. **Read-first APIs:** migrate health, profile, dashboard, courses,
   enrollments, billing display, admin/teacher lists, and legacy aliases.
   Keep contract-focused tests against captured Node responses.
5. **Writes and workflows:** migrate admissions, feedback, attendance,
   assignment/course creation, exam-result recording, certificate issuance,
   admin settings/status/course/category/notification operations, and
   monitoring. Use transactions and verify ownership/role constraints.
6. **Persistence transition:** design and review additive tables/mappings for
   records currently in JSON; create a separately backed-up development
   database and explicit import/reconciliation procedure. Do not mix or
   discard production JSON or PostgreSQL data.
7. **Frontend integration:** keep markup/styles unchanged; route the existing
   same-origin API paths to Spring and serve the current static assets from
   the Java deployment only after API and browser regression coverage passes.
   Keep Express available for rollback during parallel validation.
8. **Release readiness:** add PostgreSQL-backed integration tests, API
   collection, operational logging, Render/Docker deployment documentation,
   and a measured rollback/cutover checklist. Switch production only after
   owner approval and verified backup/restore.

## Main compatibility risks and controls

- **Split PostgreSQL/JSON persistence:** inventory and reconcile records
  before cutover; don't treat local JSON as disposable cache.
- **JWT/Bcrypt transition:** use the same secret and claims for overlap, check
  account state on each request, keep seven-day expiry semantics initially,
  and never log tokens or passwords.
- **Schema drift:** the current schema differs from feature expectations;
  Hibernate `ddl-auto=validate` and additive Flyway changes prevent accidental
  table creation or destructive schema updates.
- **API response contracts:** keep existing aliases, snake_case/camelCase
  fields, response envelopes, status codes, and frontend localStorage keys.
- **Authorization/ownership:** preserve role checks and teacher/course and
  student/record ownership; do not rely on client-provided user identifiers.
- **Static hosting and CORS:** Express currently serves the frontend and API
  from one origin. A separate API origin needs explicit CORS configuration;
  same-origin routing is preferred for transition.
- **Unsupported product claims:** billing is read-only and no provider is
  configured; practice scores are unverified; password reset is unavailable.
  Keep these limitations visible.
- **Deployment/data safety:** use a dedicated development database, backup
  and verify it before any migration test, and do not modify the live Render
  service or production database without approval.

## Initial verification checklist

- [ ] Java 21 and Maven build configuration
- [ ] Application starts with explicit environment configuration
- [ ] `/actuator/health` works without exposing database credentials
- [ ] Unknown application APIs are denied until implemented
- [ ] OpenAPI UI is available only as documented
- [ ] Docker image builds without embedding secrets
- [ ] Existing Node test suite and deployment remain unchanged
- [ ] No production database or live service has been contacted
