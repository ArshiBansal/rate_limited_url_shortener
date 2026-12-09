# Architecture notes

These notes describe the current implementation for the project owner. They are intended to help maintain and change this personal project, not to define a public support or service commitment.

## Components

| Component | Responsibility |
|---|---|
| Spring MVC controllers | Expose management routes under `/api/v1`, public abuse reports, and redirects at `/{alias}` |
| Link service | Validate destinations and aliases, apply expiry/deactivation rules, resolve redirects, and record clicks |
| PostgreSQL | Authoritative link state, lifetime click counters, and individual click events |
| Redis | Cache destinations and atomically track request windows with Lua scripts |
| API-key interceptor | Resolves the bootstrap key or owner-scoped hashed API keys, enforces expiry and scopes, and records last use |
| Rate-limit interceptor | Applies separate remote-address limits to management routes and redirects, with an optional additional key bucket |
| Actuator / Micrometer | Health probes and application metrics |
| Prometheus / Grafana | Scrape the application metrics and display the provisioned dashboard |

## Request paths

### Management operations

1. The rate-limit interceptor checks the management client-address bucket, including for invalid-key requests.
2. The API-key interceptor resolves `Authorization: Bearer <key>` to an owner and key identity, then checks the key bucket when configured.
3. Spring validates the request DTO; the service validates URL syntax, alias rules, and expiration.
4. PostgreSQL stores the link. The database primary key and alias constraint are the final uniqueness check.
5. Link metadata is returned with the configured `PUBLIC_BASE_URL`.

### Redirects

1. The request is rate-limited; redirects are otherwise public.
2. The service checks Redis for the destination. On a cache miss, it loads and validates the link in PostgreSQL, then caches the destination.
3. A successful redirect inserts a `link_clicks` row and updates the link's lifetime counter and last-click timestamp.
4. The controller responds with `302 Found`, a `Location` header, and `Cache-Control: no-store` so clients revisit the service and redirects are not cached permanently.

The cache holds the destination and optional expiry, not a complete link record. Entries use a versioned key namespace and are limited to five seconds (or the remaining link lifetime, if shorter), avoiding a PostgreSQL state lookup on each cache hit and ignoring pre-upgrade entries. Deactivation invalidates Redis after the database transaction commits; if invalidation fails, cached state can be stale only until the five-second TTL expires.

### Abuse reports

`POST /abuse/reports` is public and passes through the public per-IP rate limiter. The service validates the alias and persists a pending report without changing link state. A bootstrap administrator can review reports and choose to disable, dismiss, or reactivate a link; those decisions resolve pending reports for that alias with the action and administrator key ID recorded. An owner can reactivate their own abuse-disabled link. Reporter IPs and contact details are not stored.

## Data model

```mermaid
erDiagram
    LINK_OWNERS ||--o{ SHORT_LINKS : owns
    LINK_OWNERS ||--o{ API_KEYS : authenticates
    SHORT_LINKS ||--o{ LINK_CLICKS : records
    LINK_OWNERS {
        varchar id PK
        varchar name
    }
    SHORT_LINKS {
        varchar alias PK
        varchar owner_id FK
        varchar original_url
        timestamptz created_at
        timestamptz expires_at
        boolean active
        boolean abuse_disabled
        bigint click_count
        timestamptz last_clicked_at
    }
    LINK_CLICKS {
        bigint id PK
        varchar alias FK
        timestamptz clicked_at
    }
    API_KEYS {
        varchar id PK
        varchar owner_id FK
        varchar key_hash
        varchar scopes
        boolean active
        timestamptz expires_at
        timestamptz last_used_at
    }
    LINK_OWNERS ||--o{ API_KEY_AUDIT_EVENTS : audits
    SHORT_LINKS ||--o{ ABUSE_REPORTS : receives
```

`short_links.alias` is the primary key. Deactivation is a soft state change, so aliases remain reserved. Link listing orders by creation time descending and alias ascending to stabilize pagination. Every link belongs to one owner; each API key is owner-scoped and stores only a hash. Persisted keys expire after 90 days, carry explicit scopes, and record last-used time; creation and revocation are audited. Existing keys receive a 90-day rotation window when the migration is applied. The environment bootstrap key remains externally managed.

Click events have a foreign key to their short link. A scheduled cleanup deletes event rows older than the configured retention period (90 days by default); lifetime aggregates otherwise remain. Explicit owner-scoped purge deletes a link's retained click rows and linked idempotency records, resets lifetime clicks and last-click time, and leaves the link/destination and alias reservation intact. Idempotency records expire after 24 hours.

Public abuse reports are persisted for moderation audit until manually removed. Reports remain pending until an administrator disables the link, dismisses the report, or reactivates an abuse-disabled link; successful owner reactivation also resolves pending reports. The report does not collect reporter IP or contact details.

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

Both use keys scoped by request kind and resolved client address; an enabled per-key quota uses a separate key identity bucket. By default, the socket remote address is used. Forwarded IPs are parsed only when the socket peer is in `RATE_LIMIT_TRUSTED_PROXIES`; the `X-Forwarded-For` chain is traversed from right to left through configured trusted proxies to find the first untrusted address. Invalid chains fall back to the socket peer. The algorithm is not included in bucket keys. Changing algorithms while state is live can produce a Redis `WRONGTYPE` error because one algorithm uses strings and the other sorted sets. Plan a controlled limiter-key cleanup or use a fresh Redis database when switching algorithms; do not flush a shared Redis database.

## Design choices and known consistency limits

- PostgreSQL remains the durable source of truth; Redis cache failures fall back to PostgreSQL.
- Rate limiting defaults to fail-closed and returns `503` when Redis cannot enforce a limit. Set `RATE_LIMIT_FAIL_OPEN=true` to continue during Redis outages.
- Request identity uses the socket remote address unless that peer is an explicitly trusted proxy; forwarded headers from any other peer are ignored.
- Individual click events are pruned on the configured daily schedule; lifetime click counts remain on each link. Click analytics collect no referrer, device, or visitor IP data; rate limiting uses short-lived client-IP buckets in Redis.
- The bootstrap key creates owners and can moderate abuse reports across owners. Owner keys are hashes returned only at issuance, expire after 90 days, and receive scoped permissions. Only key lifecycle metadata is listed; secrets are never returned again.
- Idempotency keys are owner-scoped and retained for 24 hours. Bulk creation is capped at 100 and runs in one transaction.
- Compose runs a PostgreSQL backup container that verifies each custom-format dump, tracks the last successful restore check, and becomes unhealthy if no verified backup completes within twice the configured interval plus one minute. It keeps daily backups for seven days by default and prunes older files.
- Database failures and Redis cache/rate-limit failures have counters with fixed operation labels. Redirect latency and 429 responses are observable from bounded Spring HTTP route/status metrics; no alias, key, URL, or client-IP value is used as a metric label.
- The local Compose stack binds its ports to loopback and uses explicit local-only credentials; it remains a development convenience, not a hardened public deployment.
