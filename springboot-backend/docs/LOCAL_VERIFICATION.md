# Learnspace local verification

> Historical checkpoints below are retained for context. The "Latest
> verification" section at the end supersedes their proxy route count, test
> totals, and student-profile DOB finding.

Verified on 3 December 2026 using Java 21, Maven 3.9.12, Node.js 24.19.0,
npm 11.17.0, and PostgreSQL 18.7. Docker Desktop's CLI was installed, but its
Linux engine was stopped. The local PostgreSQL binary worked independently.

| Service | Verified status |
|---|---|
| Express and frontend | Running on http://localhost:5000/ from `npm.cmd start`. Express serves `design/` and the browser makes same-origin API calls to Express. |
| Spring Boot | Running on http://127.0.0.1:8080/ from `spring-boot:run`. Actuator health returned `UP`. Swagger UI is at `/swagger-ui.html`. |
| PostgreSQL | Running on loopback port 55439. Both backends connected to the local `learnspace_migration_test` database. JDBC and node-postgres confirmed PostgreSQL 18.7 and all 12 public tables. A direct query confirmed schema usage, user table read/write permissions, and sequence usage. |
| Express JSON state | Temporary `DATA_DIR` populated with synthetic users and workflow fixtures. |

Both servers and the development database were left running. The Express
startup banner initially reported fallback while the asynchronous pool check
was still running. The subsequent connection log and `/api/health` confirmed
the database connection. No startup errors required a server code or
configuration change. Production configuration, data, and deployment were
outside this verification.

## Test results

| Check | Result |
|---|---|
| Maven test | 11 passed, 0 failed, 0 skipped, including 6 PostgreSQL integration tests. |
| Maven package | Earlier package build succeeded with the PostgreSQL test setup. |
| Express `npm.cmd test` | Existing isolated security and integration suite passed, including a rerun after the dashboard fix. |
| Live HTTP smoke | 58 expected HTTP responses across the running servers. Checked JSON bodies, positive and negative auth, bcrypt compatibility, JWTs issued by each server and accepted by the other, and PostgreSQL writes for users and practice results. |
| Static assets | 13 pages and 35 distinct same-origin assets checked, 0 failures. |
| Browser | Visual landing page check, student login/dashboard/logout, teacher login and saved attendance display, and admin login and dashboard. The observed browser console showed no warnings or errors on those paths. |

## Features

| Feature | Express | Spring Boot |
|---|---|---|
| Student registration and login | Working. Duplicate registration returned 400 and a wrong password returned 401. | Working. Registration, login, and legacy aliases covered by Maven and live checks. |
| Teacher applications and login | Working. An inactive applicant was denied login until the admin approved the application. | Application and login work. Spring admin listing/status APIs are implemented; browser still uses Express and its JSON mirror for applications. |
| Student dashboard and profile | Working. Browser displayed the fixture's enrollment and certificate counts. | Dashboard and profile GET/PUT now implemented and MockMvc-tested. |
| Teacher dashboard and core management | Working. Dashboard and browser teacher workspace checked. | Dashboard, course, assignment, roster, attendance, report, and proctor-log APIs are implemented in Spring and MockMvc-tested; browser still uses Express. |
| Administrator dashboard and management | Working. Browser loaded fixture counts and recent courses. | Stats, public student/teacher lists, status toggles, catalog/category management, reports, notifications, and settings are implemented and MockMvc-tested; browser still uses Express. |
| Course management | Working. Created a pending course as teacher and published it as administrator. The published course appeared in the student catalog. | Student, teacher, and admin course APIs are implemented and MockMvc-tested; browser still uses Express. |
| Student enrollment and progress | Working. Enrollment succeeded and duplicate enrollment returned 400. | Enrollment and progress APIs implemented and MockMvc-tested against isolated JSON fixtures; frontend still uses Express. |
| Feedback, admissions, and monitoring logs | Feedback, admission submissions, and monitoring logs were not part of the earlier browser workflow check. | Validation, JSON writes, monitor-event role checks, image handling, admin log access, and legacy aliases are covered by `AcademicApiTest`. Feedback/admission/log SQL persistence is covered against the dedicated local PostgreSQL test database; browser routing remains unverified. |
| Assignments and attendance | Working for teacher assignment creation/listing and attendance save/read. Browser displayed the saved attendance. Assignment submission and grading have no verified workflow. | Teacher-side APIs implemented in Spring and MockMvc-tested; student submission/grading remain Express. |
| Examinations | Practice result submission worked. PostgreSQL contained the submitted row and the history endpoint returned results. Official server-scored exams and live camera/proctoring were outside the verified workflow. | Browser-scored exam history/submission implemented and MockMvc-tested; PostgreSQL mirror and browser cutover remain unverified. |
| Certificates | Working. Incomplete enrollment returned 409. After marking the isolated fixture complete, issuance and retrieval succeeded. | Issue/list/retrieve implemented and MockMvc-tested; browser still uses Express. |
| Logout and protected routes | Student and admin browser logout worked. The signed-out student shell showed a login prompt with no private dashboard data. Protected APIs rejected missing/invalid tokens and wrong roles. | Protected route authorization works. The frontend logout flow belongs to Express. |
| Password reset | HTTP 501. Email delivery is unconfigured. | Same HTTP 501 response. |

