# Learnspace Spring Boot Backend

This is the Java migration target for Learnspace. It maps the existing
PostgreSQL schema and implements authentication plus student, teacher,
administrator, and academic APIs. Express continues to serve the frontend and
all endpoints that have not been explicitly routed through the development
proxy.

See [the verified migration plan](docs/MIGRATION_PLAN.md) for the existing
route inventory, schema findings, supported scope, risks, and phased roadmap.
See the [API compatibility inventory](docs/API_COMPATIBILITY.md) and
[local verification report](docs/LOCAL_VERIFICATION.md) for endpoint status
and tested workflows.

## Stack

- Java 21 and Spring Boot 3.5.16 (latest stable release compatible with the
  requested JUnit 5 test stack)
- Spring MVC, Spring Security, Spring Data JPA, Hibernate, Bean Validation
- PostgreSQL, Flyway (prepared but not enabled until additive migrations are
  reviewed), JJWT, and Springdoc OpenAPI
- JUnit Jupiter 5 and Mockito, with integration tests against a dedicated
  PostgreSQL database
- Maven and a multi-stage Docker image

## Requirements and local setup

Install JDK 21 and Maven 3.6.3 or later. Use a separate development PostgreSQL
database; do not point this starter at the production database.

PowerShell example:

```powershell
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/learnspace_dev"
$env:SPRING_DATASOURCE_USERNAME = "postgres"
$env:SPRING_DATASOURCE_PASSWORD = "<local-development-password>"
$env:JWT_SECRET = "<at-least-32-random-bytes-for-local-development>"
$env:CORS_ORIGIN = "http://localhost:5000,http://127.0.0.1:5000"
$env:LEARNSPACE_REGISTRATION_OPEN = "true"
mvn spring-boot:run
```

The database URL must use JDBC format. Credentials are environment variables;
never commit them. For Render, set the `SPRING_DATASOURCE_*` variables from a
dedicated database connection and configure `PORT` as supplied by the
platform. Configure `JWT_SECRET` with at least 32 random bytes and retain the
existing value during token-compatible cutover if it meets the key length.
`JWT_EXPIRES_IN` accepts a Spring duration such as `PT168H` or `7d` and defaults
to seven days. `LEARNSPACE_REGISTRATION_OPEN` defaults to `true`. The existing
Node server can continue to use its own `DATABASE_URL` and `PG*` variables
during parallel migration.

## Endpoints

