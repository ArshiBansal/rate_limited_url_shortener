# Local operations notes

This is a small operational reference for running the personal project on a trusted development machine. The included Compose configuration is not a hardened production deployment or an availability commitment.

## Bring the stack up and inspect it

```bash
docker compose -f deployments/docker-compose.yml up --build
docker compose -f deployments/docker-compose.yml ps
docker compose -f deployments/docker-compose.yml logs -f app
```

Services and local endpoints:

| Service | Host port | Operational use |
|---|---:|---|
| App | `8080` | REST API, Swagger UI, health and metrics endpoints |
| PostgreSQL | `5432` | Persistent link records and click events |
| Redis | `6379` | Rate-limit keys and cached destinations |
| PostgreSQL backup | — | Daily verified custom-format dumps in `postgres-backups` volume |
| Prometheus | `9090` | Scrape target status at `/targets` |
| Grafana | `3000` | Provisioned URL Shortener dashboard |

All published service ports bind to `127.0.0.1` by default. The `APP_BIND_ADDRESS` variable changes that address; do so only when remote access is intended and protected. Compose uses clearly named local-only API, database, and Grafana credentials; set unique values in `.env` before any non-local use. The Compose file uses named volumes `postgres-data`, `postgres-backups`, `prometheus-data`, and `grafana-data`. `docker compose ... down` stops and removes containers but retains volume data. Adding `-v` deletes the volumes, including backups.

## Health and metrics

- Liveness: `http://localhost:8080/actuator/health/liveness`
- Readiness: `http://localhost:8080/actuator/health/readiness`
- Prometheus scrape endpoint: `http://localhost:8080/actuator/prometheus`
- Prometheus targets: `http://localhost:9090/targets`
- Grafana dashboard: `http://localhost:3000`
- Combined component status: `http://localhost:8080/actuator/health` (details remain hidden)

The dashboard is provisioned from `deployments/observability/grafana`. It charts request rate and p95 latency, redirect p95 latency, 429 rate, JVM heap, active database connections, and PostgreSQL/Redis failure counters. HTTP metrics use route templates and status codes; Redis failure metrics use a fixed `operation` set (`cache_read`, `cache_write`, `cache_invalidation`, `rate_limit`). Aliases, API keys, URLs, and client IPs are never metric labels. The health endpoints are excluded from the request limiter; management API routes, redirects, and public abuse reports are limited.

### Production profile and management access

For a non-local deployment, activate Spring's `production` profile (for example, set `SPRING_PROFILES_ACTIVE=production`). It makes rate limiting fail closed when Redis is unavailable, moves Actuator to `MANAGEMENT_PORT` (8081 by default), and exposes only health and the Prometheus scrape endpoint there. Configure Prometheus to scrape the app's management port at `/actuator/prometheus`.

The management endpoints do not provide authentication. Do not publish or route the management port from the public network; allow it only on a private monitoring/control-plane network. The regular application port can be routed through the intended ingress separately. Production must set `REDIS_PASSWORD` from a secret provider and configure the Redis server with the same secret. The profile intentionally fails configuration resolution if `REDIS_PASSWORD` is absent. The local Compose stack remains unauthenticated for Redis and is for trusted development use only; it is not a production deployment template.

## Failure behavior

| Failure | Current response |
|---|---|
| Redis unavailable during rate-limit check, `RATE_LIMIT_FAIL_OPEN=false` (default) | Request receives `503 Service Unavailable`. |
| Redis unavailable during rate-limit check, `RATE_LIMIT_FAIL_OPEN=true` | Request continues without an enforced limit; a warning is logged and remaining quota is reported as `unavailable`. |
| Redis unavailable during cache read/write | Service falls back to PostgreSQL and logs the cache failure. |
| Redis unavailable during deactivation invalidation | PostgreSQL remains authoritative; stale cache state can be served only until the five-second maximum TTL. The failed invalidation is logged. |
| PostgreSQL unavailable | Persistent link lookups, writes, and analytics cannot be served; the app returns `503`, increments `shortener_database_failures_total`, and logs app/database errors. |
| Redis unavailable during cache or rate-limit operations | Cache/rate-limit failure counters increment by a bounded operation label; rate-limit response still follows `RATE_LIMIT_FAIL_OPEN`. |
| Prometheus cannot scrape the API | Check the app health, Compose network, target URL, and `/actuator/prometheus`. |

