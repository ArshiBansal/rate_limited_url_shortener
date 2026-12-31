<p align="center">
  <img src="assets/shortener-typing.svg" alt="Short URL service technology banner" width="100%">
</p>

A Java REST service for creating short links, managing owners and API keys, limiting requests, serving temporary redirects, recording click analytics, and moderating abuse reports.

PostgreSQL is the durable source of truth. Redis provides destination caching and atomic request-rate tracking.

> *Create with confidence. Redirect quickly. Keep the data and the keys under your control.*

> [!IMPORTANT]
> **Start here:** run the full local stack with Docker Compose, open the dashboard at `http://localhost:8080/`, and use the sample API key shown below. The sample credentials are for trusted local development only.

**Explore:** [Quick start](#quick-start) · [API](#api-overview) · [Architecture](#architecture) · [Configuration](#configuration) · [Security](#security-and-deployment)

## Features

- Create generated seven-character Base62 aliases or owner-approved custom aliases.
- Validate absolute HTTP/HTTPS destinations and reject URL user-info.
- Set link expiration, deactivate links, reactivate abuse-disabled links, and purge link analytics.
- Keep click totals and lifetime metadata while retaining detailed click events for a configurable period.
- Export UTC daily click statistics as CSV.
- Use the owner dashboard to create links, view click activity, deactivate links, and download locally generated QR-code PNGs.
- Create owner-scoped API keys with `links:read`, `links:write`, and `keys:manage` scopes.
- Issue and revoke key credentials; persistent owner keys expire after 90 days.
- Report and moderate abusive destinations.
- Apply separate management, redirect, and optional per-key rate limits.
- Expose health, Prometheus, Swagger, and JSON structured-log signals.
- Run PostgreSQL, Redis, Prometheus, Grafana, and verified database backups with Docker Compose.

## Technology

| Area | Technology |
|---|---|
| Application | Java 21, Spring Boot 3.4, Spring MVC, Bean Validation |
| Persistence | PostgreSQL 16, Spring Data JPA, Flyway |
| Cache and limits | Redis 7, Spring Data Redis, Lua scripts |
| API documentation | Springdoc OpenAPI, Swagger UI |
| Observability | Spring Actuator, Micrometer, Prometheus, Grafana |
| Build | Maven |
| Tests | JUnit, MockMvc, Testcontainers, k6 |
| CI | GitHub Actions |

<p align="center">
  <img src="assets/url-shortener-tech-stack.svg" alt="Java, Spring Boot, PostgreSQL, Redis, Docker Compose, Prometheus, and Grafana" width="100%">
</p>

## Architecture

<p align="center">
  <img src="assets/url-shortener-architecture.svg" alt="URL Shortener architecture diagram" width="100%">
</p>

### Request flow

```mermaid
%%{init: {"theme": "base", "themeVariables": {
  "primaryColor": "#dce8f5",
  "primaryTextColor": "#172b4d",
  "primaryBorderColor": "#365f91",
  "lineColor": "#476a78",
  "secondaryColor": "#dcefe8",
  "tertiaryColor": "#e7e2f2",
  "fontFamily": "ui-sans-serif, system-ui, sans-serif"
}}}%%
flowchart LR
    Client["Browser or API client"] --> MgmtLimit{"Management quota"}
    MgmtLimit -->|"Exceeded"| R429["429 Too Many Requests"]
    MgmtLimit -->|"Allowed"| Auth{"Bearer API key"}
    Auth -->|"Invalid"| R401["401 Unauthorized"]
    Auth -->|"Valid and authorized"| Service["Spring Boot service"]
    Service <-->|"Links, owners, clicks"| Database[("PostgreSQL")]
    Service <-->|"Cache and atomic limits"| Redis[("Redis")]

    Visitor["Redirect visitor"] --> RedirectLimit{"Redirect quota"}
    RedirectLimit -->|"Exceeded"| R429
    RedirectLimit -->|"Allowed"| Cache{"Destination cached?"}
    Cache -->|"Miss: verify and load"| Database
    Database -->|"Active destination"| Cache
    Cache -->|"Hit"| Redirect["302 · Cache-Control: no-store"]

    Service -.->|"Actuator scrape"| Prometheus["Prometheus"]
    Prometheus -->|"PromQL"| Grafana["Grafana"]

    classDef client fill:#edf3fa,stroke:#42658a,color:#172b4d
    classDef service fill:#dce8f5,stroke:#365f91,color:#172b4d
    classDef data fill:#dcefe8,stroke:#39745b,color:#172b4d
    classDef cache fill:#e7e2f2,stroke:#625486,color:#172b4d
    classDef observe fill:#e4edf0,stroke:#476a78,color:#172b4d
    classDef reject fill:#f2e4e4,stroke:#8a4c4c,color:#402d35
    class Client,Visitor client
    class Service,Auth,MgmtLimit,RedirectLimit,Cache service
    class Database,Redis data
    class Prometheus,Grafana observe
    class R429,R401 reject
    class Redirect cache
```

Management routes are checked with a client-address limit and, when enabled, an additional per-key limit. Public redirects are also limited, but do not require authentication.

See [architecture notes](docs/architecture.md) for data flow, consistency behavior, cache lifetimes, and Redis algorithm details.

## API overview

All `/api/v1/**` routes require:

```http
Authorization: Bearer <API_KEY>
```

The configured `API_KEY` is the bootstrap administrator credential. Persisted owner keys are scoped and stored only as SHA-256 hashes.

| Method | Path | Success | Purpose |
|---|---|---:|---|
| `POST` | `/api/v1/links` | `201` | Create a generated or custom link |
| `POST` | `/api/v1/links/bulk` | `201` | Atomically create up to 100 links |
| `GET` | `/api/v1/links?page=0&size=20` | `200` | List links for the authenticated owner |
| `GET` | `/api/v1/links/{alias}` | `200` | Read link metadata |
| `DELETE` | `/api/v1/links/{alias}` | `204` | Soft-deactivate a link |
| `DELETE` | `/api/v1/links/{alias}/data` | `204` | Purge analytics and idempotency data |
| `POST` | `/api/v1/links/{alias}/reactivate` | `204` | Reactivate an abuse-disabled owned link |
| `GET` | `/api/v1/links/{alias}/stats` | `200` | Read lifetime and daily click statistics |
| `GET` | `/api/v1/links/{alias}/stats.csv` | `200` | Download daily click statistics as CSV |
| `POST` | `/api/v1/users` | `201` | Bootstrap administrator creates an owner |
| `POST` | `/api/v1/keys` | `201` | Issue an owner-scoped key |
| `GET` | `/api/v1/keys` | `200` | List key metadata |
| `GET` | `/api/v1/keys/audit` | `200` | List key lifecycle audit events |
| `DELETE` | `/api/v1/keys/{keyId}` | `204` | Revoke an owner key |
| `POST` | `/abuse/reports` | `202` | Public abuse report |
| `GET` | `/api/v1/admin/abuse-reports` | `200` | Bootstrap administrator lists reports |
| `POST` | `/api/v1/admin/abuse-reports/{reportId}/disable` | `204` | Administrator disables a reported link |
| `POST` | `/api/v1/admin/abuse-reports/{reportId}/dismiss` | `204` | Administrator dismisses a report |
| `POST` | `/api/v1/admin/abuse-reports/{reportId}/reactivate` | `204` | Administrator reactivates a link |
| `GET` | `/{alias}` | `302` | Public temporary redirect |

The complete endpoint contract, request fields, scopes, error codes, and headers are documented in [API notes](docs/api.md).

### Owner dashboard

Open `http://localhost:8080/` while the application is running. Connect with an API key to list your links, create short links, view click activity, and deactivate active links. **Key handling:** <ins>the dashboard keeps the key in tab memory only</ins>—not ~~localStorage~~ or cookies. Active links also have a QR PNG download; encoding happens in the browser, and only the short URL is included in the QR code. No key or URL is sent to a QR service. The built-in encoder supports short URLs up to 271 UTF-8 bytes.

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

Use a custom alias between 3 and 32 characters, or omit `customAlias` to generate a seven-character Base62 alias. Omit `expiresAt` for a link that does not expire.

Send `Idempotency-Key: <1-128-safe-ASCII-characters>` on create requests to make retries safe for 24 hours.

### Read, deactivate, and redirect

```bash
curl -H "Authorization: Bearer $API_KEY" \
  "http://localhost:8080/api/v1/links?page=0&size=20"

curl -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026

curl -H "Authorization: Bearer $API_KEY" \
  "http://localhost:8080/api/v1/links/launch-2026/stats?from=2026-01-01&to=2026-01-31"

curl -i http://localhost:8080/launch-2026

curl -i -X DELETE \
  -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026
```

Successful redirects use `302 Found`, set `Location`, and return `Cache-Control: no-store`.

## Quick start

### Requirements

| Goal | Required |
|---|---|
| Full local stack | Docker Engine/Desktop and Docker Compose v2 |
| Maven build or tests | Java 21 and Maven |
| Optional load test | k6, or Dockerized k6 |

This repository does not include a Maven wrapper.

### Start the complete stack

From the repository root:

```bash
docker compose -f deployments/docker-compose.yml up --build
```

| Service | Address | Local default |
|---|---|---|
| API | `http://localhost:8080` | API key `local-only-api-key-change-before-deployment` |
| Swagger UI | `http://localhost:8080/swagger-ui.html` | Service documentation |
| Prometheus metrics | `http://localhost:8081/actuator/prometheus` | Management port; no API key |
| Health probes | `http://localhost:8081/actuator/health/liveness`, `/actuator/health/readiness` | Management port; no API key |
| Prometheus | `http://localhost:9090` | No local authentication |
| Grafana | `http://localhost:3000` | `admin` / local-only password |
| PostgreSQL | `localhost:5432` | Database `shortener`, user `shortener` |
| Redis | `localhost:6379` | No password in the sample stack |

Stop containers without deleting named volumes:

```bash
docker compose -f deployments/docker-compose.yml down
```

`down -v` deletes PostgreSQL, backup, Prometheus, and Grafana volume data. Do not use it unless that data can be discarded.

> [!WARNING]
> **Keep the management port private.** Actuator health and metrics are served on `MANAGEMENT_PORT` (8081 in Compose by default). Do not expose this port to the public internet.

### Run the application from Maven

Start PostgreSQL and Redis only:

```bash
docker compose -f deployments/docker-compose.yml up -d postgres redis
```

Bash:

```bash
export API_KEY='local-development-key'
export DATABASE_USERNAME='shortener'
export DATABASE_PASSWORD='local-only-change-before-deployment'
mvn spring-boot:run
```

PowerShell:

```powershell
$env:API_KEY = "local-development-key"
$env:DATABASE_USERNAME = "shortener"
$env:DATABASE_PASSWORD = "local-only-change-before-deployment"
mvn spring-boot:run
```

The application validates the database schema and applies pending Flyway migrations at startup.

## Configuration

Compose settings are local-development defaults. The application requires non-empty `API_KEY`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` values.

The API listens on `PORT` (8080 by default). Actuator uses `MANAGEMENT_PORT`: the Compose stack defaults it to 8081 and configures Prometheus to follow that value; without Compose, the regular application profile defaults it to 8080, matching the API's default port. The production profile defaults it to 8081.

| Variable | Default | Purpose |
|---|---|---|
| `PORT` | `8080` | HTTP server port |
| `MANAGEMENT_PORT` | `8081` in Compose; otherwise `8080` (or `8081` with the production profile) | Actuator port; Compose also points Prometheus at this port |
| `APP_BIND_ADDRESS` | `127.0.0.1` | Compose loopback publish address |
| `API_KEY` | none, required | Bootstrap administrator credential |
| `PUBLIC_BASE_URL` | `http://localhost:8080` | Origin used in `shortUrl` responses |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/shortener` | PostgreSQL JDBC URL |
| `DATABASE_USERNAME` | none, required | PostgreSQL username |
| `DATABASE_PASSWORD` | none, required | PostgreSQL password |
| `REDIS_HOST` | `localhost` | Redis hostname |
| `REDIS_PORT` | `6379` | Redis port |
| `RATE_LIMIT_ALGORITHM` | `fixed-window` | `fixed-window` or `sliding-window` |
| `RATE_LIMIT_MANAGEMENT_MAX_REQUESTS` | `100` | Management requests per resolved client identity |
| `RATE_LIMIT_REDIRECT_MAX_REQUESTS` | `1000` | Redirect requests per resolved client identity |
| `RATE_LIMIT_API_KEY_MAX_REQUESTS` | `0` | Per-key management quota; `0` disables it |
| `RATE_LIMIT_WINDOW_SECONDS` | `60` | Rate-limit window size |
| `RATE_LIMIT_FAIL_OPEN` | `false` | Continue if Redis cannot check a limit; otherwise return `503` |
| `RATE_LIMIT_TRUSTED_PROXIES` | empty | Trusted proxy IP/CIDR entries allowed to supply forwarded IPs |
| `ANALYTICS_RETENTION_DAYS` | `90` | Age after which individual click events are deleted |
| `ANALYTICS_RETENTION_CRON` | `0 15 3 * * *` | Click-retention cleanup schedule |
| `ABUSE_REPORT_RETENTION_DAYS` | `0` | Retain resolved abuse reports indefinitely when `0` |
| `API_KEY_AUDIT_RETENTION_DAYS` | `0` | Retain API-key audit events indefinitely when `0` |
| `AUDIT_RETENTION_CRON` | `0 45 3 * * *` | Resolved-report and key-audit cleanup schedule |
| `BACKUP_INTERVAL_SECONDS` | `86400` | PostgreSQL dump and verification cadence |
| `BACKUP_RETENTION_DAYS` | `7` | Retention for verified backup archives |
| `GRAFANA_ADMIN_USER` | `admin` | Grafana administrator username |
| `GRAFANA_ADMIN_PASSWORD` | local-only default | Grafana administrator password |

Create a local `.env` beside `deployments/docker-compose.yml` or export variables in the shell. Never commit real secrets.

Example:

```bash
export API_KEY='replace-with-a-random-secret'
export DATABASE_PASSWORD='replace-with-a-strong-password'
export GRAFANA_ADMIN_PASSWORD='replace-with-a-strong-password'
docker compose -f deployments/docker-compose.yml up --build
```

### Production profile

For deployments outside trusted local development, activate the production profile and provide `REDIS_PASSWORD` through your secret manager. The profile fails configuration resolution if the password is missing, fails closed when Redis cannot enforce a limit, and exposes only health and Prometheus Actuator endpoints on the management port.

> [!CAUTION]
> <ins>Keep `MANAGEMENT_PORT` on a private monitoring/control-plane network.</ins> It has no endpoint authentication; do not route it from the public internet. See [production operations guidance](docs/operations.md#production-profile-and-management-access) before deployment.

## Authentication and key scopes

- `links:read`: list links, read metadata, and view/export statistics.
- `links:write`: create, deactivate, purge, and reactivate links.
- `keys:manage`: issue, list, audit, and revoke keys.
- New owner keys default to `links:read` and `links:write`.
- An issuer cannot grant a scope it does not hold.
- The bootstrap administrator can create owners and grant any scope.
- Persisted keys expire after 90 days and are never shown again after issuance.
- A key cannot revoke itself.

Create an owner with the bootstrap key:

```bash
curl -X POST http://localhost:8080/api/v1/users \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"name":"team-a","scopes":["links:read","links:write","keys:manage"]}'
```

Save the returned `apiKey` immediately.

## Redis behavior

| Algorithm | Redis structure | Tradeoff |
|---|---|---|
| Fixed window | String counter plus expiry | Efficient; requests can straddle a window boundary |
| Sliding window | Sorted set of timestamps | Rolling precision; more memory and Redis work |

The algorithms use incompatible Redis data types. Switching an existing Redis database while limiter state is present can produce `WRONGTYPE` errors. Use a fresh Redis database or deliberately remove only limiter keys before switching.

By default, Redis outage returns `503 Service Unavailable` because rate limits cannot be enforced. Set `RATE_LIMIT_FAIL_OPEN=true` to continue request handling and report remaining quota as `unavailable`.

Forwarded IP headers are ignored unless the socket peer matches `RATE_LIMIT_TRUSTED_PROXIES`. Configure only controlled proxies that sanitize or append `X-Forwarded-For`.

## Analytics and data retention

- `short_links` stores alias, destination, owner, timestamps, active state, abuse state, lifetime count, and last-click time.
- `link_clicks` stores timestamped click events.
- The scheduled retention job removes events older than `ANALYTICS_RETENTION_DAYS`; lifetime counters remain.
- Soft-deactivation does not ~~delete~~ a link. An explicit data purge clears click history and idempotency records while keeping the alias and destination.
- Stats ranges are limited to 366 UTC days.
- CSV export contains only daily click counts.
- Explicit link-data purge resets lifetime analytics and removes associated click events and idempotency records.
- Abuse reports and API-key audit events have no automatic retention job.

## Abuse reports

Report a destination publicly:

```bash
curl -X POST http://localhost:8080/abuse/reports \
  -H "Content-Type: application/json" \
  -d '{"alias":"launch-2026","reason":"The destination is a phishing page"}'
```

Reporting stores a pending report for administrator review and does not change the link's active state. Reporter IP and contact details are not collected.

The bootstrap administrator can list reports at `GET /api/v1/admin/abuse-reports`, disable a reported link at `POST /api/v1/admin/abuse-reports/{reportId}/disable`, dismiss a report at `POST /api/v1/admin/abuse-reports/{reportId}/dismiss`, or reactivate an abuse-disabled link at `POST /api/v1/admin/abuse-reports/{reportId}/reactivate`. Each decision resolves pending reports for that alias with its resolution and administrator key ID recorded. An owner key with `links:write` can reactivate its own abuse-disabled link at `POST /api/v1/links/{alias}/reactivate`.

## Testing

```bash
mvn test
mvn verify
```

- Unit tests cover validation, proxy resolution, limiter failure behavior, cache invalidation, key lifecycle, and retention.
- `LinkApiIntegrationTest` uses Testcontainers for PostgreSQL and Redis.
- The integration-test class skips when Docker is unavailable.
- GitHub Actions runs `mvn --batch-mode verify` with Java 21 for pushes to `main` and pull requests.

Optional k6 load test:

```bash
k6 run -e BASE_URL=http://localhost:8080 \
  -e API_KEY=local-development-key tests/load/k6.js
```

The load script must respect the configured management and key limits.

## Observability

| Signal | Endpoint or location |
|---|---|
| Liveness | `/actuator/health/liveness` |
| Readiness | `/actuator/health/readiness` |
| Combined health | `/actuator/health` |
| Prometheus | `/actuator/prometheus` |
| Metrics | `/actuator/metrics` |
| Prometheus targets | `http://localhost:9090/targets` |
| Grafana dashboard | `http://localhost:3000` |

The Grafana dashboard includes HTTP request and latency views, redirect latency, 429s, JVM heap, database connections, and PostgreSQL/Redis failure counters. Metric labels use route templates, status codes, and fixed operation names; aliases, keys, URLs, and client IPs are not used as labels.

## Security and deployment

- Replace the bootstrap API key, database password, Grafana password, and Redis setup before remote use.
- Compose publishes ports on `127.0.0.1` by default.
- The sample Redis service has no authentication.
- Set `PUBLIC_BASE_URL` to the externally reachable origin.
- Use TLS termination and network restrictions for any non-local deployment.
- Keep `RATE_LIMIT_TRUSTED_PROXIES` narrow and only trust proxies that sanitize forwarding headers.
- PostgreSQL, Redis, Prometheus, and Grafana volumes are not external backup systems; copy backups off-host for real recovery.
- This repository is a local/personal-project deployment, not a hardened production service.

## Troubleshooting

| Symptom | Check |
|---|---|
| Flyway startup failure | PostgreSQL health, JDBC URL, credentials, and migration history |
| `401` | Missing/invalid `Authorization: Bearer` key or expired/revoked key |
| `403` | The key lacks the required scope or administrator role |
| `429` | Request quota, window, and `Retry-After` header |
| `503` fail-closed | Redis availability and `RATE_LIMIT_FAIL_OPEN` |
| PostgreSQL unavailable | Database logs, readiness, credentials, and network |
| Stale deactivation cache | Redis invalidation failure; stale destination is bounded by its short cache TTL |
| Grafana has no data | `/actuator/prometheus` and Prometheus `/targets` |
| Port conflict | Stop the conflicting process or change the loopback host mapping |
| `mvn` unavailable | Install Maven or provide it separately; no wrapper is included |

## Repository layout

| Path | Purpose |
|---|---|
| `src/main/java/com/example/shortener/api` | REST controllers and request/response records |
| `src/main/java/com/example/shortener/config` | Authentication, rate limits, and request filtering |
| `src/main/java/com/example/shortener/domain` | JPA entities |
| `src/main/java/com/example/shortener/repository` | Database repositories and projections |
| `src/main/java/com/example/shortener/service` | Link, key, validation, abuse, and retention logic |
| `src/main/resources/db/migration` | Flyway migrations |
| `src/test/java` | Unit and Testcontainers integration tests |
| `deployments/` | Docker Compose, backup, and observability configuration |
| `tests/load/k6.js` | Optional k6 load script |
| `assets/` | README diagrams |
| `docs/` | API, architecture, development, and operations notes |

## Documentation

- [API contract](docs/api.md)
- [Architecture notes](docs/architecture.md)
- [Development guide](docs/development.md)
- [Local operations](docs/operations.md)
