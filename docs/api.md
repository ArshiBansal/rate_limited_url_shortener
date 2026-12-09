# API notes

This is the contract for the currently implemented REST API. It is an owner/developer reference for this personal project; it does not imply a public API support commitment.

## Authentication and request identity

All `/api/v1/**` endpoints require:

```http
Authorization: Bearer <API_KEY>
```

The `API_KEY` environment value is the bootstrap administrator credential for the default owner. It is managed outside the database and does not expire in the application. Persisted owner keys expire 90 days after creation and are stored only as SHA-256 hashes. The migration that adds expiry gives existing persisted keys a 90-day rotation window from migration time. Newly issued key tokens are returned once and never appear in list or audit responses.

Owner keys carry one or more scopes: `links:read` for link listing, metadata, and analytics; `links:write` for link creation, deactivation, purge, and abuse reactivation; and `keys:manage` for key creation, revocation, listing, and audit history. New keys default to `links:read` and `links:write`. Request `keys:manage` explicitly when issuing an owner key that must manage keys; a key cannot grant scopes its issuer does not hold. The bootstrap administrator can grant any scope. Create a replacement before revoking the old key. A persisted key's `lastUsedAt` is updated when its credentials successfully authenticate. Missing, invalid, revoked, or expired keys return `401 Unauthorized`; an authenticated key missing a required scope receives `403 Forbidden`.

Public redirects at `/{alias}` do not require a key. `POST /abuse/reports` is also public and uses the existing per-IP public-request rate limit. Health and Swagger/OpenAPI resources are unauthenticated.

The browser dashboard is served at `/`. It calls the same owner-scoped link endpoints below and keeps the entered API key in tab memory only. QR PNGs are generated locally in the browser from the API's short URL; no API key or destination URL is sent to an external QR service. The local encoder supports short URLs up to 271 UTF-8 bytes.

The rate-limit interceptor applies separate client-IP limits to management requests and public redirects before authentication. When `RATE_LIMIT_API_KEY_MAX_REQUESTS` is greater than zero, authenticated management requests also consume the key's own quota. `X-Request-Id` may be supplied using 1–128 ASCII letters, digits, dot, underscore, or hyphen; a safe value is echoed, otherwise a UUID is generated.

## Endpoint reference

| Method | Path | Success | Behavior |
|---|---|---:|---|
| `POST` | `/api/v1/links` | `201 Created` | Create generated or custom alias |
| `POST` | `/api/v1/links/bulk` | `201 Created` | Atomically create 1–100 links |
| `GET` | `/api/v1/links?page=0&size=20` | `200 OK` | List newest-first; includes inactive records |
| `GET` | `/api/v1/links/{alias}` | `200 OK` | Read active, unexpired metadata |
| `GET` | `/api/v1/links/{alias}/stats?from=2026-01-01&to=2026-01-31` | `200 OK` | Lifetime count, last-click time, and daily counts for the range |
| `GET` | `/api/v1/links/{alias}/stats.csv?from=2026-01-01&to=2026-01-31` | `200 OK` | Export daily counts as CSV |
| `DELETE` | `/api/v1/links/{alias}` | `204 No Content` | Soft-deactivate the link |
| `DELETE` | `/api/v1/links/{alias}/data` | `204 No Content` | Purge click history, linked idempotency records, and lifetime analytics |
| `POST` | `/api/v1/links/{alias}/reactivate` | `204 No Content` | Reactivate an abuse-disabled link owned by the caller |
| `POST` | `/api/v1/users` | `201 Created` | Bootstrap admin creates an owner and its initial key |
| `POST` | `/api/v1/keys` | `201 Created` | Create a key for the current owner |
| `DELETE` | `/api/v1/keys/{keyId}` | `204 No Content` | Revoke a key belonging to the current owner |
| `GET` | `/api/v1/keys` | `200 OK` | List key metadata, scopes, expiry, and last-used time |
| `GET` | `/api/v1/keys/audit` | `200 OK` | List key creation and revocation events |
| `POST` | `/abuse/reports` | `202 Accepted` | Submit a pending report for administrator review; link state is unchanged |
| `GET` | `/api/v1/admin/abuse-reports` | `200 OK` | Bootstrap administrator lists abuse reports |
| `POST` | `/api/v1/admin/abuse-reports/{reportId}/disable` | `204 No Content` | Administrator disables a reported link and resolves pending reports |
| `POST` | `/api/v1/admin/abuse-reports/{reportId}/dismiss` | `204 No Content` | Administrator dismisses a report and restores a link disabled for abuse |
| `POST` | `/api/v1/admin/abuse-reports/{reportId}/reactivate` | `204 No Content` | Bootstrap administrator reactivates a reported link |
| `GET` | `/{alias}` | `302 Found` | Temporary public redirect; records a click |

