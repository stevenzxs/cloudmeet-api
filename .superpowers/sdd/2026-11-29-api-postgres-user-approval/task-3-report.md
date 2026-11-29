# Task 3 — Server-side login session, logout, CSRF and revocation

## Status

Implemented on `feat/api-postgres-user-approval`. Scope limited to Task 3 auth/session support; V1 migration is unchanged. Commit: pending final commit.

## Changes

- Added `POST /auth/login`, `POST /auth/logout`, `GET /auth/me`, and `GET /auth/csrf`.
- Login is accepted only for `APPROVED` users and uses the existing BCrypt hash verifier. Responses contain the public user profile; session IDs and password hashes are not returned or logged. Invalid credentials and non-approved states use the same 401 message.
- Session cookie is `CM_SESSION; Path=/mapi; HttpOnly; Secure; SameSite=Lax`, with configurable lifetime (default 12 hours). IDs are 256-bit secure-random base64url values; PostgreSQL stores only SHA-256 hash, user UUID, expiry, creation and revocation time in the existing V1 `user_session` table.
- Every session resolution checks the current user row and APPROVED status; disabled/missing users cause revocation and fail closed. Repository exposes `revokeAllForUser(UUID)` for the subsequent disable operation.
- Spring Security CSRF is enabled for unsafe methods. Bootstrap: same-origin `GET /mapi/auth/csrf`; response has `token`, `headerName: X-XSRF-TOKEN`, `cookieName: XSRF-TOKEN`. Browser should retain the non-HttpOnly `XSRF-TOKEN` cookie and send its value in `X-XSRF-TOKEN` on unsafe requests, including login/logout. CSRF cookie path `/mapi`; session cookie remains HttpOnly.
- Login throttling configurable with `AUTH_LOGIN_MAX_FAILURES` (default 10) and `AUTH_LOGIN_WINDOW_SECONDS` (default 300). It is explicitly process-local and resets on restart; deploy one application instance or use edge-level shared throttling until distributed persistence is added.
- Added unit tests for approved/non-approved login, rotation, throttling, expiry/revocation, cookie attributes and missing CSRF header behavior.
- Isolated PostgreSQL user records in `UserServiceTest` setup to make the existing static Testcontainers fixture repeatable.

## Verification

- `mvn -B "-Dtest=AuthControllerTest,SessionRevocationTest,AuthSecurityConfigurationTest,UserServiceTest" test` — **PASS**, 12 tests, 0 failures/errors/skips. PostgreSQL 16.6 Testcontainers started successfully; V1/V2 migrations executed.
- Earlier `mvn -B test` — **FAIL**, 136 tests: 1 failure and 53 errors. Existing SpringBoot integration tests configured with `jdbc:sqlite:...` fail because the active application datasource/Flyway configuration uses PostgreSQL driver (example cause: `Driver org.postgresql.Driver claims to not accept jdbcUrl, jdbc:sqlite:...`). These suites are outside Task 3; not marked as passed.
- TDD red check: targeted tests initially failed test compilation because session/auth types were missing. After implementation, targeted tests passed.

## Concerns / boundaries

- Login throttling is process-local, configurable but not restart-durable or cross-instance; infrastructure-level shared throttling is needed for multi-instance deployments.
- This task creates the server-side `SecurityContext` principal from a valid session and applies CSRF, but existing meeting controllers are not yet globally restricted to authenticated principals. Do not interpret Task 3 alone as complete meeting authorization; that belongs to later scoped work.
- HTTPS termination must be enforced in deployment because session cookie is always Secure.
- No production database or deployment was touched.
