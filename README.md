<p align="center">
  <img src="assets/shortener-typing.svg" alt="Typing banner: Short links. Reliable redirects. Java, Spring Boot, PostgreSQL, and Redis." width="100%">
</p>

<h1 align="center">URL Shortener</h1>

<p align="center">
  A backend engineering portfolio project for creating short links, serving redirects, and measuring link activity.
</p>

<p align="center">
  <img src="assets/url-shortener-tech-stack.svg" alt="Technology stack: Java 21, Spring Boot, PostgreSQL, Redis, Docker Compose, Prometheus, and Grafana.">
</p>

<p align="center">
  <a href="#overview">Overview</a> |
  <a href="#features">Features</a> |
  <a href="#architecture">Architecture</a> |
  <a href="#api">API</a> |
  <a href="#quick-start">Quick start</a> |
  <a href="#configuration">Configuration</a> |
  <a href="#testing-and-ci">Testing</a> |
  <a href="#operations-and-documentation">Operations</a>
</p>

## Overview

| Question | Answer |
|---|---|
| **What is it?** | A REST service that creates short URLs, redirects visitors, and records click analytics. |
| **How does it work?** | PostgreSQL is the durable source of truth. Redis caches destinations and atomically enforces configurable request limits. |
| **What engineering does it demonstrate?** | API and validation design, persistence and migrations, cache-aside lookups, Lua-based rate limiting, integration testing, and observability. |
| **How can I run it?** | Run the complete local stack with Docker Compose, or run the Spring Boot application against local PostgreSQL and Redis. |

### Technology stack

| Area | Technology |
|---|---|
| Runtime and API | Java 21, Spring Boot 3.4, Spring MVC, Bean Validation |
| Database | PostgreSQL 16, Spring Data JPA, Flyway |
| Cache and limiter | Redis 7, Spring Data Redis, Lua scripts |
| API docs | Springdoc OpenAPI / Swagger UI |
| Metrics and dashboards | Spring Actuator, Micrometer/Prometheus, Grafana |
| Build and local stack | Maven, Docker Compose |
| Verification | JUnit, MockMvc, Testcontainers, GitHub Actions |

> **Design principle:** PostgreSQL owns durable link state; Redis accelerates reads and coordinates request limits.

## Features

| Capability | Current behavior |
|---|---|
| Short-link creation | Generate a seven-character Base62 alias or request a custom alias. |
| URL validation | Accept absolute HTTP/HTTPS destinations with a host; reject URL user-info. |
| Expiration | Optional future ISO-8601 instant; expired links no longer resolve. |
| Link management | Owner-scoped listing, metadata, soft deactivation, bulk creation, and idempotent single-link creation. |
| Redirects | Public temporary `302 Found` redirects with `Cache-Control: no-store`; Redis cache entries are capped at five seconds and invalidated after deactivation commits. |
| Analytics | Lifetime click counter, date-filtered daily counts, and per-link CSV export. Click analytics do not capture referrer, IP, or device data. |
| Request safety | Owner-scoped Bearer API keys, one-time key issuance, revocation, and a bootstrap administrator key; request IDs on responses. |
| Rate limiting | Separate management and redirect limits, with an optional additional per-API-key quota. |
| Data recovery | Compose-managed verified PostgreSQL backups with configurable interval/retention and an isolated restore-check script. |
| Observability | Liveness/readiness probes, Prometheus metrics, structured JSON logs, Grafana dashboard. |
| Local development | Docker Compose for the app, PostgreSQL, Redis, Prometheus, and Grafana. |

**Skills demonstrated:** `Java` · `Spring Boot` · `REST APIs` · `PostgreSQL` · `JPA` · `Flyway` · `Redis` · `Lua` · `Docker Compose` · `Testcontainers` · `Prometheus` · `Grafana` · `GitHub Actions`

No throughput, latency, traffic, or production-availability figures are claimed.

## Architecture

<p align="center">
  <img src="assets/url-shortener-architecture.svg" alt="URL Shortener architecture: clients connect to Spring Boot; the API uses PostgreSQL for links and click records, Redis for cached destinations and rate limits, Prometheus scrapes metrics, and Grafana queries Prometheus.">
