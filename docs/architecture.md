# Architecture notes

These notes describe the current implementation for the project owner. They are intended to help maintain and change this personal project, not to define a public support or service commitment.

## Components

| Component | Responsibility |
|---|---|
| Spring MVC controllers | Expose management routes under `/api/v1/links` and public redirects at `/{alias}` |
| Link service | Validate destinations and aliases, apply expiry/deactivation rules, resolve redirects, and record clicks |
| PostgreSQL | Authoritative link state, lifetime click counters, and individual click events |
| Redis | Cache destinations and atomically track request windows with Lua scripts |
| API-key interceptor | Requires the configured Bearer key for `/api/v1/**`; redirects do not require a key |
| Rate-limit interceptor | Runs before API-key validation and applies a remote-address limit to all routes except health and API documentation |
| Actuator / Micrometer | Health probes and application metrics |
| Prometheus / Grafana | Scrape the application metrics and display the provisioned dashboard |

## Request paths

### Management operations

1. The rate-limit interceptor checks the client address in Redis.
2. The API-key interceptor validates `Authorization: Bearer <API_KEY>`.
3. Spring validates the request DTO; the service validates URL syntax, alias rules, and expiration.
4. PostgreSQL stores the link. The database primary key and alias constraint are the final uniqueness check.
5. Link metadata is returned with the configured `PUBLIC_BASE_URL`.

### Redirects

1. The request is rate-limited; redirects are otherwise public.
2. The service checks Redis for the destination. On a cache miss, it loads and validates the link in PostgreSQL, then caches the destination.
3. A successful redirect inserts a `link_clicks` row and updates the link's lifetime counter and last-click timestamp.
4. The controller responds with `301 Moved Permanently` and a `Location` header.

The cache holds the destination and optional expiry, not a complete link record. On a cache hit, the redirect path does not re-read the link's active flag from PostgreSQL; deletion relies on cache invalidation. If Redis cannot invalidate an entry during deactivation, that cached URL can remain available until its TTL expires (up to 24 hours).

## Data model

```mermaid
erDiagram
    SHORT_LINKS ||--o{ LINK_CLICKS : records
    SHORT_LINKS {
        varchar alias PK
        varchar original_url
        timestamptz created_at
        timestamptz expires_at
        boolean active
        bigint click_count
        timestamptz last_clicked_at
    }
    LINK_CLICKS {
        bigint id PK
        varchar alias FK
        timestamptz clicked_at
    }
```

`short_links.alias` is the primary key. Deactivation is a soft state change, so aliases remain reserved. Click events have a foreign key to their short link and are not currently pruned.

### Schema ownership

- Flyway applies numbered SQL migrations from `src/main/resources/db/migration`.
- Hibernate is configured with `ddl-auto: validate`; it verifies mappings but does not create or alter tables.
- Add a new migration for a schema change rather than editing a migration already applied to a database.
- The `link_clicks` index supports alias-and-time queries; daily analytics cover the latest 30 days while the lifetime counter covers all successful redirects.

## Rate-limit algorithm details

| Algorithm | Redis representation | Operational consequence |
|---|---|---|
| Fixed window | String counter with expiry, updated with `INCR`/`PEXPIRE` in Lua | Efficient; a burst can straddle two fixed-window boundaries |
| Sliding window | Sorted set of timestamped requests; old entries are pruned and new ones added in Lua | More precise rolling limit; uses more Redis memory and per-request set work |

Both use keys in the `rate-limit:<remote-address>` namespace. The key does not include the algorithm. Changing algorithms while state is live can produce a Redis `WRONGTYPE` error because one algorithm uses strings and the other sorted sets. Plan a controlled limiter-key cleanup or use a fresh Redis database when switching algorithms; do not flush a shared Redis database.

## Design choices and known consistency limits

- PostgreSQL remains the durable source of truth; Redis cache failures fall back to PostgreSQL.
- Rate limiting defaults to fail-open. Set `RATE_LIMIT_FAIL_OPEN=false` to reject requests with `503` when Redis cannot enforce a limit.
- Request identity uses the socket's remote address. Forwarded-IP headers are not trusted, so traffic behind one proxy can share the proxy's limit.
- Click events are retained indefinitely. There is no cleanup job or retention configuration.
- One shared API key protects management routes. There is no account system or per-key policy.
- The local Compose stack exposes service ports and uses development credentials; it is a local development convenience, not a hardened public deployment.