| Method and path | Request | Response |
|---|---|---|
| `POST /api/auth/register`, `POST /register` | `name`, `email`, `phone`, `dob` (YYYY-MM-DD), `password`, optional `confirmPassword` and `designation` | 201 with `success`, `message`, and `user` containing `id`, `name`, `email`, `designation`, and `role`. The student account is active. |
| `POST /api/auth/register-teacher` | Same fields with required `designation` and optional `degrees` containing up to 10 objects with `degree`, `university`, and `year` | 201 with `success`, `message`, and `user` containing `id`, `name`, `email`, `role`, and `is_active: false`. |
| `POST /api/auth/login`, `POST /login` | `email`, `password` | 200 with `success`, `message`, `token`, and `user` containing `id`, `name`, `email`, `role`, and `designation`. Supports active student, teacher, and admin accounts. |
| `POST /api/admin/login` | `email`, `password` | Same 200 response fields. Requires an active administrator. |
| `POST /api/auth/forgot-password`, `POST /forgot-password` | Body optional | 501 with the existing email-delivery-unavailable message. |
| `GET /api/students/profile` | Student Bearer JWT | 200 with `success` and `data` containing the public profile fields. |
| `PUT /api/students/profile` | Student Bearer JWT; `name`, `phone`, `dob`, `designation` | 200 with `success`, `message`, and the updated profile; invalid fields return 400. |
| `GET /api/students/billing` | Student Bearer JWT | 200 with the existing billing profile, enrolled courses, read-only payment history, and honest unavailable-payment state. |
| `GET /api/students/dashboard` | Student Bearer JWT | 200 with `success` and the existing dashboard counts, notifications, and recent courses. |
| `GET /api/students/courses` | Student Bearer JWT | 200 with `success`, visible courses in `data`, and the student's `enrollments`. |
| `GET /api/students/progress/{courseId}` | Student Bearer JWT | 200 with `success` and `data.courseId`, `data.progress`, and `data.completed`; 400 for invalid IDs and 404 when no owned enrollment exists. |
| `POST /api/students/enroll` | Student Bearer JWT; JSON `{ "courseId": 123 }` | 201 with `success`, `message`, and the created `data` enrollment; 400 for invalid/duplicate enrollment and 404 for unavailable courses. |
| `GET /api/students/exam-results` | Student Bearer JWT | 200 with the authenticated student's saved browser-scored results, newest first. |
| `POST /api/students/exam-results` | Student Bearer JWT; score, total points, time, and answer summary | 201 with the saved result; validates score bounds, answer fields, time, and score/answer consistency. Results remain unverified browser-calculated data. |
| `GET /api/students/certificates` | Student Bearer JWT | 200 with the authenticated student's certificates. |
| `POST /api/students/certificates` | Student Bearer JWT; JSON `{ "courseId": 123 }` | 201 for a newly issued certificate, 200 when reusing an existing certificate, 409 until course completion, and 404 for an unavailable or unowned enrollment. |
| `GET /api/students/certificate/{courseId}` | Student Bearer JWT | 200 for the authenticated student's certificate; 400 for invalid IDs and 404 when none exists. |
| `GET /api/teachers/dashboard` | Teacher Bearer JWT | 200 with owned-course, enrollment, submission, and monitoring counts. |
| `GET /api/teachers/courses`, `/assignments`, `/students`, `/proctor-logs` | Teacher Bearer JWT | 200 with records scoped to the teacher's courses and ownership. |
| `POST /api/teachers/courses` | Teacher Bearer JWT; title and optional course metadata | 201 with a pending course submitted for admin approval; title must be 1-120 characters. |
| `POST /api/teachers/assignments` | Teacher Bearer JWT; owned `course_id`, title, deadline, marks, and optional description | 201 with the published assignment; course ownership, date, description, and marks are validated. |
| `GET /api/teachers/attendance?course_id=123&date=YYYY-MM-DD` | Teacher Bearer JWT | 200 with the full enrolled roster and any saved statuses; 400 for invalid input and 404 for unowned courses. |
| `POST /api/teachers/attendance` | Teacher Bearer JWT; course, date, and one record per enrolled student | 200 with saved attendance; validates ownership, complete roster, unique students, status, and remarks. |
| `GET /api/teachers/reports?start_date=YYYY-MM-DD&end_date=YYYY-MM-DD` | Teacher Bearer JWT | 200 with attendance and assignment aggregates for owned courses; 400 for invalid date ranges. |
| `GET /api/admin/stats`, `/students`, `/teachers` | Admin Bearer JWT | 200 with dashboard totals and public account records; password hashes are never returned. |
| `POST /api/admin/students/toggle-status`, `/teachers/toggle-status` | Admin Bearer JWT; JSON `{ "id": 123 }` | 200 with the new `is_active` value; updates the JSON mirror and matching PostgreSQL account if present. |
| `GET /api/admin/courses`, `/categories`, `/enrollments`, `/assignments`, `/reports`, `/notifications` | Admin Bearer JWT | 200 with the corresponding JSON records or aggregate report. |
| `POST /api/admin/courses`, `/categories`, `/notifications` | Admin Bearer JWT; resource-specific fields | 201 with the created record and existing message contract. |
| `PUT /api/admin/courses/{id}/status` | Admin Bearer JWT; JSON `{ "status": "published" }` | 200 with the updated course; 404 if missing. |
| `DELETE /api/admin/courses/{id}`, `/categories/{id}` | Admin Bearer JWT | 200 with the existing deletion message. |
| `GET /api/admin/settings` | Admin Bearer JWT | 200 with stored settings merged over existing defaults. |
| `POST /api/admin/settings` | Admin Bearer JWT; `platform_name`, `support_email`, and/or `registration_open` | 200 with updated settings; invalid or empty updates return 400. |
| `POST /api/feedback`, `/submit-feedback` | Student Bearer JWT; `subject`, `feedback`, `rating` | 200 when stored; validates subject/message lengths and rating 1-5. |
| `POST /api/admission`, `/submit-admission` | Public; applicant details | 200 when stored; validates required fields, date, email, CGPA, and year of passing. |
| `POST /api/log`, `/monitor-event` | Student Bearer JWT; event metadata and optional base64 PNG/JPEG | 200 with existing monitor-event response; event and details are bounded, images require a matching signature and are size-limited. |
| `GET /api/logs` | Admin Bearer JWT | 200 with the latest 50 logs from PostgreSQL when available, otherwise JSON. |
| `GET /actuator/health` | None | Public health status. Component details are hidden. |
| `GET /actuator/health/liveness`, `GET /actuator/health/readiness`, `GET /actuator/info` | None | Public operational endpoints. |
| `GET /v3/api-docs`, `GET /swagger-ui.html` | None | Public OpenAPI specification and Swagger UI. |