</p>

### Create/manage flow

Management requests are first checked against the client-address limit. Valid API keys then receive the optional per-key quota check before the request is validated and persisted.

```mermaid
flowchart LR
    request["POST /api/v1/links"] --> limiter{"Redis IP limit"}
    limiter -->|"over limit"| limited["429 + Retry-After"]
    limiter -->|"Redis down + fail closed"| unavailable["503 Service Unavailable"]
    limiter -->|"allowed or fail open"| auth{"Bearer key"}
    auth -->|"invalid"| unauthorized["401 Unauthorized"]
    auth -->|"valid"| keyQuota{"Optional API-key quota"}
    keyQuota -->|"over limit"| limited
    keyQuota -->|"allowed or disabled"| validate["Validate URL, alias, expiry"]
    validate -->|"invalid"| badRequest["400 Bad Request"]
    validate -->|"valid"| db[("PostgreSQL")]
    db --> created["201 Created"]

    style request fill:#edf3fa,stroke:#42658a,color:#172b4d
    style limiter fill:#dce8f5,stroke:#365f91,color:#172b4d
    style auth fill:#e7e2f2,stroke:#625486,color:#30264a
    style validate fill:#dcefe8,stroke:#39745b,color:#173b2c
    style db fill:#dcefe8,stroke:#39745b,color:#173b2c
    style limited fill:#f0e2e2,stroke:#8a4c4c,color:#492626
    style unavailable fill:#f0e2e2,stroke:#8a4c4c,color:#492626
    style unauthorized fill:#f0e2e2,stroke:#8a4c4c,color:#492626
    style badRequest fill:#f0e2e2,stroke:#8a4c4c,color:#492626
    style created fill:#dcefe8,stroke:#39745b,color:#173b2c
```

### Redirect flow

Redirects do not require an API key, but are still rate-limited. Redis cache misses load active, unexpired links from PostgreSQL.

```mermaid
flowchart LR
    request["GET /{alias}"] --> limiter{"Rate-limit check"}
    limiter -->|"over limit"| limited["429"]
    limiter -->|"unavailable + fail closed"| unavailable["503"]
    limiter -->|"allowed or fail open"| cache{"Redis destination cache"}
    cache -->|"hit and unexpired"| analytics["Record click in PostgreSQL"]
    cache -->|"miss"| lookup[("Load active link from PostgreSQL")]
    lookup -->|"missing, inactive, or expired"| missing["404 Not Found"]
    lookup -->|"found"| warm["Cache up to 5 s"]
    warm --> analytics
    analytics --> redirect["302 + no-store"]

    style request fill:#edf3fa,stroke:#42658a,color:#172b4d
    style limiter fill:#dce8f5,stroke:#365f91,color:#172b4d
    style cache fill:#e7e2f2,stroke:#625486,color:#30264a
    style lookup fill:#dcefe8,stroke:#39745b,color:#173b2c
    style analytics fill:#dcefe8,stroke:#39745b,color:#173b2c
    style warm fill:#dce8f5,stroke:#365f91,color:#172b4d
    style redirect fill:#e4edf0,stroke:#476a78,color:#1e3944
    style limited fill:#f0e2e2,stroke:#8a4c4c,color:#492626
    style unavailable fill:#f0e2e2,stroke:#8a4c4c,color:#492626
    style missing fill:#f0e2e2,stroke:#8a4c4c,color:#492626
```

The diagrams use a restrained blue, teal, purple, green, and slate palette. No pink, yellow, or neon colors are used.

## API

All `/api/v1/**` endpoints require `Authorization: Bearer <API_KEY>`. `API_KEY` is a bootstrap administrator credential; generated keys are scoped to one owner and stored as hashes. Redirects are public. The client-address limit applies before authentication; the optional per-key quota applies after successful authentication.