## Live endpoints checked

- Express system and authentication. `GET /api/health`; `POST /register`,
  `/api/auth/register`, `/api/auth/register-teacher`, `/api/auth/login`,
  `/api/admin/login`, and `/api/auth/forgot-password`.
- Express student. `GET /api/students/{dashboard,profile,billing,courses,exam-results,certificates}`
  and `/api/students/certificate/{courseId}`; `POST /api/students/{enroll,exam-results,certificates}`.
- Express teacher. `GET /api/teachers/{dashboard,courses,assignments,attendance,reports}`;
  `POST /api/teachers/{courses,assignments,attendance}`.
- Express admin. `GET /api/admin/stats`; `POST /api/admin/teachers/toggle-status`;
  `PUT /api/admin/courses/{id}/status`.
- Spring Boot system and auth. `GET /actuator/health`, `/actuator/health/liveness`,
  `/actuator/health/readiness`, `/actuator/info`, `/v3/api-docs`, and
  `/swagger-ui.html`; `POST /api/auth/{register,register-teacher,login,forgot-password}`,
  `/api/admin/login`, `/register`, `/login`, and `/forgot-password`.
  Also checked the Spring role restrictions on `/api/students/profile` and
  `/api/teachers/dashboard`.
- Spring student APIs were exercised through MockMvc for
  `GET /api/students/{dashboard,courses,progress/{courseId}}` and
  `GET /api/students/{billing,exam-results,certificates,certificate/{courseId}}`,
  `POST /api/students/{enroll,exam-results,certificates}`, and profile GET/PUT;
  PostgreSQL was not used for these tests.
- Spring teacher APIs were exercised through MockMvc for dashboard, courses,
  assignments, students, attendance GET/POST, reports, and proctor logs using
  isolated JSON fixtures; PostgreSQL and browser routing were not used.
- Spring admin APIs were exercised through MockMvc for dashboard statistics,
  user lists/status toggles, catalog/category operations, reports,
  notifications, and settings using isolated fixtures; PostgreSQL and browser
  routing were not used.

## Fixes verified

The Express admin dashboard used a hard-coded identity and hard-coded health
claims. Its Active Courses card counted all courses, including pending ones.
[Dashboard markup](../../design/admin/html/dashboard.html) and
[dashboard JavaScript](../../design/admin/js/dashboard.js) now display the
signed-in profile, use the health and stats API responses for database and
admin status, and count published courses. The separate proctoring service
shows that its status is unavailable. The browser confirmed one active
course with two total courses, one of which was pending. Other admin pages
still have static identity headers.

## Commands and output

These are the commands run in PowerShell, with the process-specific database
settings pointed at the local test instance and a generated development JWT
secret supplied to each server. PostgreSQL reused the development cluster
prepared with migrations 001 and 002 in the preceding migration step.

