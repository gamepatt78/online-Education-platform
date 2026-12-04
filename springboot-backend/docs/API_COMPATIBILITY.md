# Learnspace API compatibility inventory

The route counts below count HTTP-method/path patterns, treating aliases as
separate routes and parameterized paths as one pattern. Express exposes 58 API
patterns, including `GET /api/health` and `GET /api/ready`. Spring implements and the
development proxy is configured for the other 56. A proxy mapping means the
request is forwarded; it does not certify response compatibility or a full
browser workflow. See [local verification](LOCAL_VERIFICATION.md) for what
has actually been tested. Representative student, teacher, and administrator
workflows have now been exercised in a development browser through the proxy;
student practice-exam, certificate, and billing flows and additional admin
category, settings, notification, and report flows are included. All 26
proxied GET API patterns were compared directly with Express; status codes and
canonicalized response bodies matched for every pattern. Seventeen
representative mutation requests across student, teacher, administrator, and
academic APIs were also compared live; status codes and response bodies
matched after excluding generated timestamps and time-based IDs. This is
sampled mutation parity, not a paired comparison of every write route.
Teacher roster access was verified with an enrolled synthetic student; the
teacher proctor-log read returned an empty list, and student monitoring events
are not currently associated with a teacher or course. These checks are not
complete endpoint-by-endpoint certification and do not complete migration; see
[local verification](LOCAL_VERIFICATION.md) for the exact results and limits.

The table groups every API route registered in Express. Paths in a row are
relative to the prefix shown. Status describes the Spring implementation,
while the routing configuration controls which backend serves a browser.

| Prefix | Methods and routes | Access | Current source and contract | Spring status |
|---|---|---|---|---|
| `/api` | GET `/health` | Public | Express runtime and PostgreSQL pool status; Spring Actuator has a different response shape | Express only; intentionally outside the development proxy |
| `/api` | GET `/ready` | Public | Express runs a PostgreSQL query and returns 200 when it succeeds or 503 when PostgreSQL is unavailable | Express only; use Spring Actuator `/actuator/health` for the Java service |
| `/api/auth` | POST `/login` | Public | Shared student/teacher login; JWT and user response | Spring implementation; forwarded by the development proxy |
| `/api/auth` | POST `/register`, `/register-teacher`, `/forgot-password` | Public | Registration persists PostgreSQL users and mirrors the account into `users.json` for admin visibility; duplicate emails are checked in both stores. Password reset returns 501 because email delivery is unavailable. | Spring implementation; forwarded by the development proxy; teacher approval lifecycle covered by PostgreSQL integration test |
| root | POST `/register`, `/login`, `/forgot-password` | Public | Legacy compatibility aliases | Spring implementation; forwarded by the development proxy |
| `/api/students` | GET `/dashboard`, `/courses` | Student | JSON catalog, enrollment and activity data; dashboard returns `{success,data}`, course catalog adds top-level `enrollments` | Spring implementation; forwarded by the development proxy |
| `/api/students` | GET `/profile` | Student | PostgreSQL users; public profile `dob` is formatted as `yyyy-MM-dd` | Spring implementation; forwarded by the development proxy; DOB regression checked |
| `/api/students` | PUT `/profile` | Student | Spring updates the existing PostgreSQL user row and mirrors profile fields into `users.json` for remaining legacy reads; Express serves its own implementation when the proxy is disabled | Spring implementation; forwarded by the development proxy |
| `/api/students` | GET `/billing` | Student | PostgreSQL payments and JSON courses/enrollments; empty invoice/installment lists, no payment provider | Spring implementation; forwarded by the development proxy |
| `/api/students` | POST `/enroll`; GET `/progress/{courseId}` | Student | JSON enrollment state; duplicate enrollment 400, missing course/enrollment 404 | Spring implementation; forwarded by the development proxy |
| `/api/students` | GET and POST `/exam-results` | Student | JSON answers/results; scoring is browser-calculated and unverified | Spring implementation; forwarded by the development proxy |
| `/api/students` | GET and POST `/certificates`; GET `/certificate/{courseId}` | Student | JSON certificates and enrollments; incomplete 409, existing certificate reused | Spring implementation; forwarded by the development proxy |
| `/api/teachers` | GET `/dashboard`, `/courses`, `/assignments`, `/students`, `/attendance`, `/reports`, `/proctor-logs` | Teacher | JSON-backed, filtered by course or teacher ownership | Spring implementation; forwarded by the development proxy |
| `/api/teachers` | POST `/courses`, `/assignments`, `/attendance` | Teacher | JSON mutations; courses start pending, assignment requires owned course, attendance updates a full owned roster | Spring implementation; forwarded by the development proxy |
| `/api/admin` | POST `/login` | Public with admin credentials | Account role and bcrypt verification; returns token and user | Spring implementation; forwarded by the development proxy |
| `/api/admin` | GET `/stats`, `/students`, `/teachers` | Admin | JSON dashboard aggregates and account mirror; password hashes omitted | Spring implementation; forwarded by the development proxy; newly registered teacher visibility covered by PostgreSQL integration test |
| `/api/admin` | POST `/students/toggle-status`, `/teachers/toggle-status` | Admin | JSON lookup, PostgreSQL account update when present, approval and activation state | Spring implementation; forwarded by the development proxy |
| `/api/admin` | GET and POST `/courses`; PUT `/courses/{id}/status`; DELETE `/courses/{id}` | Admin | Shared JSON course catalog and publishing state | Spring implementation; forwarded by the development proxy |
| `/api/admin` | GET and POST `/categories`; DELETE `/categories/{id}` | Admin | JSON categories; existing PostgreSQL category rows are separate | Spring implementation; forwarded by the development proxy |
| `/api/admin` | GET `/enrollments`, `/assignments`, `/reports` | Admin | JSON records and aggregates | Spring implementation; forwarded by the development proxy |
| `/api/admin` | GET and POST `/notifications`, `/settings` | Admin | JSON notifications and settings; persisted `registration_open` controls Spring registration when the legacy data directory is configured | Spring implementation; forwarded by the development proxy |
| `/api` | POST `/feedback`; POST `/admission` | Student, public respectively | PostgreSQL write where available plus JSON mirror; public admission validates application fields | Spring implementation; forwarded by the development proxy |
| `/api` | POST `/log`; GET `/logs` | Student, admin respectively | Authenticated monitoring event attribution; SQL/JSON log persistence | Spring implementation; forwarded by the development proxy |
| root | POST `/submit-feedback`, `/submit-admission`, `/monitor-event` | Student, public, student respectively | Legacy aliases for the academic/monitoring calls | Spring implementation; forwarded by the development proxy |