Page numbering starts at zero. `size` must be between 1 and 100. Listing sorts by `createdAt` descending and `alias` ascending to make page boundaries deterministic. Listing does not filter inactive or expired records; `active` is included in each link response. Metadata, stats, and redirect resolution return not-found for inactive or expired links. A deactivated alias remains reserved and cannot be reused.

## Create-link request

```http
POST /api/v1/links
Authorization: Bearer <API_KEY>
Content-Type: application/json
```

```json
{
  "originalUrl": "https://example.com/a/long/path",
  "customAlias": "launch-2026",
  "expiresAt": "2027-01-01T00:00:00Z"
}
```

| Field | Required | Rules |
|---|---:|---|
| `originalUrl` | Yes | At most 2048 characters; absolute HTTP/HTTPS URL, host required, user-info rejected |
| `customAlias` | No | 3–32 letters, digits, `_`, or `-`; must be unique |
| `expiresAt` | No | ISO-8601 instant later than the current time |

Send an `Idempotency-Key` request header (1–128 safe ASCII characters) to make retries safe for 24 hours. Reusing the key with the same request returns the original link; reusing it with a different payload returns `409 Conflict`. Idempotency records are isolated by owner and pruned after 24 hours. Explicit link-data purge also removes idempotency rows associated with that link.

Bulk requests use `{"links":[{"originalUrl":"https://example.com/a"},{"originalUrl":"https://example.com/b"}]}`. The whole batch succeeds or rolls back together and is limited to 100 items.

Create an owner with the bootstrap credential:

```bash
curl -X POST http://localhost:8080/api/v1/users \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"name":"team-a"}'
```

Save the returned `apiKey` immediately. New keys default to link read/write only. For example, issue a key-management credential with `POST /api/v1/keys` and `{"name":"rotation","scopes":["links:read","links:write","keys:manage"]}`; the issuing key must itself have every requested scope. The response includes `expiresAt` and `scopes`. `GET /api/v1/keys` shows key ID, name, status, scopes, creation/expiry/last-used timestamps, and revocation timestamp, never the secret. `GET /api/v1/keys/audit` exposes creation and revocation records. A key cannot revoke itself, so issue a replacement before revoking the current key.

If `customAlias` is omitted or blank, the service generates a seven-character Base62 alias. The response includes `alias`, `originalUrl`, `shortUrl`, `createdAt`, `expiresAt` when present, `active`, `clickCount`, and `lastClickedAt` when present.

## Reading and redirecting

```bash
curl -H "Authorization: Bearer $API_KEY" \
  "http://localhost:8080/api/v1/links?page=0&size=20"

curl -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026

curl -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026/stats

curl -i http://localhost:8080/launch-2026
```

A successful redirect uses `302 Found`, places the destination in `Location`, and returns `Cache-Control: no-store`. The temporary status prevents clients and intermediary caches from treating the destination as permanent; `no-store` ensures repeated visits reach the service so clicks, expiry, and deactivation are honored. Clients that automatically follow redirects may hide the initial response; use `curl -i` to inspect it.

The stats response contains `alias`, lifetime `totalClicks`, optional `lastClickedAt`, the selected `from`/`to` dates, and `clicksByDay`. Missing `to` defaults to today in UTC; missing `from` defaults to 29 days before `to`. Ranges are UTC dates and are limited to 366 days. The CSV endpoint returns only the selected daily counts. Click events are deleted after 90 days by default; the lifetime aggregate remains until explicit purge, which deletes all retained click events and associated idempotency rows and resets the aggregate and last-clicked timestamp. Click analytics do not collect referrer, device, or visitor IP data; client IPs are used transiently for rate-limit buckets in Redis.

