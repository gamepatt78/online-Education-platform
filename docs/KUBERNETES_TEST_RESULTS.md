# Kubernetes and Docker test results

| Check | Outcome |
|---|---|
| Java Maven verify on local PostgreSQL | 39 passed, 0 failed, 0 skipped. Includes 12 PostgreSQL tests. |
| Express regression scripts | 3 passed, 0 failed. Ran in the existing clean test tree. |
| V10 local application startup | Passed. The prod profile applied V10 and ran against loopback PostgreSQL with the new flags enabled. |
| SQL account list and activation | Passed. The administrator read a SQL-only account without its password hash. Two concurrent toggles returned both states. |
| Notifications concurrency and restart | Passed. Four concurrent posts produced four distinct IDs. A fresh Java process and a different legacy directory returned the same notifications. |
| Extended importer | Dry-run, apply and repeat passed. It reconciled 12 courses, two enrollments, two attendance sessions, one certificate and four notifications. The supporting assignment, submission, category and quiz fixtures were empty. |
| Docker Compose and Kustomize rendering | Compose config validation and both local and hosted renders passed. |
| Docker image, Compose runtime, Minikube pod lifecycle | Not executed. Docker Linux engine unavailable. Minikube was absent and kubectl had no context. |
| Hosted Supabase TLS and credentials | Not executed. Verified staging credentials were unavailable. |
| Frontend browser, container memory and CPU, hosted rollback | Not executed in this pass. |

## 4 December 2026 local execution

| Check | Executed result |
|---|---|
| Candidate | Existing feature/kubernetes worktree based on da6d2a0. The reviewed candidate includes uncommitted files. Default Dockerfile source build produced learnspace-backend:kube-v11-source-20261204, image ID sha256:ebfaea7e87fdc9509d41cf8be3dcc619a116305fea8c8b01fb8388c6c6feb630. Kubernetes ran this image. Compose ran learnspace-backend:kube-v11-20261204, built from the isolated Maven-verified JAR using the local-artifact target. Both run as UID/GID 10001. |
| Regression | Maven verify recorded 39 passes, 0 failures, 0 skips, including 12 PostgreSQL-backed tests. Express ran three scripts in the isolated Express test tree with three passes and zero failures. |
| Cluster and storage | Existing learnspace node Ready. Backend Deployment and PostgreSQL 18 StatefulSet each 1/1. Backend ClusterIP on 8080 and headless PostgreSQL Service on 5432. Standard 2 GiB RWO PVC remained Bound to pvc-d225f0e0-42e1-4005-813a-414713f5776a across PostgreSQL pod replacement. Both stacks applied Flyway V1–V11. |
| API and persistence | Both stacks passed synthetic role logins and dashboards, verified student denial on admin stats, created a course and enrollment, rejected a duplicate enrollment, and returned five distinct practice result IDs after concurrent writes. Readback passed after Compose backend replacement and after Kubernetes backend image replacement and PostgreSQL pod replacement. |
| Probes and recovery | During a deliberate local PostgreSQL outage, readiness returned 503 and liveness returned 200. Readiness returned 200 again and the stored results were read successfully after PostgreSQL recovered. The first outage check exposed a 30-second pool timeout, corrected to 2.5 seconds for the local overlay with a five-second Kubernetes readiness probe timeout. |
| Browser | Desktop and mobile Chromium smoke checks each passed three role logins/dashboards and 17 role pages against the Kubernetes preview. No same-origin HTTP errors or page errors were recorded. An initial run failed at login because the preview proxy rewrote the Host header. Preserving the browser Host fixed the same-origin comparison. |
| Import and backup | Synthetic PostgreSQL pg_dump and pg_restore into a new database retained five practice results. A populated importer fixture on the separate clone passed dry-run, apply and repeat apply, with one matching record for each of ten datasets. The source-built Java image became ready against a separate restored database. Student, teacher and admin logins, the course and all five results passed against that restored database. Production rollback and media restoration require separate evidence. |
| Local image rollback | Deployment rollout undo reached the previous local image revision. Three role logins and stored records passed on that image. Both local revisions contain V11-compatible code. This rehearsal does not establish compatibility with a historical production release. |
| Resources | Kubernetes backend ran with a 500m CPU and 512 MiB memory limit. PostgreSQL ran with a 500m CPU and 512 MiB limit. One Compose observation showed backend 0.36% CPU and 319.5 MiB, PostgreSQL 5.59% CPU and 52.14 MiB. The Kubernetes Metrics API was unavailable. |
| Scope | Ingress routing, concurrent replicas, autoscaling, production restore, Supabase certificate verification and hosted cutover were outside verified execution. |

Local frontend: http://127.0.0.1:3004. Backend readiness: http://127.0.0.1:18086/actuator/health/readiness.