```powershell
# From the repository root
$root = "$env:TEMP/learnspace-tools"
& "$root/pg/bin/pg_ctl.exe" -D "$root/pgdata" -l "$root/postgres.log" -o "-h 127.0.0.1 -p 55439" -w start
$env:LEARNSPACE_TEST_DB_URL = "jdbc:postgresql://127.0.0.1:55439/learnspace_migration_test"
$env:LEARNSPACE_TEST_DB_USER = "learnspace_dev"
$mvn = "$root/apache-maven-3.9.12/bin/mvn.cmd"
& $mvn -f springboot-backend/pom.xml '-Dlearnspace.postgres.tests=true' test
& $mvn -f springboot-backend/pom.xml '-Dlearnspace.postgres.tests=true' package
npm.cmd test

# In the Spring Boot process, from springboot-backend
# PORT=8080, SERVER_ADDRESS=127.0.0.1, and local SPRING_DATASOURCE_* settings
& $mvn spring-boot:run

# In the Express process, from the repository root
# PORT=5000, NODE_ENV=development, local DATABASE_URL and temporary DATA_DIR
npm.cmd start

# From the repository root. The live fixture script uses a fresh test database
# and fresh Express DATA_DIR for a repeat run.
Get-Content "$root/qa-live-api.js" -Raw | node -
Get-Content "$root/qa-assets.js" -Raw | node -
node --check design/admin/js/dashboard.js
```

```text
Tests run: 11, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
Isolated LMS security and integration tests passed.
Passed 58 HTTP checks.
13 pages and 35 distinct same-origin static assets checked; 0 failed.
Admin stats fixture: 2 total courses, 1 published.
```

Student profile GET/PUT, dashboard, catalog, progress, enrollment, billing,
exam results, and certificates are implemented in Spring. Before routing
browser traffic to Spring, verify all affected browser flows, reconcile
JSON-only accounts and teacher approval state, and establish a
single-writer/persistent-storage cutover plan.

## Student, teacher, admin, and academic API follow-up verification

The current workspace was verified after the original environment check above.
The installed shell had Java 21 but no Maven command, so Maven 3.9.9 was
downloaded to the temporary directory (not added to the repository).

| Check | Result |
|---|---|
| Targeted `StudentReadApiTest` | 9 passed, 0 failed, 0 skipped, including exam result and certificate workflows. |
| Targeted `TeacherApiTest` | 5 passed, 0 failed, 0 skipped. |
| Targeted `AdminApiTest` | 4 passed, 0 failed, 0 skipped, including persisted settings controlling Spring registration. |
| Targeted `AcademicApiTest` | 3 passed, 0 failed, 0 skipped. |
| Targeted `PostgresStudentReadTest` | 5 passed, 0 failed, 0 skipped against PostgreSQL, including profile and billing reads plus feedback, admission, and monitoring persistence. |
| Full Maven test suite | 37 run, 0 failed, 0 errors, 0 skipped; 11 PostgreSQL-dependent tests passed against the dedicated local migration-test database. |
| Maven package | `-DskipTests package` succeeded from an isolated copy of the current sources, including the academic module. Repackaging in the workspace target previously failed because Windows could not rename the generated JAR. |
| Express `npm.cmd test` | Existing isolated security/integration suite passed, including student dashboard, course, and enrollment behavior. |
| Initial frontend routing/browser check | Not performed at that checkpoint; see the development-proxy browser verification below. Frontend source remains unmodified. |
| Production database/deployment | Not contacted or changed. |

The current full Maven test run passed in the workspace with PostgreSQL
integration tests enabled. At this checkpoint, frontend/browser workflows had
not yet been retested against Spring; see the later proxy verification below.
Repackaging in the existing
Windows `target` directory could not rename its generated JAR; the same source
successfully packaged from an isolated temporary copy. The cause of the
workspace artifact rename issue remains undetermined.

## Historical: development-only student proxy integration follow-up

The browser was tested against Express on port `15002`, with the development
proxy targeting Spring Boot on port `18080`. Both processes used the dedicated
local `learnspace_migration_test` PostgreSQL database and the same temporary
legacy-data directory. No production database or deployment setting was used.

