# Kubernetes architecture

```mermaid
flowchart LR
  UI[Existing frontend or preview] --> API[Ingress or port forward]
  API --> S[Backend Service]
  S --> J[Single Spring Boot pod]
  J --> PG[Headless PostgreSQL Service]
  PG --> DB[Local PostgreSQL StatefulSet]
  DB --> PVC[2 GiB PersistentVolumeClaim]
  J -. hosted overlay .-> SB[External Supabase PostgreSQL]
```

The backend pod is non-root, uses a read-only root filesystem and mounts an ephemeral /tmp directory for disposable legacy fixtures. The local overlay enables Flyway and selected PostgreSQL paths for synthetic fixtures. The hosted overlay uses external PostgreSQL and leaves cutover flags disabled. Startup and liveness check application state. In the local database outage rehearsal, readiness returned HTTP 503 while liveness returned HTTP 200. The Deployment uses Recreate and one replica to prevent overlapping file-backed writers. The local pods ran under their configured CPU and memory limits. NetworkPolicy enforcement, ingress and scaling require separate verification.