| Method | Path | Auth | Success | Description |
|---|---|---:|---:|---|
| `POST` | `/api/v1/links` | Bearer | `201` | Create generated or custom alias |
| `POST` | `/api/v1/links/bulk` | Bearer | `201` | Atomically create up to 100 links |
| `GET` | `/api/v1/links?page=0&size=20` | Bearer | `200` | List newest-first; page size 1–100 |
| `GET` | `/api/v1/links/{alias}` | Bearer | `200` | Read active, unexpired metadata |
| `GET` | `/api/v1/links/{alias}/stats?from=2026-01-01&to=2026-01-31` | Bearer | `200` | Read click totals and daily counts for a date range |
| `GET` | `/api/v1/links/{alias}/stats.csv?from=2026-01-01&to=2026-01-31` | Bearer | `200` | Export daily click counts as CSV |
| `DELETE` | `/api/v1/links/{alias}` | Bearer | `204` | Soft-deactivate a link |
| `POST` | `/api/v1/users` | Bootstrap admin | `201` | Create an owner and its initial key |
| `POST` | `/api/v1/keys` | Bearer | `201` | Issue another key for the current owner |
| `DELETE` | `/api/v1/keys/{keyId}` | Bearer | `204` | Revoke a key for the current owner |
| `POST` | `/api/v1/users` | Bootstrap admin | `201` | Create an owner and issue its initial key |
| `POST` | `/api/v1/keys` | Bearer | `201` | Issue another key for the authenticated owner |
| `DELETE` | `/api/v1/keys/{keyId}` | Bearer | `204` | Revoke one of the owner's keys |
| `GET` | `/{alias}` | None | `302` | Temporary redirect and record a click |

### Create a link

```bash
export API_KEY='local-only-api-key-change-before-deployment'

curl -i -X POST http://localhost:8080/api/v1/links \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "originalUrl": "https://example.com/a/long/path",
    "customAlias": "launch-2026",
    "expiresAt": "2027-01-01T00:00:00Z"
  }'
```

Omit `customAlias` to generate an alias, or omit `expiresAt` for a link without expiry. The response includes the alias, original URL, canonical `shortUrl`, timestamps, active state, click count, and last-click time when available.

### Use a link

```bash
curl -H "Authorization: Bearer $API_KEY" \
  "http://localhost:8080/api/v1/links?page=0&size=20"

curl -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026

curl -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026/stats

curl -i http://localhost:8080/launch-2026

curl -i -X DELETE \
  -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026
```

### Status codes and headers

| Status | Meaning |
|---:|---|
| `400` | Invalid URL, alias, expiry, pagination, or request fields |
| `401` | Missing or invalid API key |
| `404` | Alias missing, inactive, or expired |
| `409` | Alias already exists |
| `429` | Rate limit reached; includes `Retry-After` |
| `503` | Redis limiter unavailable while fail-closed mode is enabled |

Limited responses include `X-RateLimit-Limit`, `X-RateLimit-Remaining`, and `X-RateLimit-Reset` (Unix epoch seconds). When Redis is down in fail-open mode, remaining quota is `unavailable`. Handled controller errors use Spring `ProblemDetail`.

## Quick start

### Requirements

| Goal | Required tools |
|---|---|
| Run the full stack | Docker Engine/Desktop and Docker Compose v2 |
| Run the app directly | Java 21 and Maven |
| Run the optional load script | k6, or Docker to run the k6 image |

The repository does not include a Maven wrapper. Project scripts do not install dependencies or toolchains.

### Start the complete local stack

From the repository root:

```bash
docker compose -f deployments/docker-compose.yml up --build
```

| Service | Address | Local development default |
|---|---|---|
| API | `http://localhost:8080` | API key: `local-only-api-key-change-before-deployment` |
| Swagger UI | `http://localhost:8080/swagger-ui/index.html` | Management API key required for `/api/v1/**` |
| Prometheus metrics | `http://localhost:8080/actuator/prometheus` | No API key |
| Health probes | `/actuator/health/liveness`, `/actuator/health/readiness` | No API key |
| Prometheus UI | `http://localhost:9090` | No local authentication |
| Grafana | `http://localhost:3000` | `admin` / local-only default password unless overridden |
| PostgreSQL / Redis | ports `5432` / `6379` | PostgreSQL `shortener` / local-only password; Redis unauthenticated |

