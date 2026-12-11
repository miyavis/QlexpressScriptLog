# Docker deployment (Railway)

The repository root contains a multi-stage `Dockerfile` that builds the Vue frontend, packages it into the Spring Boot jar, and runs it with Java 17 as a non-root user.

## Railway setup

1. Create a Railway project and deploy this GitHub repository, selecting the `render-demo` branch (use `main` for a stable release; use your working branch for demos).
2. In the service settings, set **Builder** to **Dockerfile** (use the repository-root `Dockerfile`). Leave the root directory empty.
3. Clear any custom Build Command, Pre-deploy Command, and Custom Start Command so Railway uses the Dockerfile's build steps and `CMD`.
4. Deploy the service. Railway injects `PORT`; the container command binds Spring Boot to that port.
5. In **Settings → Networking**, generate a public domain and open it to verify the demo.

## Runtime and data

- **Default is in-memory H2.** Scripts, execution records, and audit logs live in memory and are lost on restart/rebalance. `data/*.json` are startup seeds (scripts merged by id; execution/compare tables only when empty), not runtime storage.
- **Optional persistence:** start with `--spring.profiles.active=file --app.data-dir=/data` and mount a persistent volume at `/data`. This is a single-instance H2 file database: no multi-replica/HA, and backups/restore are your responsibility.
- **No PostgreSQL/Flyway is included.** For production, use an external database with migrations and a backup/restore process; the current stores are H2-backed.

## Image and operations

- The runtime image runs as the non-root `rulelog` user and sets `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75 -Dfile.encoding=UTF-8`.
- `/actuator/health` is exposed (health only) for probes; the image has a Docker `HEALTHCHECK` using busybox `wget`.
- For a read-only root filesystem, run with `--read-only --tmpfs /tmp` and keep any `data-dir` on a volume/tmpfs. The default demo can run without a volume but will lose data on restart.
- Health check manually: `wget -qO- http://127.0.0.1:8080/actuator/health`.

## Production notes

Railway's default filesystem may be ephemeral; attach a volume/persistent disk or accept that this is a disposable demo. Before public exposure: set `APP_API_TOKEN`, replace the default admin/viewer passwords, set `app.security.records-require-auth=true` (or keep the default redaction for anonymous reads), and put TLS, authentication, and rate limiting at the proxy/edge. The in-process rate limiter is single-instance only.
