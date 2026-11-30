# Production Configuration Validation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reject unsafe production authentication/token configuration at startup and document the PostgreSQL runtime contract.

**Architecture:** Add a production-profile startup validator for Jitsi token properties, and tighten first-admin bootstrap credential checks when no administrator exists. Preserve local/test defaults. Update README to describe PostgreSQL and protected bootstrap environment variables.

**Tech Stack:** Java 17, Spring Boot 3.5, JUnit 5, Maven, Markdown.

**Spec:** `docs/superpowers/specs/2026-11-30-production-config-validation-design.md`

## Global Constraints

- Do not connect to QA or production, read secret values, modify databases, or edit deployment files.
- Do not commit, merge, push, or deploy.
- Preserve all pre-existing uncommitted work.
- SQLite legacy business data is not migrated.
- Production rejects blank PostgreSQL credentials, role-check and token settings, plus the known `change-me` app-secret placeholder; local/test defaults remain unchanged.

## Review Focus

- Production profile detection must cover both `prod` and `production`; test both profile aliases.
- Whitespace-only and placeholder secrets must fail startup; test both values.
- Valid production settings must pass; test a complete valid property set.
- Bootstrap enabled with no admin and invalid credentials must fail before account creation; test missing and short credentials.
- Existing admin must make bootstrap a no-op without inspecting credentials; retain the existing regression test.

---

### Task 1: Fail-closed startup configuration and documentation

**Files:**
- Create: `src/main/java/com/jitsimeet/api/config/ProductionConfigurationValidator.java`
- Modify: `src/main/java/com/jitsimeet/api/admin/AdminUserService.java`
- Modify: `src/test/java/com/jitsimeet/api/admin/InitialAdminBootstrapTest.java`
- Create: `src/test/java/com/jitsimeet/api/config/ProductionConfigurationValidatorTest.java`
- Modify: `README.md`

**Interfaces:**
- Validator consumes `JitsiTokenProperties` and Spring `Environment`; it is active only under `prod` or `production` profiles.
- `AdminUserService.initializeBootstrap(...)` continues to no-op if an admin already exists; otherwise enabled bootstrap rejects blank/invalid account, English/Chinese names, or password outside existing validation rules before creating a user.

- [ ] **Step 1: Add failing validator tests** for both profile aliases, missing PostgreSQL URL/username/password, role-check secret, blank/`change-me` token secret, missing app ID/domain or non-positive TTL, and valid configuration.
- [ ] **Step 2: Run `mvn -B "-Dtest=ProductionConfigurationValidatorTest" test`** and confirm the new tests fail because the validator is absent.
- [ ] **Step 3: Implement a production-only startup validator** that throws `IllegalStateException` for blank PostgreSQL URL/username/password, role-check secret, app ID/secret/domain, `change-me` secret (case-insensitive after trimming), or TTL <= 0; leave non-production behavior unchanged.
- [ ] **Step 4: Run the focused validator tests** and confirm all cases pass.
- [ ] **Step 5: Add failing bootstrap tests** for enabled bootstrap with missing account/password and with invalid account/name; keep the existing-admin no-op test.
- [ ] **Step 6: Run `mvn -B "-Dtest=InitialAdminBootstrapTest" test`** and confirm invalid credentials currently do not fail as required.
- [ ] **Step 7: Validate bootstrap inputs before `createInitialAdmin`** using the same account, trimmed name, and UTF-8 password-byte constraints as user creation; avoid creating any account on invalid input.
- [ ] **Step 8: Run `mvn -B "-Dtest=InitialAdminBootstrapTest,ProductionConfigurationValidatorTest" test`** and confirm all tests pass.
- [ ] **Step 9: Update README** to explain PostgreSQL JDBC environment variables, production profile requirements, first-admin bootstrap enablement/secret sourcing, and local test usage; remove stale SQLite default and `change-me` runtime instructions.
- [ ] **Step 10: Run full API tests and whitespace validation** with `mvn -B test` and `git diff --check`; confirm no external environment was contacted and no files outside the API repo were changed.
