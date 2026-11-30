# PostgreSQL-Only Storage Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make PostgreSQL the only API persistence backend, including lifecycle observations, and remove the executable SQLite runtime, test, and historical-import paths.

**Architecture:** Flyway exclusively owns all production schema, including lifecycle event/instance tables. `LifecycleStore` uses PostgreSQL transactions, row/advisory locking, and unique constraints to preserve idempotency and conflict behavior. Spring integration tests use isolated Testcontainers PostgreSQL; pure protocol tests remain database-free. SQLite business data is neither read, modified, imported, nor deleted.

**Tech Stack:** Java 17, Spring Boot 3.5, JDBC, Flyway, PostgreSQL 16.6 Testcontainers, JUnit 5, Maven.

**Spec:** `docs/superpowers/specs/2026-11-29-api-postgres-user-approval-design.md`

## Global Constraints

- PostgreSQL is the sole API runtime database.
- Lifecycle event persistence uses the same PostgreSQL datasource and Flyway-managed schema.
- Test data is isolated from developer, QA, and production data.
- SQLite legacy business data is not migrated or modified.
- Do not modify deployment files; connect to QA/production; commit, merge, push, or deploy.
- Preserve existing unrelated uncommitted changes.

## Review Focus

- Concurrent same-sequence/different-event and same-event/different-payload requests must yield one accepted event and deterministic conflict responses without partial writes; test in Task 1.
- Same event idempotently replayed after API restart remains `duplicate`; test persisted state across store instances in Task 1.
- Concurrent first events for one lifecycle instance cannot change its bound identity or regress sequence; test in Task 1.
- Enabling lifecycle against an empty migrated PostgreSQL database must start successfully; test in Task 2.
- No packaged runtime dependency, default test, Maven profile, or maintained script may select SQLite; assert dependency/profile and source inventory in Task 3.

---

## File Map

### API runtime/schema
- `src/main/resources/db/migration/V4__lifecycle_postgresql_schema.sql`: lifecycle tables and uniqueness constraints.
- `src/main/java/com/jitsimeet/api/lifecycle/LifecycleStore.java`: PostgreSQL-only event persistence; no DDL or SQLite commands.
- `src/main/resources/application.yml`: remove SQLite/type-handler references; preserve PostgreSQL datasource.
- `pom.xml`: remove SQLite JDBC and SQLite-only profiles/tags configuration.

### Tests
- `src/test/java/com/jitsimeet/api/lifecycle/LifecyclePostgresIntegrationTest.java`: lifecycle HTTP route and durable state on PostgreSQL Testcontainers.
- `src/test/java/com/jitsimeet/api/lifecycle/LifecycleReceiverTest.java`: pure protocol tests; remove database-specific cases or move persistence cases into PostgreSQL integration coverage.
- `src/test/java/com/jitsimeet/api/lifecycle/LifecycleConfigurationTest.java`, `LifecycleOutboxBridgeTest.java`, `LifecyclePythonVectorTest.java`: remove SQLite datasource setup and retain only database-independent contracts or PostgreSQL-backed coverage.
- `src/test/java/com/jitsimeet/api/service/BannerLogoServiceTest.java`: replace SQLite datasource and lock-specific assertions with PostgreSQL transaction behavior tests.
- `src/test/java/com/jitsimeet/api/lifecycle/LifecycleEnabledApplicationTest.java`: use shared `PostgresIntegrationTestSupport`, remove SQLite tag/URL.
- Existing Testcontainers Spring integration tests: keep on shared PostgreSQL support and remove any stale database-specific overrides.
- `src/test/java/com/jitsimeet/api/config/StorageBackendContractTest.java`: assert no SQLite driver/profile/runtime URL or executable SQLite storage code remains in active build/runtime sources.

### Remove obsolete executable paths
- Delete `scripts/sqlite-postgres-migration/` because migration/import is explicitly out of scope and must not remain an executable supported path.
- Delete `src/main/resources/db/schema-sqlite.sql` if no runtime code references it after verification.
- Delete empty `DatabaseMigrator.java` only if it is not referenced; Flyway remains the schema owner.
- Do not delete local SQLite database files, user data, or canceled historical design/plan records.