Use the fail-open setting deliberately: it favors availability over enforcing a request cap during Redis outages. The default fail-closed policy favors request control but makes Redis availability part of the request path.

The `production` profile sets `RATE_LIMIT_FAIL_OPEN=false`; local defaults remain fail-open.

## Data safety and recovery

- Link records and click events live in PostgreSQL; Redis is rebuildable cache/rate-limit state.
- The `postgres-backup` Compose service writes a custom-format dump immediately on startup, checks its archive and restores it into a temporary verification database, then repeats every `BACKUP_INTERVAL_SECONDS` (daily by default). It removes verified dumps older than `BACKUP_RETENTION_DAYS` (seven days by default).
- The backup container writes a last-success timestamp only after restore verification succeeds. Its Docker healthcheck becomes unhealthy if no verified backup completes within `2 * BACKUP_INTERVAL_SECONDS + 60` seconds. Inspect with `docker compose -f deployments/docker-compose.yml ps` and `docker compose -f deployments/docker-compose.yml logs postgres-backup`; failures include separate dump, archive, and restore-check diagnostics.
- A daily scheduled job deletes `link_clicks` events older than `ANALYTICS_RETENTION_DAYS` (90 days by default). Lifetime counts on `short_links` remain until `DELETE /api/v1/links/{alias}/data`, which also deletes linked idempotency records, resets the aggregate and last-click timestamp, and retains the destination and alias reservation. Soft deactivation does not delete analytics. Idempotency rows are otherwise retained for 24 hours.
- Resolved abuse reports and API-key audit events can be retained for configurable periods. Set `ABUSE_REPORT_RETENTION_DAYS` and `API_KEY_AUDIT_RETENTION_DAYS` independently; both default to `0`, which disables cleanup. Positive values delete records older than their respective day counts on the schedule in `AUDIT_RETENTION_CRON` (03:45 daily by default). Pending abuse reports are never deleted by this job. The same variables are passed through by Compose, with cleanup disabled by default. Abuse-report reasons should not contain reporter contact details.
- Persisted API keys expire after 90 days; the migration gives existing keys a 90-day rotation period from rollout. The configured bootstrap `API_KEY` is environment-managed and does not expire through the database.
- Backups live in a separate named Docker volume and are not a substitute for off-host copies. Protect backup data and do not commit it.
- Do not use `docker compose ... down -v` unless you intend to delete the local database and observability volumes.

To test the newest backup without replacing the live database, choose a backup file and restore it into an isolated database:

```bash
docker compose -f deployments/docker-compose.yml exec postgres-backup \
  sh /usr/local/bin/restore-check.sh /backups/shortener-YYYYMMDDTHHMMSSZ.dump shortener_restore_check
```

The script fails unless PostgreSQL can restore the dump and the expected `short_links` table exists. Inspect the restored data and drop the verification database when finished:

```bash
docker compose -f deployments/docker-compose.yml exec postgres \
  dropdb -U shortener shortener_restore_check
```

For an actual recovery, stop the app, take an additional copy of the current data, restore into the intended database, then check Flyway history, readiness, and known link records/stats before restarting normal traffic.

## Secrets and network exposure

The application has no built-in API-key default and fails to start when `API_KEY` is unset or blank. The configured key is the bootstrap administrator credential; protect it because it can create owners. Compose supplies explicit local-only credentials for convenience; replace them with unique secrets before any remote deployment. With the `production` profile, inject `REDIS_PASSWORD` through a secret provider and configure the Redis server with the matching password. Do not commit credentials or secrets to the repository.

Compose ports are loopback-bound by default. Restrict services to trusted interfaces/networks or put the app behind a TLS-terminating reverse proxy before remote access. Rate limiting ignores forwarded headers unless the proxy's socket IP/CIDR is listed in `RATE_LIMIT_TRUSTED_PROXIES`. Configure only trusted proxies that sanitize or correctly append `X-Forwarded-For`; otherwise spoofed headers could bypass per-client limits.

## Routine shutdown

```bash
docker compose -f deployments/docker-compose.yml down
```

This preserves named volumes. Do not add `-v` unless deleting local state is intended.
