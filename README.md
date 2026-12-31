<p align="center">
  <img src="assets/shortener-typing.svg" alt="Navy and teal URL shortener banner: Short links. Secure control. Clear insights. A short URL flows through rate limiting to analytics." width="100%">
</p>

A Java REST service for creating short links, managing owners and API keys, limiting requests, serving temporary redirects, recording click analytics, and moderating abuse reports.

PostgreSQL is the **durable source of truth**; Redis provides destination caching and atomic request-rate tracking. *The database keeps the books; Redis keeps the fast lane moving.*

> *Create with confidence. Redirect quickly. Keep the data and the keys under your control.*

> [!IMPORTANT]
> **Start here:** run the full local stack with Docker Compose, open the dashboard at `http://localhost:8080/`, and use the sample API key shown below. The sample credentials are for trusted local development only.

**Explore:** [05 Quick start](#05-quick-start) · [04 API overview](#04-api-overview) · [03 How it works](#03-how-it-works) · [06 Configuration](#06-configure-your-deployment) · [13 Safe deployment](#13-deploy-safely)

## 01· Features at a glance

- Create generated **seven-character Base62 aliases** or owner-approved custom aliases.
- Validate absolute HTTP/HTTPS destinations and reject URL user-info.
- Set link expiration, deactivate links, reactivate abuse-disabled links, and purge link analytics.
- Keep click totals and lifetime metadata while retaining detailed click events for a configurable period.
- Export UTC daily click statistics as CSV.
- Use the owner dashboard to create links, view click activity, deactivate links, and download **locally generated QR-code PNGs**.
- Create owner-scoped API keys with `links:read`, `links:write`, and `keys:manage` scopes.
- Issue and revoke key credentials; persistent owner keys expire after 90 days.
- Report and moderate abusive destinations.
- Apply separate management, redirect, and optional per-key rate limits.
- Expose health, Prometheus, Swagger, and JSON structured-log signals.
- Run PostgreSQL, Redis, Prometheus, Grafana, and verified database backups with Docker Compose.

## 02· Technology stack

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

## 03· How it works

<p align="center">
  <img src="assets/url-shortener-architecture.svg" alt="URL Shortener architecture diagram" width="100%">
</p>

### Request flow

```mermaid
%%{init: {"theme": "base", "themeVariables": {
  "background": "#0b1425",
  "primaryColor": "#1a3654",
  "primaryTextColor": "#e5edf7",
  "primaryBorderColor": "#5f8cb7",
  "lineColor": "#83b4b6",
  "secondaryColor": "#173c3b",
  "secondaryTextColor": "#e5edf7",
  "tertiaryColor": "#292944",
  "tertiaryTextColor": "#e5edf7",
  "textColor": "#e5edf7",
  "edgeLabelBackground": "#172b4d",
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

    classDef client fill:#172b4d,stroke:#527ea7,color:#e5edf7
    classDef service fill:#1a3654,stroke:#5f8cb7,color:#e5edf7
    classDef data fill:#173c3b,stroke:#579b85,color:#e5edf7
    classDef cache fill:#292944,stroke:#877cb3,color:#e5edf7
    classDef observe fill:#193746,stroke:#5a8c9a,color:#e5edf7
    classDef reject fill:#34334c,stroke:#8985b0,color:#eef0f7
    class Client,Visitor client
    class Service,Auth,MgmtLimit,RedirectLimit,Cache service
    class Database,Redis data
    class Prometheus,Grafana observe
    class R429,R401 reject
    class Redirect cache
```

Management routes have a **client-address limit** and, when enabled, an additional per-key limit. Public redirects have their own quota, but do not require authentication.

See [architecture notes](docs/architecture.md) for data flow, consistency behavior, cache lifetimes, and Redis algorithm details.

## 04· API overview

All `/api/v1/**` routes require:

<p><img src="assets/readme-http-auth.svg" alt="HTTP code card showing the Bearer authorization header with an API key placeholder." width="100%"></p>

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

### Manage links in the dashboard

Open `http://localhost:8080/` while the application is running. Connect with an API key to list your links, create short links, view click activity, and deactivate active links. **Key handling:** <ins>the dashboard keeps the key in tab memory only</ins>—not ~~localStorage~~ or cookies. Active links also have a QR PNG download; encoding happens in the browser, and only the short URL is included in the QR code. No key or URL is sent to a QR service; the browser handles the job without a scenic internet detour. The built-in encoder supports short URLs up to 271 UTF-8 bytes.

### Create a short link

<p><img src="assets/readme-create-link.svg" alt="Bash code card exporting the sample API key and sending a short-link request with destination, alias, and expiry." width="100%"></p>

Use a custom alias between 3 and 32 characters, or omit `customAlias` to generate a seven-character Base62 alias. Omit `expiresAt` for a link that does not expire.

Send `Idempotency-Key: <1-128-safe-ASCII-characters>` on create requests to make retries safe for 24 hours.

### Inspect, deactivate, and test redirects

<p><img src="assets/readme-inspect-links.svg" alt="Bash code card listing links, reading link metadata and statistics, testing a redirect, and deactivating a link." width="100%"></p>

Successful redirects use `302 Found`, set `Location`, and return `Cache-Control: no-store`.

## 05· Quick start

### Requirements

| Goal | Required |
|---|---|
| Full local stack | Docker Engine/Desktop and Docker Compose v2 |
| Maven build or tests | Java 21 and Maven |
| Optional load test | k6, or Dockerized k6 |

This repository does not include a Maven wrapper.

### Launch the full stack

From the repository root:

<p><img src="assets/readme-compose-up.svg" alt="Bash code card starting the complete Docker Compose stack." width="100%"></p>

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

<p><img src="assets/readme-compose-down.svg" alt="Bash code card stopping Compose containers without deleting volumes." width="100%"></p>

`down -v` deletes PostgreSQL, backup, Prometheus, and Grafana volume data. Do not use it unless that data can be discarded.

> [!WARNING]
> **Keep the management port private.** Actuator health and metrics are served on `MANAGEMENT_PORT` (8081 in Compose by default). Do not expose this port to the public internet.

### Run from source with Maven

Start PostgreSQL and Redis only:

<p><img src="assets/readme-start-dependencies.svg" alt="Bash code card starting only the PostgreSQL and Redis dependencies." width="100%"></p>

Bash:

<p><img src="assets/readme-run-bash.svg" alt="Bash code card setting local development credentials and starting the Spring Boot application with Maven." width="100%"></p>

PowerShell:

<p><img src="assets/readme-run-powershell.svg" alt="PowerShell code card setting local development credentials and starting the Spring Boot application with Maven." width="100%"></p>

The application validates the database schema and applies pending Flyway migrations at startup.

## 06· Configure your deployment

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

<p><img src="assets/readme-compose-env.svg" alt="Bash code card setting replacement local secrets and launching Docker Compose." width="100%"></p>

### Production profile safeguards

For deployments outside trusted local development, activate the production profile and provide `REDIS_PASSWORD` through your secret manager. The profile fails configuration resolution if the password is missing, fails closed when Redis cannot enforce a limit, and exposes only health and Prometheus Actuator endpoints on the management port.

> [!CAUTION]
> <ins>Keep `MANAGEMENT_PORT` on a private monitoring/control-plane network.</ins> It has no endpoint authentication; do not route it from the public internet. See [production operations guidance](docs/operations.md#production-profile-and-management-access) before deployment.

## 07· Authentication and API key scopes

- `links:read`: list links, read metadata, and view/export statistics.
- `links:write`: create, deactivate, purge, and reactivate links.
- `keys:manage`: issue, list, audit, and revoke keys.
- New owner keys default to `links:read` and `links:write`.
- An issuer cannot grant a scope it does not hold.
- The bootstrap administrator can create owners and grant any scope.
- Persisted keys expire after 90 days and are never shown again after issuance.
- A key cannot revoke itself.

Create an owner with the bootstrap key:

<p><img src="assets/readme-create-owner.svg" alt="Bash code card creating team-a with links:read, links:write, and keys:manage scopes using the bootstrap key." width="100%"></p>

Save the returned `apiKey` immediately.

## 08· Rate limits and Redis

| Algorithm | Redis structure | Tradeoff |
|---|---|---|
| Fixed window | String counter plus expiry | Efficient; requests can straddle a window boundary |
| Sliding window | Sorted set of timestamps | Rolling precision; more memory and Redis work |

The algorithms use incompatible Redis data types. Switching an existing Redis database while limiter state is present can produce `WRONGTYPE` errors. Use a fresh Redis database or deliberately remove only limiter keys before switching.

By default, a Redis outage returns `503 Service Unavailable` because rate limits cannot be enforced. Set `RATE_LIMIT_FAIL_OPEN=true` to continue request handling and report remaining quota as `unavailable`. A **429 is the limiter's polite “not yet”**; check `Retry-After` before retrying.

Forwarded IP headers are ignored unless the socket peer matches `RATE_LIMIT_TRUSTED_PROXIES`. Configure only controlled proxies that sanitize or append `X-Forwarded-For`.

## 09· Analytics and data retention

- `short_links` stores alias, destination, owner, timestamps, active state, abuse state, lifetime count, and last-click time.
- `link_clicks` stores timestamped click events.
- The scheduled retention job removes events older than `ANALYTICS_RETENTION_DAYS`; lifetime counters remain. Detailed click events follow the configured retention; the lifetime tally stays.
- Soft-deactivation does not ~~delete~~ a link. An explicit data purge clears click history and idempotency records while keeping the alias and destination.
- Stats ranges are limited to 366 UTC days.
- CSV export contains only daily click counts.
- Explicit link-data purge resets lifetime analytics and removes associated click events and idempotency records.
- `ABUSE_REPORT_RETENTION_DAYS` and `API_KEY_AUDIT_RETENTION_DAYS` independently control scheduled cleanup of resolved reports and API-key audit events. A value of `0` disables cleanup; pending abuse reports are never deleted by this job.

## 10· Abuse reporting and moderation

Report a destination publicly:

<p><img src="assets/readme-abuse-report.svg" alt="Bash code card submitting a public abuse report for launch-2026 for administrator review." width="100%"></p>

Reporting stores a pending report for administrator review; it is a request for review, **not an instant banhammer**. The link stays active until an administrator acts. Reporter IP and contact details are not collected.

The bootstrap administrator can list reports at `GET /api/v1/admin/abuse-reports`, disable a reported link at `POST /api/v1/admin/abuse-reports/{reportId}/disable`, dismiss a report at `POST /api/v1/admin/abuse-reports/{reportId}/dismiss`, or reactivate an abuse-disabled link at `POST /api/v1/admin/abuse-reports/{reportId}/reactivate`. Each decision resolves pending reports for that alias with its resolution and administrator key ID recorded. An owner key with `links:write` can reactivate its own abuse-disabled link at `POST /api/v1/links/{alias}/reactivate`.

## 11· Tests and load checks

<p><img src="assets/readme-maven-tests.svg" alt="Bash code card running the Maven test and verification lifecycle." width="100%"></p>

- Unit tests cover validation, proxy resolution, limiter failure behavior, cache invalidation, key lifecycle, and retention.
- `LinkApiIntegrationTest` uses Testcontainers for PostgreSQL and Redis.
- The integration-test class skips when Docker is unavailable.
- GitHub Actions runs `mvn --batch-mode verify` with Java 21 for pushes to `main` and pull requests.

Optional k6 load test:

<p><img src="assets/readme-k6-load-test.svg" alt="Bash code card running the optional k6 load test against the local API." width="100%"></p>

The load script must respect the configured management and key limits.

## 12· Metrics and observability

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

## 13· Deploy safely

- Replace the bootstrap API key, database password, Grafana password, and Redis setup before remote use.
- Compose publishes ports on `127.0.0.1` by default.
- The sample Redis service has no authentication.
- Set `PUBLIC_BASE_URL` to the externally reachable origin.
- Use TLS termination and network restrictions for any non-local deployment.
- Keep `RATE_LIMIT_TRUSTED_PROXIES` narrow and only trust proxies that sanitize forwarding headers.
- PostgreSQL, Redis, Prometheus, and Grafana volumes are not external backup systems; copy backups off-host for real recovery.
- This repository is a local/personal-project deployment, not a hardened production service.

## 14· Troubleshooting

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

## 15· Repository map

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

## 16· Further documentation

- [API contract](docs/api.md)
- [Architecture notes](docs/architecture.md)
- [Development guide](docs/development.md)
- [Local operations](docs/operations.md)
