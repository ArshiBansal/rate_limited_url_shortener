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

The Compose file uses named volumes `postgres-data`, `prometheus-data`, and `grafana-data`. `docker compose ... down` stops and removes containers but retains volume data. Adding `-v` deletes the volumes.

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
| Redis unavailable during deactivation invalidation | PostgreSQL is updated, but a cached destination may remain redirectable until the cache TTL (up to 24 hours). |
| PostgreSQL unavailable | Persistent link lookups, writes, and analytics cannot be served; inspect app and database logs. |
| Prometheus cannot scrape the API | Check the app health, Compose network, target URL, and `/actuator/prometheus`. |

Use the fail-open setting deliberately: it favors availability over enforcing a request cap during Redis outages. Fail-closed favors request control but makes Redis availability part of the request path.

## Data safety and recovery

- Link records and click events live in PostgreSQL; Redis is rebuildable cache/rate-limit state.
- `link_clicks` has no retention job, so the event table grows as redirects are recorded.
- The current project does not schedule or verify backups. Before a destructive local reset, create and check a database backup using a PostgreSQL backup tool such as `pg_dump`.
- Keep backup files outside the repository and protect them as user data. Do not commit them.
- Do not use `docker compose ... down -v` unless you intend to delete the local database and observability volumes.

After a data restore, verify the migration history, check the app readiness endpoint, and inspect a known link and its stats before relying on the service.

## Secrets and network exposure

The default API key, database password, Grafana login, and unauthenticated Redis are for local use only. Set unique `API_KEY`, `DATABASE_PASSWORD`, and `GRAFANA_ADMIN_PASSWORD` values for a personal deployment; configure Redis authentication and firewall rules if it is reachable outside the local host.

Compose publishes all service ports. Restrict them to trusted interfaces/networks or put the app behind a TLS-terminating reverse proxy before remote access. The service uses the socket remote address for rate limiting and does not trust forwarded-IP headers; a reverse proxy may therefore cause all clients to share one limit.

## Routine shutdown

```bash
docker compose -f deployments/docker-compose.yml down
```

This preserves named volumes. Do not add `-v` unless deleting local state is intended.