Auth errors use `{"success":false,"message":"..."}`. Registration returns 400
for invalid or duplicate input and 403 when disabled. Login returns 400 for
missing credentials and 401 for invalid credentials. Admin login returns 403
for an unavailable or non-admin account and 401 for a wrong password on an
eligible account.

JWTs use HS256 and the Express `id`, `email`, `name`, and `role` claims.
Protected requests accept `Authorization: Bearer <token>` or the legacy raw
token header. Spring reloads the account from PostgreSQL on each protected
request and checks its ID, role, and active status. Missing tokens and changed
accounts return 401. Expired or invalid tokens and wrong roles return 403.
All implemented `/api/students/**` handlers enforce the student role. All
implemented `/api/teachers/**` handlers enforce the teacher role. Protected
`/api/admin/**` business handlers enforce the admin role.

The student profile reads and updates the existing PostgreSQL `users` row.
When the legacy store is configured, profile updates also refresh matching
`users.json` records so teacher roster/attendance reads see the current profile.
Billing reads payment history from PostgreSQL and enrolled courses from JSON.
Student, teacher, and admin dashboard, course, exam-result, certificate,
assignment, attendance, and proctor-log workflows read the existing JSON
datasets. Feedback, admission, and monitoring writes mirror into JSON and try
PostgreSQL when JDBC is available. Enrollment, exam-result, certificate,
teacher-course, assignment, attendance, category, notification, and settings
writes use atomic file replacement. Practice-result submission also inserts
the summary row into PostgreSQL `exam_submissions` when JDBC is available.
That table has no answer payload, so the JSON record remains the API source.
The insert does not set `passed` or `exam_id`, and `verified` stays false
because the score is still browser-calculated. A database failure is logged
and does not discard the JSON result.
`LEARNSPACE_LEGACY_DATA_DIR` selects their directory and defaults to
`../server/data`, relative to the Spring process working directory. Atomic
replacement prevents readers from seeing partially written files. Do not send
writes to Express and Spring
simultaneously: the legacy Node writer does not participate in a cross-process
lock. Frontend traffic remains on Express; production cutover requires a
single-writer plan and verified shared/persistent data storage. When that
directory is configured, an explicitly stored `registration_open` setting
overrides the registration environment fallback for Spring registration.
Monitor images are saved under `learnspace.monitor.images-dir`, defaulting to
`../design/monitor_events/images`; configure persistent storage and retention
before deployment.

## Development-only API proxy

The environment variable is still named `LEARNSPACE_SPRING_STUDENT_ORIGIN`.
In `NODE_ENV=development` it now forwards every implemented Learnspace API
route to a loopback Spring origin, including student, teacher, administrator,
academic, and legacy alias routes. `GET /api/health` stays on Express because
its response shape differs from Spring Actuator. Static files and unknown
paths also stay on Express. This is 56 of the 57 Express business/API
method-path patterns; `GET /api/health` is the remaining Express route.
Forwarding configuration is not proof of compatibility: only the workflows
listed in [local verification](docs/LOCAL_VERIFICATION.md) have been tested
against the running proxy.

Set `LEARNSPACE_SPRING_STUDENT_ORIGIN=http://127.0.0.1:8080` in the Express
process. Spring and Express must use the same development JWT secret,
PostgreSQL database, and legacy JSON directory. Responses carry
`X-Learnspace-Backend` (`spring`, `express`, or `express-fallback`).

Reads fall back to Express when Spring is unreachable or returns 502, 503, or
504. Writes do not fall back. A failed write returns Spring's response, or
HTTP 503 when Spring cannot be reached, so Express does not apply the same
change again. While the proxy is enabled, Spring is the sole writer for the
shared JSON datasets. Do not run another process that writes those files at
the same time.

Student profile dates use the calendar date. Express formats PostgreSQL `DATE`
values with local year, month, and day. Spring maps the column to `LocalDate`
and returns `YYYY-MM-DD`. The earlier one-day mismatch came from serializing
a JavaScript `Date` with `toISOString()`.

The proxy setting is rejected unless `NODE_ENV=development`. Disable it by
unsetting `LEARNSPACE_SPRING_STUDENT_ORIGIN` and restarting Express. With the
variable unset, every API route stays on Express.

