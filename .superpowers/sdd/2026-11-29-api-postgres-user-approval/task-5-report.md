# Task 5 Report — Approved-user meeting access and user-bound Jitsi tokens

## Scope implemented

Commit `0e32b72` (`feat(api): enforce approved-user meeting access`) on branch `feat/api-postgres-user-approval`.

- Added Spring Security authentication requirement for `/open/desktop/meetings` and all descendants.
- Added `CurrentUser.requireApproved()` based on the authenticated session principal and approved status; applied it to meeting controller actions and logo upload/delete actions.
- Meeting list/history use the authenticated account ID. Meeting creation and scheduling use the authenticated account ID and English profile name instead of request-supplied identity fields.
- Authenticated Jitsi token issuance binds user ID/name to the account profile. Moderator and affiliation claims are derived from whether the account owns the meeting; non-owners receive participant/member claims.
- Added `MeetingRouteAuthorizationMatrixTest` and `JitsiUserTokenAuthorizationTest`.
- Added explicit Spring constructor autowiring to `AdminUserService` after context creation initially failed due to constructor selection.
- Internal lifecycle/host-role and other service-authenticated routes were not modified.

## Verification run

1. `mvn -B -DskipTests compile` — **passed**; 71 production source files compiled.
2. `mvn -B -Dtest=MeetingRouteAuthorizationMatrixTest test` — **failed during Spring application-context initialization**, before assertions ran. Initial context failure was `AdminUserService` constructor selection; after adding explicit autowiring, initialization then failed because the configured SQLite JDBC URL was rejected by `org.postgresql.Driver`; the attempted PostgreSQL connection to `localhost:5432` was refused.
3. `mvn -B "-Dtest=JitsiUserTokenAuthorizationTest,MeetingRouteAuthorizationMatrixTest" test` — **failed** for the same route-matrix context initialization issue. The token test passed (1 test, 0 failures/errors); route-matrix assertions did not run.
4. `mvn -B -Dtest=JitsiUserTokenAuthorizationTest test` — **passed** (1 test, 0 failures/errors).
5. `mvn -B test` — **failed**; Maven reported 150 tests, 1 failure, 54 errors, 0 skipped. Spring context initialization/database incompatibility generated the errors, with subsequent context-load threshold errors in related integration tests. This is not a green full-suite result.

## Concerns and verification limits

- Route-matrix authorization is **not verified**: its test context did not initialize, and its HTTP assertions never executed. It does not yet demonstrate the complete required matrix across anonymous, pending, rejected, disabled, approved USER, and ADMIN identities, or all enumerated route operations.
- The token-claims unit test verifies an authenticated non-owner gets the account ID/name and participant/member claims. It does not verify owner claims through the HTTP/session/database route or the full Prosody/Jitsi contract.
- `MeetingService` retains compatibility overloads that do not receive a `UserAccount`; controller entry points use the authenticated overloads, but direct service callers and legacy tests are not established as protected by this change.
- Full suite and existing host-transfer/recovery regression results remain unresolved due to the failed test contexts; rerun against the supported isolated PostgreSQL Testcontainers setup or an available PostgreSQL instance.
- The request DTO still contains a deprecated `creatorId` component for compatibility; identity is overridden from `CurrentUser` on the authenticated meeting creation paths.

## Review fix round 1 (2026-11-29)

### Changes

- Host-token issuance now carries a `HostCredentialEvidence` value created only after `MeetingService.hostToken` validates the supplied host key for the requested room. Jitsi moderator/owner affiliation is true for the authenticated meeting owner or for an account presenting that validated room credential; credential evidence for another room does not elevate the account. User ID and name remain account-derived; request display name does not set identity.
- Deprecated one-argument `createInstant`, `schedule`, and `hostToken` service entry points now fail closed. The user-accepting create/schedule/host-token methods require a non-null ID and `APPROVED` status. Updated affected test callers to supply approved account data.
- Replaced the database-backed route test with a no-database controller mapping check covering both meeting and banner/logo controllers and asserting every discovered mapping is under `/open/desktop/meetings`.
- Added service/token regression tests for owner/no credential, non-owner/no credential, non-owner/validated credential, different-room evidence, and caller identity overloads.