| Check | Result |
|---|---|
| Express proxy test | Passed. Covers shared login forwarding, the seven student read routes, Spring authorization responses, outage fallback, development-only enforcement, and keeping mutations on Express. |
| Full Express suite (`npm.cmd test`) | Passed, including the isolated API/security tests and the proxy tests. |
| Full Maven suite | 37 tests, 0 failures, 0 errors, 0 skipped; 11 PostgreSQL-backed tests passed against the dedicated local database. |
| Student login and dashboard | Browser login succeeded via Spring; dashboard and course catalog displayed the synthetic fixture account/course. Spring-issued JWTs worked for proxied reads. |
| Enrollment/write boundary | Enrollment returned HTTP 201 from Express. Reloading the catalog returned the new enrollment from Spring, confirming Express remains the sole JSON writer while Spring serves reads. |
| Student status, profile, exam results, certificates, and billing pages | Loaded in the browser. Status showed the active enrollment; profile loaded; exam results and certificates rendered their expected empty states; billing showed recorded enrollment and no configured payment provider. |
| API response comparison | Dashboard, courses, billing, progress, exam-results, certificate-list, and certificate-detail reads were compared across Spring, Express, and the proxy. The detail route returned the expected 404 because no certificate had been issued. An invalid-token dashboard request returned 403 from Spring. |
| Production and frontend source | No production data/deployment changes and no frontend source or visual changes. |

At that checkpoint, the development proxy covered **8 method/path patterns**:
shared `POST /api/auth/login` and seven student `GET` routes. This routing
configuration was later expanded; see the latest verification below.

**Historical compatibility issue (fixed below):** Spring returned DOB
`2001-01-01` while Express returned `2000-12-31` for a synthetic PostgreSQL
account. The date-only serialization mismatch was corrected and re-tested.
Certificate-detail 404 above was an expected empty-data result, not a defect.

To roll back the development proxy, remove
`LEARNSPACE_SPRING_STUDENT_ORIGIN` from the Express process environment and
restart Express. No frontend changes need reverting. The exact final test
commands were:

```powershell
$env:LEARNSPACE_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:55439/learnspace_migration_test'
$env:LEARNSPACE_TEST_DB_USER = 'learnspace_dev'
$env:LEARNSPACE_TEST_DB_PASSWORD = ''
& "$env:TEMP\learnspace-apache-maven-3.9.9\apache-maven-3.9.9\bin\mvn.cmd" `
  -f springboot-backend\pom.xml '-Dlearnspace.postgres.tests=true' test
