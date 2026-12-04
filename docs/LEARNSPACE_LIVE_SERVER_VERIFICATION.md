# Learnspace live server verification

Verified on 4 December 2026 from approximately 12:44 to 12:46 IST. This was a read-only verification of the public Render URL and the existing local deployment. Local sign-ins used the existing synthetic test accounts. No source, service, database records, pods, replicas, volumes, Git references or production settings were changed.

## Public Render website

The [Render URL](https://online-education-platform-hyrj.onrender.com/) returned HTTP 404 for the homepage and both health routes on repeated requests. Chromium received the same result on desktop and mobile. Every HTTP probe returned the Render routing header `x-render-routing: no-server`. Responses arrived promptly, so the observed failure is at the public route. The precise service state or reason for the routing failure requires authorized dashboard evidence.

| GET | HTTP | Time to first byte, final sample |
|---|---:|---:|
| `/` | 404 | 318 ms |
| `/api/health` | 404 | 850 ms |
| `/api/ready` | 404 | 332 ms |
| `/api/students/courses` | 404 | 269 ms |
| Student and teacher login and registration pages, and administrator login page | 404 each | 316–419 ms |

The hostname resolved through Render and Cloudflare to 216.24.57.18 and 216.24.57.16. HTTPS certificate and hostname verification passed with curl verification result 0. The leaf certificate was issued by Google Trust Services WE1 and expires 17 February 2027 at 22:53 UTC. The browser received a plain error response and loaded no application assets. Public page navigation, responsiveness, login functionality, backend technology and database connectivity could not be verified. The course GET is a protected application route and was probed without credentials. The local Express source registers health and readiness as its public GET probes.

The older audit recorded a working Express health route. Today’s public response provides no evidence of a currently responding backend. There was no authorized Render dashboard or deployment metadata available to this check. The current deployment artifact, commit, runtime, database and persistent storage are **NOT VERIFIED**.

## Git and deployment identity

- Local branch `feature/kubernetes`, HEAD `da6d2a043d53281722e36e036a924be4c896d2ce`. The pre-verification status listed 3,981 changed or untracked entries, including 3,631 staged deletions. The local image represents a development worktree with uncommitted changes.
- GitHub `main` resolved to `50970835b985f3da87a9e31be319e7f51afccc82`. The recursive tree at that commit contained 511 entries and was complete. Spring Boot, Kubernetes and V11 are absent from that tree. The remote query returned no `refs/heads/feature/kubernetes`. [GitHub main commit](https://github.com/gamepatt78/online-Education-platform/tree/50970835b985f3da87a9e31be319e7f51afccc82)
- Kubernetes is running `learnspace-backend:kube-v11-source-20261204`. Spring Boot and V11 were verified locally. The Render URL offers no evidence that this version is served publicly. A comparison with an actual Render commit remains **NOT VERIFIED**.

## Current Docker, Kubernetes and database state

Docker Desktop Linux engine 29.9.3 and Compose v5.7.0 responded. The Compose backend and PostgreSQL containers and the Kubernetes node container had zero Docker restarts. Compose PostgreSQL reported healthy. The backend container's Docker status showed it was running, and the Kubernetes backend health was checked independently. The unrelated Othor worker was restarting and was left untouched.

| Container | CPU snapshot | Memory snapshot |
|---|---:|---:|
| Compose backend | 0.23% | 365.8 MiB |
| Compose PostgreSQL | 3.78% | 70.79 MiB |
| Kubernetes node | 17.62% | 1.202 GiB of 4 GiB |

The `minikube` executable was unavailable on PATH. The `learnspace` kubectl context independently confirmed a Ready v1.37.0 node and Running, Ready Kubernetes system pods. The backend Deployment and PostgreSQL 18 StatefulSet were each 1/1, with zero pod restarts. EndpointSlices contained the live backend and PostgreSQL pod on ports 8080 and 5432. The inspected status showed no CrashLoopBackOff, ImagePullBackOff or OOMKilled, and no scheduling failures appeared in the inspected recent events. Earlier startup probe refusals preceded a successful Spring startup and current readiness. The existing loopback proxy and port-forward processes were running and needed no changes.

The local `data-learnspace-postgres-0` PVC remains Bound to `pvc-d225f0e0-42e1-4005-813a-414713f5776a`, with 2 GiB RWO, filesystem volume mode, and the `standard` Minikube hostpath storage class. The StatefulSet mounts it at `/var/lib/postgresql`. The storage class has a Delete reclaim policy. A read-only SQL query against the local database confirmed that all 11 Flyway migrations succeeded. Current startup logs independently showed 11 validated migrations and an up-to-date schema. Previous successful pod-replacement and synthetic restore checks are historical evidence. This verification did not simulate an outage or replace a pod. [Prior persistence evidence](KUBERNETES_TEST_RESULTS.md)

| Local endpoint | Result | TTFB sample |
|---|---|---:|
| `/actuator/health` | HTTP 200, UP | 14 ms |
| `/actuator/health/readiness` | HTTP 200, UP | 8 ms |
| `/actuator/health/liveness` | HTTP 200, UP | 9 ms |

## Browser and authorization

The local homepage loaded at desktop and mobile sizes with three CSS files, one script, three images and a font returning HTTP 200. Chromium reported no console errors or failed asset requests on the homepage. The desktop page fit the viewport. On mobile, the 390 CSS-pixel viewport had 446 CSS pixels of document width, causing horizontal overflow. The navigation link to `/dashbord.html` returned 404. The other sampled same-origin links returned 200, including the student and teacher registration pages and all three login pages.

Desktop and mobile runs each passed all three synthetic role sign-ins and dashboards plus 17 role pages covering courses, assignments, attendance, exams, certificates, profile and administration. Both role runs recorded no same-origin HTTP errors or uncaught JavaScript errors. Direct local checks confirmed anonymous admin access returned 401, student access to teacher or administrator resources returned 403, and authorized admin notifications and student dashboard notifications responded. Registration submissions and new exam, attendance, assignment, payment and certificate transactions were outside this read-only smoke test. The existing gaps in official examination and assignment submission parity remain open.

## Comparison and verdicts

| Area | Public Render | Local Kubernetes |
|---|---|---|
| Website availability and HTTP | **NOT WORKING**. Public edge 404 with no-server. | **PARTIALLY WORKING** frontend. Homepage and supported role pages load, with one broken link and mobile overflow. |
| Backend and monitoring | **NOT WORKING** for Express availability through the public URL. Actual backend runtime and private service state **NOT VERIFIED**. | **WORKING**. Spring Boot, three Actuator routes HTTP 200. |
| Database and migration | **NOT VERIFIED**. | **WORKING**. Local PostgreSQL 18 and Flyway V1–V11 verified. |
| Authentication | Pages return 404. Actual authentication runtime **NOT VERIFIED**. | **WORKING** for synthetic role login and tested authorization. |
| Docker | Render runtime details **NOT VERIFIED**. | **WORKING**. Docker Desktop Linux and Compose operational. |
| Kubernetes | Hosted Kubernetes **NOT VERIFIED**. | Cluster **WORKING**. Local deployment **WORKING** for the tested single-replica stack. |
| Commit | Render artifact and deployed commit **NOT VERIFIED**. | Source-build image from the uncommitted development worktree based on the HEAD above. |
| Persistent storage | **NOT VERIFIED**. | **WORKING**. Existing 2 GiB PVC Bound and mounted. |
| Public access | DNS and HTTPS work. The application is unavailable on the supplied public URL. | Loopback access verified through existing port forwarding. |
| Known limitations | Public application and role workflow checks blocked by the routing failure. | Broken homepage link, mobile overflow and incomplete parity. |
| Multi-replica | **NOT VERIFIED**. | **NOT READY**. One replica verified, with remaining file-backed writes. |
| Hosted staging | **NOT READY**. Hosted smoke tests, verified Supabase TLS and grants, and migration reconciliation remain open. | Local execution supplies candidate evidence only. |
| Production redeployment | **NOT READY**. Render service and artifact, database health, and authorized rollback are unresolved. | Local verification supports continued development. |

## Evidence and next steps

- [Public HTTP results](verification-evidence/render-http.txt) and rendered edge response on [desktop](verification-evidence/render-homepage-desktop.png) and [mobile](verification-evidence/render-homepage-mobile.png).
- Local homepage on [desktop](verification-evidence/local-homepage-desktop.png) and [mobile](verification-evidence/local-homepage-mobile.png), and the [student](verification-evidence/local-student-dashboard.png), [teacher](verification-evidence/local-teacher-dashboard.png) and [administrator](verification-evidence/local-admin-dashboard.png) dashboards.
- [Browser homepage results](verification-evidence/browser-homepages.jsonl), [desktop role checks](verification-evidence/browser-roles-desktop.txt), [mobile role checks](verification-evidence/browser-roles-mobile.txt) and [authorization status codes](verification-evidence/authorization.txt).
- [Pod status](verification-evidence/pods-status.png), [PVC status](verification-evidence/pvc-status.png), [health responses](verification-evidence/health-status.png) and [Docker snapshot](verification-evidence/docker-summary.txt).

Use authorized read-only Render access to verify the canonical service URL, service state and deployment event history before planning any production change. Establish the deployed artifact and rollback identity. Fix the broken homepage link and mobile overflow in a separate source change, then rerun browser checks.
