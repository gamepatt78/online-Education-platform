# Learnspace on Minikube

Use an isolated local cluster. Install Docker Desktop, kubectl and Minikube if needed, using their official Windows distributions. Start the Docker Linux engine before running:

```powershell
minikube start -p learnspace --driver=docker
docker build -t learnspace-backend:public-prep-v12 springboot-backend
minikube -p learnspace image load learnspace-backend:public-prep-v12
kubectl --context learnspace apply -f kubernetes/base/namespace.yaml
```

Create a local credentials file outside Git with DATABASE_URL set to jdbc:postgresql://postgres:5432/learnspace_local, DATABASE_USERNAME set to learnspace_local, a fresh DATABASE_PASSWORD, and a randomly generated JWT_SECRET of at least 32 bytes. Then run:

```powershell
kubectl --context learnspace -n learnspace create secret generic learnspace-backend --from-env-file=$localSecretFile
kubectl --context learnspace apply -k kubernetes/local
kubectl --context learnspace -n learnspace rollout status statefulset/learnspace-postgres
kubectl --context learnspace -n learnspace rollout status deployment/learnspace-backend
kubectl --context learnspace -n learnspace get pods,svc,pvc
kubectl --context learnspace -n learnspace logs deployment/learnspace-backend
kubectl --context learnspace -n learnspace port-forward svc/learnspace-backend 18087:8080
```

From a second terminal at the repository root, prepare and serve the frontend. Use a new output directory and run with the repository's Node dependencies installed.

```powershell
$preview = Join-Path $env:TEMP ("learnspace-preview-" + [guid]::NewGuid())
node deploy/prepare-vercel.js https://local.invalid $preview
node deploy/serve-local-frontend.js 18087 $preview 3006
```

Open [the local website](http://127.0.0.1:3006) or check [backend readiness](http://127.0.0.1:18087/actuator/health/readiness). Keep the port-forward and preview terminals running. Reopen the port-forward after a backend pod replacement.

Use kubectl -n learnspace rollout restart deployment/learnspace-backend to replace the backend pod and compare records before and after. To roll out a new image, build and load a new tag, then run kubectl -n learnspace set image deployment/learnspace-backend backend=learnspace-backend:NEW_TAG. Check rollout status and use kubectl -n learnspace rollout undo deployment/learnspace-backend only with a schema-compatible image. Keep one replica. Stop the local cluster with minikube stop.

The hosted overlay expects a separately created backend secret with a certificate-verifying Supabase JDBC URL and a published immutable backend image in place of the local tag. It creates no PostgreSQL pod and leaves migration flags disabled. Configure hosted TLS ingress independently. Apply hosted resources only after authorization and rehearsal.
