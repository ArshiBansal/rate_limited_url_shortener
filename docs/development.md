# Development notes

This guide is for the owner working on the personal repository locally. It is not a public contribution guide, and no public support or review process is implied.

## Requirements

- Java 21 and Maven for running the application or tests directly.
- Docker Compose v2 to run PostgreSQL and Redis locally, or to run the complete container stack.
- Git and an editor such as VS Code.

The repository does not include a Maven wrapper. Commands below assume `mvn` is already available. Do not install tools automatically as part of project scripts.

## Start a local development environment

### Option A: run all services in containers

From the repository root:

```bash
docker compose -f deployments/docker-compose.yml up --build
```

The API listens on port `8080`. Swagger UI is at `/swagger-ui/index.html`; Prometheus and Grafana are at ports `9090` and `3000`. Compose binds ports to loopback and supplies clearly marked local-only credentials. Replace them before any non-local use. The app itself requires an explicit non-empty `API_KEY` and does not provide a default.

### Option B: run the application from Maven

Start just the application dependencies:

```bash
docker compose -f deployments/docker-compose.yml up -d postgres redis
```

Then run from the project root (PowerShell):

```powershell
$env:API_KEY = "local-development-key"
$env:DATABASE_USERNAME = "shortener"
$env:DATABASE_PASSWORD = "local-only-change-before-deployment"
mvn spring-boot:run
```

Spring reads `src/main/resources/application.yml`. Local defaults use PostgreSQL at `localhost:5432` and Redis at `localhost:6379`; set the same credentials used by the Compose PostgreSQL service and Flyway applies pending migrations at application startup. In Bash, export `API_KEY`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` before running Maven.

## Configuration while developing

The main settings are `API_KEY`, `PUBLIC_BASE_URL`, `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `RATE_LIMIT_ALGORITHM`, `RATE_LIMIT_MANAGEMENT_MAX_REQUESTS`, `RATE_LIMIT_REDIRECT_MAX_REQUESTS`, `RATE_LIMIT_API_KEY_MAX_REQUESTS`, `RATE_LIMIT_WINDOW_SECONDS`, `RATE_LIMIT_FAIL_OPEN`, `RATE_LIMIT_TRUSTED_PROXIES`, `ANALYTICS_RETENTION_DAYS`, `BACKUP_INTERVAL_SECONDS`, and `BACKUP_RETENTION_DAYS`. Defaults and behavior are documented in the [README configuration table](../README.md#06-configure-your-deployment).

The configured `API_KEY` is a bootstrap administrator Bearer key that can create owner accounts. Each owner receives a distinct API key; generated keys are stored as hashes and are returned only once. Do not put real secrets in tracked files. Use `RATE_LIMIT_TRUSTED_PROXIES` only when traffic arrives through a controlled proxy that sanitizes or appends forwarding headers.

## Database changes

1. Add the next numbered migration under `src/main/resources/db/migration`, for example `V2__add_some_column.sql`.
2. Keep the migration safe for the existing data that it affects.
3. Start the app or run the integration test; Flyway applies unapplied migrations.
4. Hibernate validates the resulting schema (`ddl-auto: validate`).

Do not edit `V1__create_short_links.sql` after it has been applied to a persistent database. For a disposable local database, `docker compose ... down -v` removes the volume and all database data; only use it when the data can be discarded.

## Tests and checks

```bash
mvn test
mvn verify
```

`UrlValidatorTest` exercises URL acceptance and rejection. Unit tests cover proxy identity, limiter failure modes, cache invalidation failure, and retention. `LinkApiIntegrationTest` uses Testcontainers for PostgreSQL and Redis and covers create, redirect, click statistics, and API-key protection. Testcontainers skips the integration-test class when Docker is unavailable.

The browser dashboard and QR encoder have dependency-free JavaScript tests. If Node.js is already available, run them with:

```bash
node --test tests/dashboard-api.test.mjs tests/qr-code.test.mjs
```

Node.js is only needed for these optional tests; the dashboard runs in the browser and does not add an application runtime dependency.

CI is defined in `.github/workflows/ci.yml`; it uses Java 21 and runs Maven `verify`.

Optional load test when k6 is available:

```bash
k6 run -e BASE_URL=http://localhost:8080 \
  -e API_KEY=local-development-key tests/load/k6.js
```

## Local troubleshooting

| Problem | Check |
|---|---|
| `mvn` is not recognized | A Maven-based local build cannot run until Maven is available; no wrapper is included. |
| App startup fails during Flyway | Confirm PostgreSQL is healthy, credentials match, and the database user can create schema objects. |
| Redis connection warning | Confirm Redis is reachable. Cache operations fall back to PostgreSQL; rate-limited requests return `503` by default if Redis is unavailable. Set `RATE_LIMIT_FAIL_OPEN=true` to favor availability instead. |
| API returns `401` | Check `API_KEY` and the `Authorization: Bearer ...` header. |
| API returns `429` | Check the rate-limit settings and `Retry-After` response header. |
| Testcontainers reports no Docker | Unit tests can still run through Maven; the integration test is skipped when Docker is unavailable. |
| Local port already in use | Change the host-side port mapping in `deployments/docker-compose.yml` or stop the conflicting process. |