## Build and tests

```powershell
mvn test
mvn package
```

Plain `mvn test` runs unit, security, and MockMvc API tests. PostgreSQL-backed
tests run only when explicitly enabled. To run them, create an empty
development database and apply
the checked-in migrations from this directory:

```powershell
createdb -h localhost -U postgres learnspace_migration_test
psql -h localhost -U postgres -d learnspace_migration_test -v ON_ERROR_STOP=1 `
  -f ../db/migrations/001_initial_schema.sql -f ../db/migrations/002_teacher_qualifications.sql
$env:LEARNSPACE_TEST_DB_URL = "jdbc:postgresql://localhost:5432/learnspace_migration_test"
$env:LEARNSPACE_TEST_DB_USER = "postgres"
$env:LEARNSPACE_TEST_DB_PASSWORD = "<local-development-password>"
mvn '-Dlearnspace.postgres.tests=true' test
```

The initialization scripts include demo seed records. Use them only to
initialize a fresh development database. The tests roll back fixture writes.
The migration was verified against a separate local PostgreSQL 18.7 database
initialized with both migrations. The suite covers all 12 mappings, JSONB and
database defaults, a foreign-key round trip, auth contracts, and
Express-generated bcrypt and JWT fixtures. A live HTTP check also confirmed
that Node's `jsonwebtoken` verifies a Spring-issued login token.

## Remaining compatibility issues

- Spring authenticates PostgreSQL users. Express accounts stored only in its
  JSON fallback need reconciliation before cutover.
- Teacher registration, admin-list visibility, approval, activation, and
  subsequent login are covered by PostgreSQL integration and browser checks.
  Account reconciliation is still required before cutover.
- When `LEARNSPACE_LEGACY_DATA_DIR` is configured, Spring reads the persisted
  `registration_open` setting from the shared legacy JSON directory; otherwise
  it uses `LEARNSPACE_REGISTRATION_OPEN`. Preserve a single writer for this
  settings file while the development proxy is active.
- The login and registration requests support the current JSON clients.
  Express also accepts URL-encoded bodies. Spring expects JSON for these
  requests. Malformed JSON and incorrectly typed fields return a common 400
  message. Legacy auth URLs are registered at the exact paths shown above.
- The frontend still needs Express for static assets, `GET /api/health`, and
  every API unless the development proxy is enabled. Production cutover,
  password-reset email delivery, and a Spring-compatible `/api/health`
  response remain pending.
- Student enrollment and the other academic datasets remain JSON-backed.
  With the development proxy enabled, those writes go to Spring only. Without
  it, Express remains the writer. The two processes must not write the same
  dataset at the same time.
- Representative browser/API workflows cover student registration, login,
  catalog, enrollment, profile DOB, practice-exam results, certificates, and
  billing; teacher registration/approval, course and assignment operations,
  attendance, reports, dashboard, and the enrolled-student roster; and admin
  dashboard, approval, course/category administration, notifications,
  settings, and reports. All 26 proxied GET API patterns and 17 representative
  mutation requests matched between Spring and Express. Profile updates also
  refresh the legacy user mirror used by teacher roster/attendance reads.
  Not every write route or browser workflow is certified. Teacher proctor-log
  access returned an empty list; monitoring records are not currently linked
  to a teacher or course.
  Student assignment submission/grading, official server-scored exams,
  payment processing, and endpoint-by-endpoint comparison for all 56 proxied
  patterns remain unsupported or unverified. Migration is not complete. See
  the verification report for exact results, cleanup, and rollback.

## Docker

Build from this directory:

```powershell
docker build -t learnspace-backend .
```

Run it with the same environment variables as local setup. The container runs
as a non-root user and does not contain application secrets. Set
`LEARNSPACE_LEGACY_DATA_DIR` to an existing mounted directory containing the
legacy JSON datasets; the default `../server/data` path is not included in the
image. The enrollment endpoint writes to this directory, so use persistent
storage and keep Express and Spring from writing to the same dataset
simultaneously.

## Data safety

Hibernate uses `ddl-auto: validate`. Flyway and SQL initialization are disabled
at application startup. The 12 entities use the existing tables and foreign
keys. Registration and student profile updates use the existing `users` table;
the profile update changes only name, phone, date of birth, and designation.
Registration uses the existing identity, UUID, avatar, and timestamp defaults.
Other repositories expose read mappings for later phases.
