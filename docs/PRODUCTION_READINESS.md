# Production readiness

| Deployment target | Verdict | Evidence or blocker |
|---|---|---|
| Express production redeployment | NOT READY | The exact deployed artifact, live Render settings and authorized rollback remain open. |
| Spring Boot local development | READY | Maven verify passed 39 tests, including 12 PostgreSQL-backed tests. |
| Docker local deployment | READY | Docker Linux source build passed. The Compose stack started and retained synthetic results after backend replacement. |
| Kubernetes cluster infrastructure | READY | Node Ready, services reachable through port-forward, Standard PVC Bound. |
| Learnspace Kubernetes local deployment | READY | Source image ran at one replica. Three browser roles and persistence checks passed with synthetic data. |
| PostgreSQL persistent storage | READY | V1–V11 applied. Kubernetes data survived PostgreSQL pod replacement on the same PVC. |
| Multi-replica Kubernetes deployment | NOT READY | File-backed writes and incomplete workflow parity require one backend replica. |
| Kubernetes autoscaling | NOT VERIFIED | Metrics API unavailable. Autoscaling was not enabled. |
| Spring Boot staging | NOT READY | Supabase TLS and grants, authorized import and hosted checks remain open. |
| Spring Boot production | NOT READY | Staging, workflow parity and an authorized production recovery rehearsal remain open. |

Keep using isolated data for local verification. See the deployment audit for production and rollback requirements.