Static HTML, legacy URL redirects, and protected files under
`/monitor_events` remain Express responsibilities. The Flask proctoring service
is separate from the Express/Spring API migration.

## Data reconciliation boundary

Set `LEARNSPACE_LEGACY_DATA_DIR` on Spring to the explicitly reviewed Express
`DATA_DIR` or a consistent copy of it. Student, teacher, and admin
dashboard/course, exam-result, certificate, assignment, attendance, and
proctor-log APIs read the JSON source because the existing PostgreSQL
course/enrollment tables lack some of the catalog and ownership fields the
frontend uses. Enrollment, exam-result, certificate, course, assignment,
attendance, category, notification, and settings writes atomically replace
their JSON datasets. Feedback, admission, and monitoring event writes update
legacy JSON and attempt PostgreSQL persistence when JDBC is available.
Spring mirrors the practice-result summary into PostgreSQL
`exam_submissions` when JDBC is available. That table does not store the answer
payload, so the JSON record remains the API source. The insert does not set
`passed` or `exam_id`, and results remain browser-calculated and unverified.
Spring registration checks for duplicate emails in both PostgreSQL and the
legacy user mirror, then writes the newly created user to `users.json` so the
existing admin list and approval flow can see it. PostgreSQL remains
authoritative for Spring account and role validation. The PostgreSQL
transaction and JSON mirror cannot commit atomically; preserve the
single-writer rule and reconcile the two stores if either write fails.
Spring profile updates also refresh the matching `users.json` record so
teacher-side roster and attendance APIs that still read the legacy user mirror
see the current student name and profile fields.

Student record ownership matches Express. A populated email must match the
authenticated account case-insensitively. Records with no email continue to
use the numeric user ID. Route eligible accounts only after confirming that Express-issued
JWT IDs and emails resolve to the same PostgreSQL accounts. JSON-only accounts
remain on Express. Corrupt/unreadable files yield a 503 rather than silently
showing empty account data. Missing optional lists produce empty collections.

Before moving writes, take a consistent source snapshot and match accounts by
normalized email, report conflicting IDs or roles, and preserve both legacy
course identifiers and active publishing state. Compare existing PostgreSQL
rows separately from JSON records. Resolve conflicting identifiers and
orphaned relationships before import. A single writer must own each dataset
during cutover: atomic file replacement prevents partial files, but the
Express flat-file writer does not share a cross-process lock with Spring.
Monitor images use `learnspace.monitor.images-dir`, defaulting to
`../design/monitor_events/images`; verify persistent storage and retention
before deployment.

No production data import, schema change, or frontend source-code change has
been performed. In development, the Express middleware forwards all 56
Spring-implemented method/path patterns to a loopback Spring origin and leaves
`GET /api/health`, `GET /api/ready`, static assets, and unknown paths on Express. Responses carry
`X-Learnspace-Backend` (`spring`, `express`, or `express-fallback`). The proxy
refuses to start outside `NODE_ENV=development`. Reads can fall back to
Express on an upstream outage; writes fail closed with HTTP 503 and never
retry through Express. While enabled, Spring is the sole writer for shared
JSON-backed datasets. Both processes must use the same reviewed development
database, JWT secret, and legacy JSON directory. This is a development routing
configuration, not a production cutover or evidence that every route has
passed endpoint-by-endpoint compatibility and browser workflow testing.