### Documentation
- `README.md`: document PostgreSQL-only local runtime and `mvn -B test`.
- Historical canceled SQLite import plan remains labeled canceled; add a clear pointer that no importer is shipped if needed.

---

## Tasks

### Task 1: PostgreSQL lifecycle schema and persistence

**Files:**
- Modify: `src/main/resources/db/migration/V4__lifecycle_postgresql_schema.sql`
- Modify: `src/main/java/com/jitsimeet/api/lifecycle/LifecycleStore.java`
- Create: `src/test/java/com/jitsimeet/api/lifecycle/LifecyclePostgresIntegrationTest.java`
- Modify: `src/test/java/com/jitsimeet/api/lifecycle/LifecycleReceiverTest.java`

**Interfaces:**
- Consumes: `PostgresIntegrationTestSupport.POSTGRES` datasource properties.
- Produces: `LifecycleStore(DataSource)` and `accept(LifecycleProtocol.Observation): String` backed only by PostgreSQL; results remain `accepted` or `duplicate`, conflicts remain HTTP 409, database failures remain HTTP 503.

- [x] Add PostgreSQL integration tests for accepted event persistence, exact replay as `duplicate`, same id/different payload conflict, duplicate sequence conflict, identity immutability, monotonically increasing instance sequence, and transaction rollback on conflict.
- [x] Add concurrent PostgreSQL tests for same-sequence events and simultaneous events against a new instance; assert no partial event/instance state and exactly one winner where requests conflict.
- [x] Run `mvn -B -Dtest=LifecyclePostgresIntegrationTest test`; initially failed because V4 did not yet exist, then passed after migration/store changes.
- [x] Add Flyway V4 for `lifecycle_event` and `lifecycle_instance`, primary key `(source, epoch, event_id)`, unique `(source, epoch, instance, sequence)`, primary key `(source, epoch, instance)`, and required non-null columns.
- [x] Rewrite store to use a JDBC transaction; acquire a transaction-scoped PostgreSQL advisory lock keyed by `(source, epoch, instance)` before reading sequence/identity, check replay semantics, insert event, and upsert instance in the same transaction. Unique constraints arbitrate races; conflicts map to 409 and SQL failures to 503.
- [x] Focused lifecycle PostgreSQL suite passed: 22 tests across `LifecyclePostgresIntegrationTest`, `LifecycleReceiverTest`, and `LifecycleEnabledApplicationTest`.

### Task 2: Convert remaining Spring integration coverage to PostgreSQL

**Files:**
- Modify: `src/test/java/com/jitsimeet/api/lifecycle/LifecycleEnabledApplicationTest.java`
- Modify: `src/test/java/com/jitsimeet/api/lifecycle/LifecycleConfigurationTest.java`
- Modify: `src/test/java/com/jitsimeet/api/lifecycle/LifecycleOutboxBridgeTest.java`
- Modify: `src/test/java/com/jitsimeet/api/lifecycle/LifecyclePythonVectorTest.java`
- Modify: `src/test/java/com/jitsimeet/api/service/BannerLogoServiceTest.java`
- Modify: `src/test/java/com/jitsimeet/api/config/PostgresSchemaIntegrationTest.java`

**Interfaces:**
- Consumes: PostgreSQL lifecycle schema/store from Task 1 and shared Testcontainers support.
- Produces: all Spring application-context and persistence integration tests run against disposable PostgreSQL; retained protocol/vector tests have no SQL backend dependency.

- [x] Add PostgreSQL integration assertions for lifecycle-enabled Spring boot, HMAC-authenticated event acceptance, lifecycle table presence, and meeting table isolation.
- [x] Replace SQLite writer-lock tests in banner/logo coverage with PostgreSQL transaction/rollback and concurrent row-lock behavior assertions.
- [x] Remove `jdbc:sqlite`, SQLite PRAGMA/catalog queries, and SQLite-specific test tags from application integration tests; lifecycle protocol/vector persistence now uses isolated PostgreSQL fixtures.
- [x] Focused lifecycle, banner, recovery, and host-transfer tests passed after fixing Postgres row-lock assertions and test filesystem paths.