To stop containers and keep the named volumes:

```bash
docker compose -f deployments/docker-compose.yml down
```

`down -v` deletes database and observability volumes. Use it only when their data can be discarded.

### Run the app from Maven

```bash
docker compose -f deployments/docker-compose.yml up -d postgres redis
export API_KEY='local-development-key'
export DATABASE_USERNAME='shortener'
export DATABASE_PASSWORD='local-only-change-before-deployment'
mvn spring-boot:run
```

Local connection defaults use PostgreSQL at `localhost:5432` and Redis at `localhost:6379`. In PowerShell, set the same values with `$env:API_KEY`, `$env:DATABASE_USERNAME`, and `$env:DATABASE_PASSWORD`. Flyway applies migrations during startup.

## Configuration

Connection and limiter defaults are for local development; `API_KEY` is always required by the app.

| Variable | Default | Purpose |
|---|---|---|
| `PORT` | `8080` | HTTP port |
| `APP_BIND_ADDRESS` | `127.0.0.1` (Compose only) | Host interface for Compose-published ports |
| `API_KEY` | none (required) | Bootstrap administrator Bearer key; startup fails if blank or unset |
| `PUBLIC_BASE_URL` | `http://localhost:8080` | Base URL used to construct `shortUrl` |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/shortener` | PostgreSQL JDBC URL |
| `DATABASE_USERNAME` | none (required) | PostgreSQL username |
| `DATABASE_PASSWORD` | none (required) | PostgreSQL password; Compose supplies a local-only default |
| `REDIS_HOST` | `localhost` | Redis hostname |
| `REDIS_PORT` | `6379` | Redis port |
| `RATE_LIMIT_ALGORITHM` | `fixed-window` | `fixed-window` or `sliding-window` |
| `RATE_LIMIT_MANAGEMENT_MAX_REQUESTS` | `100` | Management requests per client address (falls back to legacy `RATE_LIMIT_MAX_REQUESTS`) |
| `RATE_LIMIT_REDIRECT_MAX_REQUESTS` | `1000` | Redirect requests per client address |
| `RATE_LIMIT_API_KEY_MAX_REQUESTS` | `0` | Additional per-key management cap; `0` disables this bucket |
| `RATE_LIMIT_WINDOW_SECONDS` | `60` | Window duration; positive integer |
| `RATE_LIMIT_FAIL_OPEN` | `true` | Continue during Redis outage, or return 503 when `false` |
| `RATE_LIMIT_TRUSTED_PROXIES` | empty | Comma-separated trusted proxy IPs/CIDRs allowed to supply `X-Forwarded-For` |
| `ANALYTICS_RETENTION_DAYS` | `90` | Days to retain individual click events; lifetime link counters remain |
| `ANALYTICS_RETENTION_CRON` | `0 15 3 * * *` | Daily cleanup schedule in the application timezone |
| `BACKUP_INTERVAL_SECONDS` | `86400` | PostgreSQL backup cadence in Compose |
| `BACKUP_RETENTION_DAYS` | `14` | Keep verified Compose backups for this many days |
| `GRAFANA_ADMIN_USER` | `admin` | Grafana username in Compose |
| `GRAFANA_ADMIN_PASSWORD` | local-only default | Grafana password in Compose |

The app itself has no API-key or database-credential fallback: set non-empty `API_KEY`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` for direct runs. Compose includes clearly marked local-only credentials and publishes every port on loopback by default. Override them before any non-local use:

```bash
export API_KEY='replace-with-a-random-secret'
export DATABASE_PASSWORD='replace-with-a-unique-password'
export GRAFANA_ADMIN_PASSWORD='replace-with-a-unique-password'
docker compose -f deployments/docker-compose.yml up --build
```

In PowerShell, use `$env:API_KEY = "..."`. Set `APP_BIND_ADDRESS` only when intentionally changing the published interface; a public deployment needs network controls, TLS, and production-grade secrets. A local `.env` file is Git-ignored; never commit secrets.

## Redis caching and rate limiting

