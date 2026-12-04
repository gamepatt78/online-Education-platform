# Render preparation test results

| Check | Result |
|---|---|
| Local Kubernetes and PostgreSQL | PASSED. Existing V12 backend and database pods were Ready. The same 2 GiB PVC remained Bound. This is the local V12 stack. |
| Java and PostgreSQL regression | PASSED. Maven verify ran 39 tests, with zero failures, errors or skips, including 12 PostgreSQL-backed tests. |
| Express regressions | PASSED. Three scripts ran in the existing isolated Express checkout. |
| Docker source build and Java | PASSED. Java 21.0.13.1 executable JAR image, UID/GID 10001. |
| Flyway V1–V12 | PASSED on a fresh synthetic PostgreSQL 18 database in Docker. |
| Dashboard and Vercel packaging | PASSED locally for static export with eight rewrites against a placeholder HTTPS origin. Hosted Vercel preview is NOT EXECUTED. |
| Supabase network | PASSED for DNS and TCP 5432. |
| Supabase verified TLS | FAILED using the available trust configuration. OpenSSL PostgreSQL STARTTLS rejected the chain. Verification with the authorized project CA is BLOCKED. |
| Supabase JDBC authentication, permissions and restart persistence | BLOCKED. No rotated credentials or verified project CA were available. |
| Git history | FAILED as a release clearance. Targeted history review found historical credential patterns. Rotation and full review remain open. |
| Official exams, assignments, historical monitoring and uploads | BLOCKED for end-to-end verification. Implementation and migration parity remain incomplete. |
| Hosted staging, public demonstration, production backup and cutover | BLOCKED. Approval, release branch publication, rotated credentials and functional gates are outstanding. |

The existing Playwright suites cover three roles and 17 role pages. The previously reported 36 workflow and 92 authorization assertion collections were not rerun as separate identified suites in this pass.

## Container and frontend evidence

- **PASSED** under local Docker 512 MiB RAM, 0.1 CPU and no swap. The strict-mode container validated V1–V12 with automatic migrations disabled. The Spring startup log showed 114.3 seconds and validation completed about nine seconds later. Peak cgroup memory was 286,601,216 bytes (273.3 MiB). The baseline container used 332.3 MiB after the representative request burst. No OOM kill was observed.
- **PASSED** for eight concurrent writes (four admissions and four feedback submissions) in 1.97 seconds. A separate container against the same synthetic database read all eight rows and passed three role logins and a student-to-admin denial. The first container completed graceful Tomcat and Hikari shutdown on SIGTERM. This covers the two forms, not the full persistence matrix.
- **PASSED** for the final image with Render detection. The positive test at 512 MiB without the CPU cap returned readiness UP and validated 12 migrations. The negative test exited when the settings persistence flag was false. Final image sha256:58b2fcfc1228592fdffedd11536402f1df92cd1fdb0f633cb118d04c24296713. The constrained test used the same gate with the flag explicitly enabled before the Render-default change. Actual hosted resource compatibility and startup timing remain **NOT EXECUTED**.
- **PASSED** for desktop and mobile three-role sign-ins and 17 role pages on the local V12 stack. The homepage and five authentication pages passed all eight viewport widths.

## Follow-up release evidence

- Historical monitoring importer passed on isolated PostgreSQL. Dry-run proposed two logs and inserted zero. Apply persisted two logs and one 68-byte PNG. Repeat apply matched both rows and inserted zero. A conflicting batch containing a prospective insert, a target conflict, an orphan and a duplicate exited 2 and left both existing rows intact. SQL confirmed microsecond timestamp preservation.
- Supabase credential-free PostgreSQL TLS and hostname verification passed with the official CA. A wrong hostname was rejected by OpenSSL. Java 21 in the candidate image completed the positive trust check. Full pgJDBC connection and database permission tests remain blocked on rotated credentials. These results supersede the earlier system trust store failure.
- Three Express scripts passed again in the existing isolated test checkout. Local Kubernetes readiness returned UP, both pods were Ready and the same 2 GiB PVC was Bound. Java and browser suites and constrained resource measurements were not repeated for this standalone importer and documentation change.

## V15 assessment candidate execution

