# Unify Jitsi Host Identity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ensure every moderator JWT emitted through the authenticated host-token flow uses the canonical `host-v1-…` Jitsi identity.

**Architecture:** Keep endpoint and service authorization unchanged. Route the validated host-token request through the existing meeting-scoped host identity generator, retain its moderator claims, and remove the UUID-based Jitsi-token overloads. Keep business-account UUID participant issuance tests only if a distinct non-host Jitsi token flow still requires it; do not let that path mint moderator tokens.

**Tech Stack:** Java 17, Spring Boot, JUnit 5, Mockito, Maven.

**Spec:** `jitsi-meet-api/docs/superpowers/specs/2026-12-02-unify-jitsi-host-identity-design.md`

## Global Constraints
- Preserve login/approved-user, host-key, active-meeting, JWT signature, room binding, and expiration checks.
- Host JWT `context.user.id` must use the `host-v1-` prefix plus the 43-character URL-safe HMAC identity (51 characters total).
- Do not change guest/no-token joining, API auth policy, Prosody configuration, production state, or the separate JWT `sub` configuration.
- Business UUIDs remain application identities; do not use them as Jitsi moderator identities.

## Review Focus
- Wrong/missing host keys must continue to fail before token issuance — pin with existing `HostTokenAuthorizationTest` cases.
- Closed or expired meetings must continue to fail before token issuance — pin with existing authorization tests.
- Host identity must be stable for the same meeting key and change after key rotation — pin in `JitsiTokenServiceTest`.
- Host token for the validated endpoint must carry the canonical identity and moderator claims — add service/claim-level assertion.
- Non-host/Jitsi participant-token behavior must not accidentally grant moderator status — retain or adapt participant-token tests without preserving UUID moderator issuance.

---

### Task 1: Canonicalize host-token identity issuance

**Files:**
- Modify: `src/main/java/com/jitsimeet/api/service/JitsiTokenService.java`
- Modify: `src/main/java/com/jitsimeet/api/service/MeetingService.java:237-245`
- Test: `src/test/java/com/jitsimeet/api/service/JitsiTokenServiceTest.java`
- Test: `src/test/java/com/jitsimeet/api/service/HostTokenAuthorizationTest.java`
- Test: `src/test/java/com/jitsimeet/api/service/JitsiUserTokenAuthorizationTest.java`

**Interfaces:**
- Consume existing `hostIdentity(Meeting)` and `issueHostToken(Meeting, String)` canonical host issuance behavior.
- Produce one host-token issuance method whose host identity comes from the meeting host key; account UUID is not part of the Jitsi host-token identity.

- [ ] **Step 1: Add failing claim test for the authenticated service path**

Assert JWT payload from host-token issuance has `context.user.id` matching `host-v1-[A-Za-z0-9_-]{43}`, `moderator=true`, `affiliation=owner`, and the requested room. Assert identity differs from the authenticated account UUID.

- [ ] **Step 2: Run the focused test and confirm it fails**

Run: `mvn -Dtest=JitsiTokenServiceTest,HostTokenAuthorizationTest,JitsiUserTokenAuthorizationTest test`
Expected: the identity assertion fails because current host-token issuance embeds the account UUID.

- [ ] **Step 3: Change the validated host-token service path**

After the existing `requireUser`, authority-fence, host-key, and joinability checks, issue the moderator token using the meeting-scoped `hostIdentity(meeting)` path. Preserve the authenticated user's display name where appropriate without using the UUID as Jitsi identity.

- [ ] **Step 4: Remove UUID-based moderator issuance methods**

Delete `issueHostToken(Meeting, UserAccount)` and `issueHostToken(Meeting, UserAccount, HostCredentialEvidence)` once all usages are migrated. Keep UUID-based participant semantics only if a real non-host token call site exists; it must not be able to mark a user moderator.

- [ ] **Step 5: Update service authorization tests to assert the canonical issuer**

Update mocks/verifications in `HostTokenAuthorizationTest` to expect the canonical host issuance method. Keep all existing rejection cases and scheduled-early-join behavior.

- [ ] **Step 6: Update identity tests and run the focused suite**

Assert same room/key yields stable 51-character host identity, key rotation changes it, and no host issuance overload accepts a user UUID as the Jitsi identity.

Run: `mvn -Dtest=JitsiTokenServiceTest,HostTokenAuthorizationTest,JitsiUserTokenAuthorizationTest test`
Expected: PASS.

- [ ] **Step 7: Run full API test suite**

Run: `mvn test`
Expected: all tests pass.

- [ ] **Step 8: Review diff for scope and secrets**

Confirm only API token issuance and its tests changed; no environment values, credentials, deployment files, or production services were touched.
