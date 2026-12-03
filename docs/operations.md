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
| Prometheus | `9090` | Scrape target status at `/targets` |
| Grafana | `3000` | Provisioned URL Shortener dashboard |

All published service ports bind to `127.0.0.1` by default. The `APP_BIND_ADDRESS` variable changes that address; do so only when remote access is intended and protected. Compose uses clearly named local-only API, database, and Grafana credentials; set unique values in `.env` before any non-local use. The Compose file uses named volumes `postgres-data`, `prometheus-data`, and `grafana-data`. `docker compose ... down` stops and removes containers but retains volume data. Adding `-v` deletes the volumes.

## Health and metrics

- Liveness: `http://localhost:8080/actuator/health/liveness`
- Readiness: `http://localhost:8080/actuator/health/readiness`
- Prometheus scrape endpoint: `http://localhost:8080/actuator/prometheus`
- Prometheus targets: `http://localhost:9090/targets`
- Grafana dashboard: `http://localhost:3000`

The dashboard is provisioned from `deployments/observability/grafana`. It currently charts request rate, request p95 latency, JVM heap use, and active database connections. The health endpoints are excluded from the request limiter; management API routes and redirects are limited.

## Failure behavior

| Failure | Current response |
|---|---|
| Redis unavailable during rate-limit check, `RATE_LIMIT_FAIL_OPEN=true` | Request continues without an enforced limit; a warning is logged and remaining quota is reported as `unavailable`. |
| Redis unavailable during rate-limit check, `RATE_LIMIT_FAIL_OPEN=false` | Request receives `503 Service Unavailable`. |
| Redis unavailable during cache read/write | Service falls back to PostgreSQL and logs the cache failure. |
| Redis unavailable during deactivation invalidation | PostgreSQL remains authoritative; cached redirect hits check active/expiry state in PostgreSQL, so subsequent requests receive `404`. The failed invalidation is logged and may leave an unused cache entry until TTL. |
| PostgreSQL unavailable | Persistent link lookups, writes, and analytics cannot be served; inspect app and database logs. |
| Prometheus cannot scrape the API | Check the app health, Compose network, target URL, and `/actuator/prometheus`. |

Use the fail-open setting deliberately: it favors availability over enforcing a request cap during Redis outages. Fail-closed favors request control but makes Redis availability part of the request path.

## Data safety and recovery

- Link records and click events live in PostgreSQL; Redis is rebuildable cache/rate-limit state.
- A daily scheduled job deletes `link_clicks` events older than `ANALYTICS_RETENTION_DAYS` (90 days by default). Lifetime counts on `short_links` are not deleted; daily event detail older than the retention window is unavailable.
- The current project does not schedule or verify backups. Before a destructive local reset, create and check a database backup using a PostgreSQL backup tool such as `pg_dump`.
- Keep backup files outside the repository and protect them as user data. Do not commit them.
- Do not use `docker compose ... down -v` unless you intend to delete the local database and observability volumes.

After a data restore, verify the migration history, check the app readiness endpoint, and inspect a known link and its stats before relying on the service.

## Secrets and network exposure

The application has no built-in API-key default and fails to start when `API_KEY` is unset or blank. Compose supplies explicit local-only credentials for convenience; replace them with unique secrets and configure Redis authentication before any remote deployment.

Compose ports are loopback-bound by default. Restrict services to trusted interfaces/networks or put the app behind a TLS-terminating reverse proxy before remote access. Rate limiting ignores forwarded headers unless the proxy's socket IP/CIDR is listed in `RATE_LIMIT_TRUSTED_PROXIES`. Configure only trusted proxies that sanitize or correctly append `X-Forwarded-For`; otherwise spoofed headers could bypass per-client limits.

## Routine shutdown

```bash
docker compose -f deployments/docker-compose.yml down
```

This preserves named volumes. Do not add `-v` unless deleting local state is intended.