The limiter runs for management endpoints and redirects with independent per-IP limits. `RATE_LIMIT_API_KEY_MAX_REQUESTS` optionally adds a distinct owner-key bucket. It keys client limits on the socket's remote address and ignores forwarded headers by default. `RATE_LIMIT_TRUSTED_PROXIES` accepts explicit proxy IPs/CIDRs; only when the socket peer matches one does the limiter parse `X-Forwarded-For`, walking back through trusted proxy hops. Health probes and Swagger/OpenAPI resources are excluded.

| Algorithm | Redis structure | Behavior and tradeoff |
|---|---|---|
| `fixed-window` (default) | Atomic Lua `INCR` key with expiry | Efficient fixed buckets; a burst can cross a bucket boundary. |
| `sliding-window` | Atomic Lua sorted set | Prunes old timestamps and counts a rolling window; uses more per-request Redis work. |

> [!IMPORTANT]
> **Redis limiter outage:** `RATE_LIMIT_FAIL_OPEN=true` permits requests if the limit cannot be checked. Set it to `false` to return `503 Service Unavailable` instead.

Cache-aside lookups fall back to PostgreSQL when Redis reads or writes fail. Destination entries live for at most five seconds, shortened to the remaining link lifetime when that is sooner. Deactivation invalidates the Redis key after its PostgreSQL transaction commits; if Redis is unavailable, stale state is bounded by the remaining five-second cache TTL.

**Algorithm switch caution:** both limiter algorithms use the same key prefix but different Redis data types. Switching algorithms with live state can cause a Redis type error. Use an isolated development Redis or deliberately clear only the relevant limiter keys; do not flush a shared database.

## Persistence and analytics

- `short_links` stores alias, destination, timestamps, active state, lifetime click count, and last-click time.
- `link_clicks` stores a timestamped event for each successful redirect.
- Scheduled cleanup removes individual click events older than `ANALYTICS_RETENTION_DAYS` (90 days by default); each link's lifetime `click_count` and `last_clicked_at` remain.
- Flyway migrations define tables, constraints, and indexes, including a timestamp index for cleanup.
- Hibernate uses `ddl-auto: validate`; it checks schema compatibility but does not manage migrations.
- Stats include total clicks and daily counts for a selectable UTC date range (up to 366 days), with CSV export. Event-level daily history is limited by the configured retention period.
- Redirect analytics contain click counts and timestamps only; referrer and device details are not collected. Client IPs are used transiently in Redis for rate-limit buckets.

Add a new numbered migration for schema changes. Do not edit an already-applied migration for an existing database.

## Observability

| Signal | Endpoint or location |
|---|---|
| Liveness | `/actuator/health/liveness` |
| Readiness | `/actuator/health/readiness` |
| Prometheus scrape endpoint | `/actuator/prometheus` |
| Additional Actuator metrics | `/actuator/metrics` |
| Prometheus scrape config | `deployments/observability/prometheus.yml` |
| Grafana provisioning/dashboard | `deployments/observability/grafana/` |

The provisioned dashboard charts HTTP request rate, 95th-percentile latency, JVM heap use, and active Hikari database connections. Structured JSON application logs include request correlation IDs returned in `X-Request-Id`.

## Testing and CI

```bash
mvn test
mvn verify
```

- Unit tests cover URL validation, proxy identity resolution, rate-limiter outage behavior, stale cache after deactivation, and click-event retention.
- The Testcontainers integration test covers link creation, temporary redirects, click analytics, and API-key protection using PostgreSQL and Redis.
- The integration test is configured to skip when Docker is unavailable.
- `.github/workflows/ci.yml` runs `mvn --batch-mode verify` with Java 21 on pushes to `main` and pull requests.

Optional k6 load script:

```bash
k6 run -e BASE_URL=http://localhost:8080 \
  -e API_KEY=local-only-api-key-change-before-deployment tests/load/k6.js
```

> [!NOTE]
> A complete Maven test run and Docker Compose startup have not been verified in an environment with Maven and Docker available. No load or performance results are claimed.

## Security and deployment

> [!WARNING]
> Compose credentials are local-only defaults, and its ports bind to loopback by default. Replace all credentials and configure network access before any non-local deployment.