### Verification for this round

- `mvn -B "-Dtest=MeetingRouteAuthorizationMatrixTest,MeetingServiceIdentityTest,JitsiUserTokenAuthorizationTest,HostTokenAuthorizationTest" test` — **passed**, 19 tests, 0 failures, 0 errors, 0 skipped.
- `mvn -B -Dtest=JitsiUserTokenAuthorizationTest test` — **passed**, 4 tests, 0 failures/errors/skips.
- `mvn -B -DskipTests compile` — **passed**.
- `git diff --check` — **passed** (no whitespace errors).
- A broader command, `mvn -B "-Dtest=MeetingServiceIdentityTest,JitsiUserTokenAuthorizationTest,HostTokenAuthorizationTest,HostTransferAuthorizationTest,DurableHostTransferTest,CreatorRecoveryServiceTest,MeetingRouteAuthorizationMatrixTest" test`, **failed** with 11 application-context errors in DB-backed `CreatorRecoveryServiceTest` and `DurableHostTransferTest`; these tests cannot initialize in the current PostgreSQL/SQLite environment. The host token and pure unit cases in that run passed.
- The MVC route test attempt using `@WebMvcTest` also failed to initialize because MyBatis mapper beans had no `sqlSessionFactory`; it was replaced by the database-independent mapping test above.

### Residual concerns / limits

- Authorization HTTP behavior is **not verified by the passing route test**. It checks that current controller mappings are under the path protected by Spring Security, but does not execute HTTP requests against anonymous, pending, rejected, disabled, approved USER, or ADMIN principals. The attempted MVC test did not initialize. Creator spoof behavior is not exercised end-to-end; the meeting service owner/account derivation and route use are covered only by source-level wiring and unit tests.
- Host-token JWT tests decode payload text and assert claims; they do not parse via a JWT library or verify the signature. The validated-host-key route behavior is covered by `HostTokenAuthorizationTest` mocks and the role claim behavior by direct token-service tests, not a single integrated database-backed test.
- Host transfer/recovery DB regression tests remain unverified because the required application contexts fail to initialize. No full suite rerun was performed in this fix round.
- The fail-closed deprecated service overloads remain callable for binary/source compatibility but throw `IllegalStateException`; removing them entirely would require a broader source compatibility change.

## Review fix round 2 (2026-11-29)

### Changes

- Replaced the mapping-only route assertion with MockMvc HTTP requests through the production `CsrfConfiguration` `SecurityFilterChain` and production `SessionAuthenticationFilter`. The test context is a DB-independent MVC slice with mocked services and mocked session-to-profile lookups.
- Exercised all 15 public route operations from the brief: meeting list/history, create/schedule, cancel/delete-history, end, participant join, join-check, host-token, banner GET/POST, logo-auth, logo upload, and logo delete. Requests include CSRF cookie/header for mutating verbs.
- For each route, exercised anonymous access, `PENDING`, `REJECTED`, and `DISABLED` USER profiles, and approved USER and ADMIN profiles. Non-approved users are checked for business error code `40301`; anonymous requests are checked for Spring Security HTTP 403. Approved identity calls are checked not to receive the approved-user guard error, with separate host-key semantics allowed on logo-auth. Creator spoofing is exercised for meeting list and history and verifies service calls use the authenticated account ID, never the supplied spoof value.
- Retained the legacy host-token service entry-point fail-closed regression check.

### Root causes established