### Task 3: Delete SQLite implementation and migration paths

**Files:**
- Modify: `pom.xml`
- Modify: `src/main/resources/application.yml`
- Modify: `src/test/java/com/jitsimeet/api/config/StorageBackendContractTest.java`
- Delete: `scripts/sqlite-postgres-migration/`
- Delete: `src/main/resources/db/schema-sqlite.sql`
- Delete: any remaining SQLite-only production classes/resources after reference search.

**Interfaces:**
- Consumes: all active runtime and tests migrated to PostgreSQL in Tasks 1-2.
- Produces: standard Maven build has no SQLite JDBC dependency, SQLite-specific profiles, datasource URL, schema, runtime source, or importer.

- [x] Removed `org.xerial:sqlite-jdbc`, `sqlite-import`, `sqlite-tests`, SQLite-specific test tags, unused `DatabaseMigrator`, and the SQLite schema resource; retained only the optional `lifecycle-cross-language` profile, which is unrelated to storage selection and intentionally enables an external cfg-based bridge test.
- [x] Deleted the canceled SQLite importer/exporter scripts. Preserved local SQLite files and historical canceled plan/spec records.
- [x] Updated README to state PostgreSQL is the only supported API runtime and no SQLite import/migration tool is shipped.
- [x] `mvn -B dependency:tree` passed and contains no SQLite artifact; `src/` search for SQLite JDBC/catalog/PRAGMA references is empty.
- [x] Added `StorageBackendContractTest`; verified RED against its own SQLite scan string, excluded itself from the application inventory, then verified GREEN.

### Task 4: Full verification and final scope review

**Files:**
- No new runtime changes planned.

- [x] `mvn -B test`: 171 tests, 0 failures/errors, 1 skipped platform-specific POSIX file permission test. PostgreSQL Testcontainers executed.
- [x] `mvn -B dependency:tree`: passed; no SQLite JDBC artifact.
- [x] Search active `src/`, build, config, and maintained scripts for SQLite JDBC/runtime SQL/schema/import references: no active executable path found. Historical canceled plans/specs retain references as decision records.
- [x] `git diff --check` passed; existing uncommitted API/Web changes remain uncommitted.
- [x] Web `npm run verify`: 245 tests passed, build succeeded, WebView syntax check passed.
- [x] Joint browser/Prosody/JVB media acceptance not run; no external environment accessed.
- [x] Optional `mvn -Plifecycle-cross-language -Dtest=LifecycleOutboxBridgeTest test` intentionally skipped per user decision: no duplicate independent outbox model will be maintained in `jitsi-meet-test`; the cfg repository/driver is absent, so this optional contract is out of scope and is not a completion gate.

## Acceptance

- API runtime persistence, including lifecycle events, is PostgreSQL-only and Flyway-managed.
- API and Web verification pass; PostgreSQL tests have actual execution evidence.
- No SQLite runtime/test profile or migration importer remains in maintained executable paths.
- No historical SQLite data is migrated, modified, or deleted; no deployment environment is accessed.

## Final Review

- Fresh read-only review found one potential test-isolation issue: multiple integration test classes share the inherited static Testcontainers database and perform broad cleanup (`PostgresIntegrationTestSupport.java`, `AdminUserMapperIntegrationTest.java`, `LifecyclePostgresIntegrationTest.java`).
- Ruling: defer as a minor risk for now — current Surefire configuration does not enable parallel execution, and the normal `mvn test` run passed. If parallel test execution is enabled later, isolate schemas/databases or serialize these classes before relying on the shared fixture; cost if wrong is flaky or masked integration tests under parallel execution.
- Ruling: do not add a standalone Outbox model under `jitsi-meet-test` — user does not want to maintain a duplicate model, and it would not cover the absent cfg production queue; cost if wrong is that the optional Python-to-Spring fault contract remains unverified until an authoritative Outbox implementation is available.
- Ruling: close the optional Outbox bridge item as intentionally skipped — user explicitly chose not to maintain a duplicate model, and the test is profile-gated; cost if wrong is loss of that extra cross-language regression check, not a failure of default API acceptance.
- No other actionable issues reported. No code changes were made during final review.