- The bootstrap API key creates owners; owner-scoped keys can be issued and revoked. Newly issued keys are only returned once and their hashes are persisted.
- Secret comparison uses `MessageDigest.isEqual`; keep secrets outside tracked files and rotate them if exposed.
- Destination validation accepts only HTTP/HTTPS URLs with a host and rejects URL user-info.
- Compose publishes all service ports on `127.0.0.1` by default; changing `APP_BIND_ADDRESS` can expose them to other interfaces.
- Redis has no password in the sample Compose setup.
- Forwarded client IPs are ignored unless the socket peer matches an explicitly configured `RATE_LIMIT_TRUSTED_PROXIES` entry. Configure only proxies that sanitize/append `X-Forwarded-For`; never trust arbitrary client headers.
- Set `PUBLIC_BASE_URL` to the externally reachable origin when generating links.
- This is a local Compose setup, not a hosted production deployment. Remote use needs TLS termination, access controls, protected secrets, database backups, and network restrictions.

## Troubleshooting

| Symptom | Check |
|---|---|
| App cannot connect to PostgreSQL | Check Compose health, JDBC URL, username, and password. |
| Flyway migration fails | Confirm PostgreSQL is reachable and the database user can create tables and indexes. Add a migration rather than editing one already applied. |
| Management endpoint returns `401` | Send `Authorization: Bearer <API_KEY>` and confirm it matches app configuration. |
| Requests return `429` | Check the limit/window settings and `Retry-After`. |
| Requests return `503` | Redis is down and `RATE_LIMIT_FAIL_OPEN=false`; restore Redis or intentionally choose fail-open behavior. |
| A deactivated alias still redirects | Redis invalidation normally follows the deactivation commit; a Redis outage can leave a cached destination valid for at most five seconds. |
| Grafana has no data | Check `http://localhost:9090/targets` and `/actuator/prometheus`. |
| Compose reports a port conflict | Stop the conflicting local service or change the host-side port mapping. |
| Maven is unavailable | The repository has no Maven wrapper; a local Maven build requires Maven to be available. |

## Limitations and possible next steps

| Current limitation | Possible follow-up |
|---|---|
| Trusted proxy configuration | Keep trusted proxy CIDRs narrow and ensure each proxy sanitizes or appends forwarded headers safely. |
| Click event details are retained for 90 days by default | Adjust `ANALYTICS_RETENTION_DAYS`; lifetime counters remain, while older daily event detail is deleted. |
| No user-facing management UI | Add a UI separately if useful; Swagger is currently the interactive API explorer. |

These are possible future improvements, not features currently implemented.

## Repository layout

| Path | Purpose |
|---|---|
| `src/main/java/.../api` | REST controllers, request/response records, problem responses |
| `src/main/java/.../config` | API-key auth, rate limiter, request ID, web configuration |
| `src/main/java/.../domain` | Link and click JPA entities |
| `src/main/java/.../repository` | PostgreSQL repositories and click aggregation |
| `src/main/java/.../service` | URL validation, link lifecycle, caching, redirects, analytics |
| `src/main/resources/db/migration` | Flyway SQL migrations |
| `src/test/java` | Unit and Testcontainers integration tests |
| `deployments/docker-compose.yml` | Local app, database, cache, and monitoring stack |
| `deployments/backup-loop.sh` | Scheduled PostgreSQL dump, verification, and retention |
| `deployments/restore-check.sh` | Restore a backup into an isolated verification database |
| `deployments/observability` | Prometheus config and Grafana provisioning |
| `tests/load/k6.js` | Optional k6 script |
| `assets` | Self-hosted README visuals |
| `docs` | Owner-focused architecture, API, development, and operations notes |

## Operations and documentation

These documents are written for maintaining this **personal project**; they do not establish public support or contribution processes.

- [Architecture and data-flow notes](docs/architecture.md)
- [API contract and examples](docs/api.md)
- [Local development and migration guide](docs/development.md)
- [Local operations, failure behavior, and data safety](docs/operations.md)

For the API explorer after startup, open [Swagger UI](http://localhost:8080/swagger-ui/index.html).
