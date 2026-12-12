# API security (INT-015, part 1)

Every API call needs `Authorization: Bearer <token>`. Anything not listed below is denied.

| Route | Who |
| --- | --- |
| `GET /actuator/health/**` | anyone (load balancer probes) |
| other `/actuator/**` | admin |
| `GET /api/v1/system` | any valid token |
| `POST /api/v1/accounts` | admin |
| `GET /api/v1/accounts/{id}/**` | viewer, operator or admin that reaches account `{id}` |
| other methods on `/api/v1/accounts/{id}/**` | operator or admin that reaches account `{id}` |
| `/api/v1/admin/**` | admin |

A missing, unknown or revoked token gets 401; a valid token without access gets 403.

## Principals and tokens

A principal is a person or service with one role (`VIEWER` < `OPERATOR` < `ADMIN`) and a set of
accounts. Admins reach every account. Tokens are 256-bit random values starting with `aot_`. Only
their SHA-256 is stored (`api_principals`, migration V6); the token is shown once, in the response
that issues it, and never logged.

- `POST /api/v1/admin/principals` with `{"name": "...", "role": "VIEWER", "accountIds": [1]}` issues one
- `GET /api/v1/admin/principals` lists them, without tokens
- `POST /api/v1/admin/principals/{id}/revoke` revokes one at once

## The first admin

1. Make a token on your own machine and keep it in your password manager:
   `python3 -c "import secrets; print('aot_' + secrets.token_urlsafe(32))"`
2. Hash it: `printf %s "$TOKEN" | sha256sum`
3. Give the app only the hash, as `SECURITY_BOOTSTRAP_ADMIN_TOKEN_SHA256`. On AWS, store
   `{"token_sha256": "<hash>"}` in a Secrets Manager secret you create yourself and set
   `api_bootstrap_secret_arn`; the task definition injects it.

At startup, when no active admin exists, the app creates `bootstrap-admin` from the hash. Use it to
issue named principals, then revoke it if you like. The app refuses to revoke the last active
admin, so issue a second admin first.

A revoked hash stays revoked: restarting with the same hash does not bring it back. If every admin
is ever lost, recover by making a fresh token as above, setting its new hash as
`SECURITY_BOOTSTRAP_ADMIN_TOKEN_SHA256` and restarting.

## Other protections

- Stateless: no sessions, no cookies, so CSRF does not apply. No password login exists.
- Responses carry `Content-Security-Policy: default-src 'none'` and Spring Security's default
  headers.
- Tests use a token that exists only in `application-test.yml` (as a hash) and `TestAuth`.

Still to come under INT-015: append-only evidence of decisions, approvals, broker requests and fills
with redaction; the Capstead governance adapter (or an explicit stub) with fail-closed tests; backup
and restore runbooks.