## Deactivation

```bash
curl -i -X DELETE \
  -H "Authorization: Bearer $API_KEY" \
  http://localhost:8080/api/v1/links/launch-2026
```

The operation sets `active=false`; it does not physically delete the row or its click history. It returns `204` on success and `404` for a missing, inactive, or expired link.

`DELETE /api/v1/links/{alias}/data` is a separate, irreversible analytics purge. It preserves the link row, destination, and reserved alias, but deletes its click-event history and idempotency records and resets `clickCount` and `lastClickedAt`. It does not remove abuse-report audit records. Routine deactivation does not purge data.

## Abuse reports

Report a malicious destination without authentication:

```bash
curl -X POST http://localhost:8080/abuse/reports \
  -H "Content-Type: application/json" \
  -d '{"alias":"launch-2026","reason":"The destination is a phishing page"}'
```

The report is stored as `PENDING`; submitting it does not change the link's active state. The service does not store a reporter IP address or contact details. Report reasons are retained for audit until manually removed, so include only the information needed to identify the abuse. Reports are subject to the configured per-IP public request limit. The bootstrap administrator can review the paginated report list at `GET /api/v1/admin/abuse-reports`, disable a reported link with `POST /api/v1/admin/abuse-reports/{reportId}/disable`, dismiss with `POST /api/v1/admin/abuse-reports/{reportId}/dismiss`, or reactivate an abuse-disabled link with `POST /api/v1/admin/abuse-reports/{reportId}/reactivate`. Each decision resolves pending reports for that alias and records the resolution and administrator key ID. Dismissal restores a link only when it was disabled for abuse; an owner with `links:write` can reactivate their own abuse-disabled link using `POST /api/v1/links/{alias}/reactivate`. Reactivation is available only for abuse-disabled links and does not override link expiry.

## Errors and rate-limit headers

| Status | Meaning |
|---:|---|
| `400` | Invalid URL, alias syntax, expiration, JSON validation, or page parameters |
| `401` | Missing or invalid API key |
| `403` | Owner-scoped key attempted a bootstrap-administrator action or lacks the endpoint's required scope |
| `404` | Alias missing, inactive, or expired |
| `409` | Alias is already reserved |
| `429` | Request limit exceeded |
| `503` | PostgreSQL operation unavailable, or Redis limiter unavailable while fail-closed mode is configured |

Handled API errors use Spring `ProblemDetail`; authentication, rate-limit, and fail-closed responses use small JSON problem responses written by their interceptors.

| Header | Meaning |
|---|---|
| `X-RateLimit-Limit` | Configured request limit |
| `X-RateLimit-Remaining` | Requests left in the current window; `0` when exhausted |
| `X-RateLimit-Reset` | Approximate window reset time as Unix epoch seconds |
| `Retry-After` | Seconds to wait after a `429` |
| `X-Request-Id` | Request correlation ID echoed or generated by the service |

`RATE_LIMIT_MANAGEMENT_MAX_REQUESTS` (default 100) and `RATE_LIMIT_REDIRECT_MAX_REQUESTS` (default 1000) are separate per-IP limits over `RATE_LIMIT_WINDOW_SECONDS`. `RATE_LIMIT_API_KEY_MAX_REQUESTS` (default 0, disabled) adds a separate per-key management quota. The legacy `RATE_LIMIT_MAX_REQUESTS` is used as the management default when the new setting is absent. Limits use the socket remote address by default. Forwarded IPs are considered only when the socket peer matches an IP/CIDR in `RATE_LIMIT_TRUSTED_PROXIES`; configure only proxies that sanitize or append `X-Forwarded-For`. Fixed-window is the default; `RATE_LIMIT_ALGORITHM=sliding-window` selects the Redis sorted-set implementation. See [architecture notes](architecture.md#rate-limit-algorithm-details) before changing algorithms with existing Redis state.