- Maven verify reran 41 tests with zero failures, errors or skips, including 14 PostgreSQL-backed tests. New tests verified eligibility, protected answers, timeout, idempotent exam submission, publication, duplicate assignment submission, course ownership, grading, hidden attachments and authorized downloads using a storage double.
- All three Express regression scripts passed in the isolated Express checkout. Desktop and mobile browser login smoke tests passed for the three roles and 17 pages. The responsive check passed the homepage and five authentication pages at eight viewport widths. After moving the teacher review panel inside its content container, the browser created an exam, started it as a student on mobile, saved and submitted an answer, and opened both assignment panels.
- Docker ran two Java 21 non-root containers with 512 MiB RAM, zero swap and 0.1 CPU on an isolated PostgreSQL 18.7 database. First startup applied V1–V15 and completed validation about 137 seconds from process launch. The final replacement validated V1–V15 with automatic migration off about 132 seconds from process launch. Flyway logged a PostgreSQL 18.7 compatibility warning despite successful migration and validation.
- The constrained smoke test exercised concurrent duplicate assignment requests and duplicate exam submissions. Missing private storage returned 503 and rolled back the assignment insert. After the first backend completed graceful shutdown, the replacement retrieved the scored examination, assignment grade and feedback. An unrelated student could not read them. Replacement memory peaked at 287,207,424 bytes (273.9 MiB). The sampled post-test usage was 268.4 MiB at 0.76% CPU. This is local evidence. Authorized hosted Storage and Render runtime remain unverified.
- The existing Minikube 2 GiB PVC stayed Bound. The V15 Docker rehearsal used a different database. The V12 Kubernetes deployment was not replaced.

## V15 follow-up browser and container evidence

- The admin examination page passed listing, search, filtering, participation and result operations at desktop and 390 px mobile widths. The first mobile check exposed overflow from the fixed sidebar. A page-scoped responsive change resolved it. The teacher browser verified add, remove, reorder, correct-option and marks edits and persistence after reload. The three-role desktop and mobile smoke checks and all eight homepage and authentication viewport checks passed.
- The source-built non-root image sha256:f48e5d192b96e062f3fc86044266e133d71fb01eeedbc7d1157a5aa93b8ae889 ran at 512 MiB, no swap and 0.1 CPU. Flyway validated all 15 migrations and readiness returned UP. Validation completed roughly 155 seconds after process launch. Peak cgroup memory was 304,132,096 bytes (290.0 MiB). A post-request snapshot was 282.6 MiB and 0.19% CPU. Docker reported no OOM kill.
- The same constrained backend read the new question order and marks, verified student, teacher and admin counter changes after submitting and grading, and checked the updated report average. The Minikube PVC remained Bound. The new image was rehearsed with isolated PostgreSQL. The existing V12 Kubernetes deployment was left in place.
- Three Express regression scripts passed in the isolated checkout. Hosted Supabase JDBC, private object persistence and Render deployment were outside these tests.
- The constrained backend completed graceful shutdown. A fresh backend connected to the same isolated PostgreSQL database and recovered the new assignment grade, feedback and exam publication.
- Final isolated Maven verify passed 42 tests, including 15 PostgreSQL-backed cases, with zero failures or skips. The added coverage exercised edited marks, unauthorized edits, attempt lockout, legacy-vs-normalized count precedence, validated PDF/PNG/JPEG downloads using the storage double, and rejection of executable content presented as an image.

## Reviewed release rehearsal

The isolated release archive was used for the Java image build and the fresh Maven and Node runs. Maven verify passed 42 tests, including 15 PostgreSQL-backed tests, with zero failures, errors or skips. A clean npm ci --omit=dev installed 100 packages and all three Express regression scripts passed. Playwright checked desktop and mobile login for all three roles and 17 role pages, and the public landing and auth layouts across eight widths.

A separate local PostgreSQL schema received Flyway V1–V15 and the proposed restricted grants. The runtime started with migration disabled and without owning the schema. The restricted identity submitted feedback, submitted and graded an assignment, and created and completed a weighted official exam. A second constrained container read the same assignment and score. A student was denied an admin request. The runtime had assignment INSERT without assignment DELETE or schema CREATE.

The Java 21 image ran as 10001:10001 at 512 MiB, no swap and 0.1 CPU. Flyway validation completed about 145 seconds after launch. Peak memory after the smoke test was 287,113,216 bytes (273.8 MiB), and no OOM kill was observed. The recorded image ID is sha256:e69dce54b3cc50945fdb9f8aef7ab484d745643ad7b91ada8e4684265512038c. The committed executable sources match this tested archive. The final differences are documentation and redaction only.

A fresh credential-free TLS 1.3 check verified the Supabase pooler hostname with the published CA. Hosted JDBC authentication, hosted grants, private Storage, Vercel preview, backup and reconciliation remain unverified. Minikube retained its existing Bound 2 GiB PVC.