npm.cmd test
```

## Latest verification: expanded proxy and role workflows

Verified on 3 December 2026 against the current workspace sources. Java 21,
Maven 3.9.9, Node.js 24.19.0, npm 11.17.0, and the dedicated local PostgreSQL
database `learnspace_migration_test` on `127.0.0.1:55439` were used. Spring
Boot ran on port `18080`; Express and its development proxy ran on port
`15002`. The local PostgreSQL test service remains separate from production.

| Check | Result |
|---|---|
| Full Maven suite with PostgreSQL tests enabled | **39 passed, 0 failed, 0 errors, 0 skipped**; 12 PostgreSQL-backed tests passed. |
| Full Express suite (`npm.cmd test`) | Passed: date-only timezone regressions, isolated API/security tests, and proxy routing/fallback/write-isolation tests. |
| Isolated live API smoke suite | **58 HTTP checks passed** against the development proxy and direct Spring endpoints, including expected authentication/validation failures, student/teacher workflows, health, Actuator, OpenAPI, and Swagger. |
| Frontend static checks | **13 pages and 39 distinct same-origin assets checked; 0 failed** through the isolated Express server. |
| GET response parity | All **26 proxied GET API patterns** were compared directly between Express and Spring using the same isolated database and JSON data. Status codes and canonicalized JSON bodies matched for all 26. `GET /api/health` is Express-only by design. |
| Mutation response parity | **17 representative write requests** across student profile/enrollment/exam/certificate, teacher course/assignment/attendance, admin course/category/notification/settings, and academic feedback/admission/monitoring were compared against Express. All status codes and response bodies matched after excluding generated timestamps and time-based IDs. This is representative parity, not a comparison of every write route. |
| Login/JWT compatibility | Student, teacher, and admin login response contracts matched after excluding generated token values. Student JWTs issued by either backend were accepted by the other. |
| Profile date regressions | Express date-only formatter passed under UTC, Asia/Kolkata, and America/Los_Angeles; Spring profile serialization timezone test passed as part of Maven. |
| Profile-to-roster compatibility | Live parity uncovered that a Spring profile update changed PostgreSQL but left the legacy `users.json` name stale, which affected teacher attendance roster output. Spring now mirrors profile fields into the matching JSON user record; a regression test checks the mirror and the live Express/Spring attendance responses matched afterward. |
| Teacher registration and approval lifecycle | PostgreSQL-backed MockMvc test passed: Spring registration mirrors the teacher into the temporary `users.json`, admin listing exposes the account without its password hash, approval activates the PostgreSQL account, and the teacher can then log in. A JSON-only duplicate email is also rejected. Temporary test data is isolated and removed. |
| Browser profile workflow through current proxy | Student profile editor loaded DOB `2001-02-03`; editing and saving the profile succeeded. A follow-up browser-issued API PUT and GET returned HTTP 200 with `X-Learnspace-Backend: spring`; the stored DOB was `2002-03-04`. |
| Student exam, certificate, and billing workflows | Synthetic student registration/login, enrollment, unanswered practice-exam submission/results, billing display, certificate issue, and certificate retrieval succeeded through Spring. The result was 0/250 and remains browser-calculated/unverified. |
| Teacher browser and API workflows | Teacher registration was denied while pending; admin approval enabled login. Teacher-owned course creation/publication, assignment creation/listing, attendance save/read, reports, and dashboard were exercised in earlier browser runs. In this run, a teacher-owned course was published, a synthetic student enrolled, and `/api/teachers/students` returned that student through Spring. An initial exploratory enrollment used `course_id` and correctly received 400; the existing request contract uses `courseId`, and the corrected request returned 201. `/api/teachers/proctor-logs` returned HTTP 200 with an empty list. A student monitoring event was accepted, but current log records do not associate it with a teacher or course, so it was not visible in that teacher-scoped list. |
| Administrator browser workflows | Admin login/dashboard worked. Course, enrollment, and assignment lists loaded. Category creation and deletion, settings save and restoration, notification broadcast/listing, and reports were exercised. Report totals were populated after the page's asynchronous API load. Teacher approval and course publishing were also verified in prior browser runs. |
| QA harness correction | An initial run of the temporary live script stopped on a stale assertion expecting 404 for a registered Spring profile; the current contract correctly returns 200. The expectation was corrected in-memory, and the complete 58-check rerun passed. No application code was changed for this correction. |
| Proxy route inventory | Express has 57 API method/path patterns including `GET /api/health`; Spring and the development proxy cover the other 56. This is configured coverage, not certification of every contract. |
| Backend attribution | Proxied student and teacher requests returned `X-Learnspace-Backend: spring`; paired read comparisons used the direct Express-only service as the baseline. Not every route was individually instrumented or contract-compared. |
| Remaining unverified behavior | All 26 proxied GET patterns and 17 representative mutations have paired response comparisons. Not every mutation or browser workflow is certified. Student assignment submission/grading, official server-scored exams, payment processing/invoices, password-reset email, and production data reconciliation/cutover remain unsupported or unverified. |
| Production data, deployment, and frontend visuals | Not changed. No frontend source or production environment was modified. |

All browser and live API checks used synthetic accounts and the dedicated test
database. Cleanup completed across the browser and live-QA runs: 14 synthetic
account rows, three associated exam submissions, and one monitoring log were
removed; no rows from those QA runs remained. The subsequent paired-mutation
run used separate Express and Spring JSON stores and removed its three
synthetic accounts, four exam-submission rows, four feedback rows, four
admission rows, and four monitoring rows. Both exact temporary JSON
directories, including short-lived test tokens, were removed. The isolated
processes on ports 18080 (Spring), 15002 (Express proxy), and 15003
(Express-only comparison) were stopped. Pre-existing services on ports 8080
and 5000 remained listening. Do not infer complete migration from these
representative browser workflows or response comparisons alone.

Exact test commands:

```powershell
$env:LEARNSPACE_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:55439/learnspace_migration_test'
$env:LEARNSPACE_TEST_DB_USER = 'learnspace_dev'
$env:LEARNSPACE_TEST_DB_PASSWORD = ''
$mvn = Join-Path $env:TEMP 'learnspace-tools\apache-maven-3.9.12\bin\mvn.cmd'
& $mvn -f springboot-backend\pom.xml '-Dlearnspace.postgres.tests=true' test
npm.cmd test
```

For development rollback, first stop sending requests to Spring, unset
`LEARNSPACE_SPRING_STUDENT_ORIGIN`, and restart Express. Keep the existing
`DATA_DIR` and `LEARNSPACE_LEGACY_DATA_DIR` aligned and take a backup before
switching writers; never allow Express and Spring to write the same JSON
datasets concurrently. This setting is development-only; production routing
was not changed.
