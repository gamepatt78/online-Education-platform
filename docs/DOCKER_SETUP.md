# Local Docker Compose

Set LEARNSPACE_LOCAL_DB_PASSWORD and LEARNSPACE_LOCAL_JWT_SECRET in a local shell. Use generated values and a JWT secret of at least 32 bytes.

```powershell
docker compose up --build
curl.exe -fsS http://127.0.0.1:8080/actuator/health/readiness
docker compose logs backend
docker compose up -d --force-recreate backend
docker compose down
```

The PostgreSQL volume survives normal Compose shutdown. Preserve it for replacement tests. Back up with an authorized pg_dump and restore into a separate database before rehearsing rollback. Review the database migration status before using features that still rely on temporary files. Docker execution requires a running Linux engine.