- The prior 404 was on authenticated `GET /open/desktop/meetings`: MockMvc's recorded handler was `ResourceHttpRequestHandler`, with `NoResourceFoundException` (`No static resource open/desktop/meetings`). The MVC test slice had not registered the controllers. Explicit controller imports fixed route registration.
- The earlier approved-user 403 was caused by CSRF rejecting POST/PUT/DELETE before the session filter/controller path. The test now supplies the configured `XSRF-TOKEN` cookie and matching `X-XSRF-TOKEN` header for mutations. The real session filter resolves `CM_SESSION` with `AuthService.current` and installs the `UserProfileResponse` principal consumed by `CurrentUser`.
- Non-approved profiles pass the authenticated-route security rule and are rejected by `CurrentUser`; `ApiExceptionHandler` returns that business rejection as HTTP 200 with code `40301`. Assertions therefore inspect the response code instead of expecting HTTP status 403.

### Verification for this round

- `mvn -B -Dtest=MeetingRouteAuthorizationMatrixTest test` — **passed**, 3 tests, 0 failures, 0 errors, 0 skipped (fresh run on 2026-11-29; actual MockMvc requests traversed the Spring Security chain).
- `mvn -B "-Dtest=MeetingRouteAuthorizationMatrixTest,MeetingServiceIdentityTest,JitsiUserTokenAuthorizationTest,HostTokenAuthorizationTest" test` — **passed**, fresh run, 21 tests, 0 failures, 0 errors, 0 skipped.
- `git diff --check` — **passed** after the report and test edits.

### Residual concerns / limits

- The slice verifies authenticated/approved gating and creator identity behavior over HTTP, but service methods are mocked. It does not establish database ownership checks, host-key success/failure behavior beyond allowing `logo-auth`'s independent 403 result, or full meeting lifecycle semantics.
- The internal lifecycle/service-secret endpoint is not loaded in this MVC slice and its independent secret policy is not newly verified by this round; production policy/code was not changed.
- No full `mvn -B test` or database-backed host-transfer/recovery suite was rerun or established green in this round. The earlier DB-context failures documented above remain unresolved.

## Review fix round 3 (2026-11-29)

### Changes

- Replaced approved-route “not error code 40301” checks with a route-specific expected success HTTP status and a required downstream service invocation for each of the 15 routes. Identity-bearing create/schedule/host-token calls additionally verify the `UserAccount` passed to the service carries the authenticated profile UUID.
- Retained anonymous (HTTP 403) and PENDING/REJECTED/DISABLED (HTTP 200 plus business code `40301`) checks for every route. Added an unknown-session/bad-principal case that requires HTTP 403 and verifies no meeting/logo service interaction.
- `logo-auth` approved success requires `isBannerWritable` to be called with a known-valid host key and return HTTP 200. A separate approved principal with invalid host key is verified to reach that check and receive precisely the route's empty HTTP 403 host-key denial. Logo upload/delete require exact HTTP 204 and verify downstream service calls with the valid key; unrelated errors cannot satisfy these checks.
- List/history spoof checks continue to require service calls with the authenticated UUID and no calls with the caller-supplied spoof ID.

### Verification for this round

- User-reported run of `mvn -B -Dtest=MeetingRouteAuthorizationMatrixTest test` — **passed**, 4 tests, 0 failures, 0 errors, 0 skipped (reported 2026-11-29).
- `mvn -B -Dtest=MeetingRouteAuthorizationMatrixTest test` — **BUILD SUCCESS**, 4 tests, 0 failures, 0 errors, 0 skipped.
- `mvn -B "-Dtest=MeetingRouteAuthorizationMatrixTest,MeetingServiceIdentityTest,JitsiUserTokenAuthorizationTest,HostTokenAuthorizationTest" test` — **BUILD SUCCESS**, 22 tests, 0 failures, 0 errors, 0 skipped.
- `git diff --check` — **passed** after the round-3 test and report edits.

### Remaining evidence limits

- HTTP tests use mocked meeting/logo services. They prove approved principals pass the controller's `CurrentUser` guard and reach the downstream service boundary, not actual DB ownership/host-key implementation or end-to-end lifecycle behavior.
- Full-suite and DB-backed host-transfer/recovery tests are not claimed green; the previously documented database/application-context failures remain unresolved. Internal service-secret routes are not loaded by this MVC slice and their policy was not changed or newly revalidated.
