# API PostgreSQL Test Suite Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Run API Spring integration tests against isolated PostgreSQL Testcontainers and add regression coverage for PostgreSQL auth/admin SQL.

**Architecture:** Replace stale SQLite datasource overrides in SpringBootTest application integration tests with isolated PostgreSQL Testcontainers. Keep standalone SQLite lifecycle utility tests and tests whose assertions explicitly target SQLite locking/catalog behavior isolated from the production datasource; migrate application-context tests only where their exercised behavior is portable or can be asserted on PostgreSQL.

**Tech Stack:** Java 17, Spring Boot 3.5, JUnit 5, Testcontainers PostgreSQL 16.6, Flyway.

**Spec:** `docs/superpowers/specs/2026-11-29-api-postgres-user-approval-design.md`

## Global Constraints

- PostgreSQL is the API database.
- Test data must be isolated from developer and production data.
- Docker-unavailable test behavior must follow the existing `@Testcontainers(disabledWithoutDocker = true)` convention.
- Do not commit, merge, deploy, or alter production configuration.

## Review Focus

- Docker unavailable: PostgreSQL integration tests follow existing skip behavior.
- Empty/null status and search filters: PostgreSQL must infer parameter types and return correct rows/counts.
- Session create/find/revoke timestamps: PostgreSQL JDBC must persist and compare instants correctly.
- Spring application contexts: Flyway and MyBatis must initialize against PostgreSQL without SQLite driver coupling.
- Existing standalone SQLite lifecycle utility tests must remain independent of the application datasource.

---

### Task 1: PostgreSQL integration test support

**Files:**
- Create or modify: `src/test/java/com/jitsimeet/api/config/PostgresIntegrationTestSupport.java`
- Test: `src/test/java/com/jitsimeet/api/config/PostgresSchemaIntegrationTest.java`

**Interfaces:**
- Produces: shared static Testcontainers PostgreSQL instance and a `@DynamicPropertySource` method that supplies datasource URL, username, and password.

- [ ] Create shared PostgreSQL test support following existing Testcontainers patterns, with datasource URL/username/password dynamic properties.
- [ ] Run the existing schema integration test to confirm Docker/Testcontainers is available and migrations reach schema version 3.

### Task 2: Migrate application-context integration tests (blocked by legacy backend coupling)

**Files:**
- Modify: `src/test/java/com/jitsimeet/api/service/CreatorRecoveryServiceTest.java`
- Modify: `src/test/java/com/jitsimeet/api/service/CreatorHostReclaimTest.java`
- Modify: `src/test/java/com/jitsimeet/api/service/DurableHostTransferTest.java`
- Modify: `src/test/java/com/jitsimeet/api/service/HostTransferRecoveryTest.java`
- Modify: `src/test/java/com/jitsimeet/api/lifecycle/LifecycleEnabledApplicationTest.java`

**Interfaces:**
- Consumes: Task 1 PostgreSQL test support.

- [x] Replace SQLite datasource override in `LifecycleApplicationTest` with shared PostgreSQL support and assert lifecycle table absence using PostgreSQL catalog.
- [x] Keep `BannerLogoServiceTest` and host transfer/recovery tests on their SQLite-specific test design rather than silently interpreting their lock/trigger/catalog assertions as PostgreSQL tests.
- [x] Confirm the independent lifecycle utility tests pass with `mvn -Psqlite-tests`.
- [ ] Migrate or replace the remaining legacy SQLite-backed Spring application-context integration tests (`BannerLogoServiceTest`, `CreatorRecoveryServiceTest`, `CreatorHostReclaimTest`, `DurableHostTransferTest`, `HostTransferRecoveryTest`, `LifecycleEnabledApplicationTest`) with PostgreSQL behavior tests. Their existing SQLite-specific writer-lock and trigger assertions require deliberate redesign, not just a URL replacement.
- Ruling: Keep the enabled lifecycle integration test and recovery/fence integration tests unmodified for now — production `LifecycleStore` explicitly executes SQLite catalog/PRAGMA/transaction SQL, and changing it to PostgreSQL or splitting lifecycle storage would be an architecture change outside this test-configuration repair; cost if wrong: enabled lifecycle remains unverified against the PostgreSQL-backed application and the suite remains red.

### Task 3: PostgreSQL auth/admin SQL regressions

**Files:**
- Create: `src/test/java/com/jitsimeet/api/auth/PostgresSessionRepositoryIntegrationTest.java`
- Create: `src/test/java/com/jitsimeet/api/auth/AdminUserMapperIntegrationTest.java`
- Modify: `src/main/java/com/jitsimeet/api/auth/PostgresSessionRepository.java`
- Modify: `src/main/java/com/jitsimeet/api/auth/AdminUserMapper.java`

**Interfaces:**
- Consumes: Task 1 PostgreSQL test support and Flyway schema.
- Verifies session create/find/revoke and admin list/count with null and populated filters.

- [ ] Write failing PostgreSQL tests for session timestamp persistence/comparison and nullable admin filters.
- [ ] Run these tests and confirm they reproduce parameter binding/type inference defects.
- [ ] Implement minimal SQL/JDBC type fixes if required.
- [ ] Run the focused tests and confirm all pass.

### Task 4: Full API verification (blocked)

**Files:**
- No planned production changes beyond Task 3.

- [x] Run `mvn test` with Docker available.
- [x] Record remaining failure classes: 162 tests, 1 failure and 52 errors. A primary group is legacy `@SpringBootTest` cases overriding `spring.datasource.url` to SQLite although application boot loads the PostgreSQL-only Flyway schema/driver; separate SQLite utility tests pass when the `sqlite-tests` profile supplies the SQLite driver. `LifecycleEnabledApplicationTest` additionally reveals the production lifecycle store is coupled to SQLite SQL, so PostgreSQL conversion requires an explicit architecture decision.
- [ ] Run `git diff --check` and review final changed-file scope.
