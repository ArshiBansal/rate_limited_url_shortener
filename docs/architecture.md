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
4. The controller responds with `302 Found`, a `Location` header, and `Cache-Control: no-store` so clients revisit the service and redirects are not cached permanently.

The cache holds the destination and optional expiry, not a complete link record. Cache hits verify active and expiry state against PostgreSQL before returning the destination. Cache invalidation on deactivation is still attempted; if Redis is unavailable, the stale entry can remain until its TTL expires (up to 24 hours), but it is not served after the database update becomes visible.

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

`short_links.alias` is the primary key. Deactivation is a soft state change, so aliases remain reserved. Click events have a foreign key to their short link. A scheduled cleanup deletes event rows older than the configured retention period (90 days by default); this preserves the lifetime aggregate on each short-link row but limits historical daily detail to the retained events.

### Schema ownership

- Flyway applies numbered SQL migrations from `src/main/resources/db/migration`.
- Hibernate is configured with `ddl-auto: validate`; it verifies mappings but does not create or alter tables.
- Add a new migration for a schema change rather than editing a migration already applied to a database.
- Indexes support alias-and-time analytics and timestamp-based retention cleanup; daily analytics cover the latest 30 days while the lifetime counter covers all successful redirects.

## Rate-limit algorithm details

| Algorithm | Redis representation | Operational consequence |
|---|---|---|
| Fixed window | String counter with expiry, updated with `INCR`/`PEXPIRE` in Lua | Efficient; a burst can straddle two fixed-window boundaries |
| Sliding window | Sorted set of timestamped requests; old entries are pruned and new ones added in Lua | More precise rolling limit; uses more Redis memory and per-request set work |

Both use keys in the `rate-limit:<resolved-client-address>` namespace. By default, the socket remote address is used. Forwarded IPs are parsed only when the socket peer is in `RATE_LIMIT_TRUSTED_PROXIES`; the `X-Forwarded-For` chain is traversed from right to left through configured trusted proxies to find the first untrusted address. Invalid chains fall back to the socket peer. The key does not include the algorithm. Changing algorithms while state is live can produce a Redis `WRONGTYPE` error because one algorithm uses strings and the other sorted sets. Plan a controlled limiter-key cleanup or use a fresh Redis database when switching algorithms; do not flush a shared Redis database.

## Design choices and known consistency limits

- PostgreSQL remains the durable source of truth; Redis cache failures fall back to PostgreSQL.
- Rate limiting defaults to fail-open. Set `RATE_LIMIT_FAIL_OPEN=false` to reject requests with `503` when Redis cannot enforce a limit.
- Request identity uses the socket remote address unless that peer is an explicitly trusted proxy; forwarded headers from any other peer are ignored.
- Individual click events are pruned on the configured daily schedule; lifetime click counts remain on each link.
- One shared API key protects management routes. There is no account system or per-key policy.
- The local Compose stack binds its ports to loopback and uses explicit local-only credentials; it remains a development convenience, not a hardened public deployment.
