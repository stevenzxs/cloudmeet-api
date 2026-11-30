# SQLite PostgreSQL SQL Migration Implementation Plan

> **状态：不再执行（已取消）。** 用户已决定不迁移 SQLite 旧业务数据，当前 PostgreSQL/QA 业务数据从空数据开始。本文件仅作为此前方案与一次性 fixture 演练的历史记录；不得将脚本生成的 SQL 应用于 QA 或正式数据库。未来如重新提出迁移需求，须重新确认目标、范围和授权。

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrate rows from the existing SQLite `meeting` table into the already-created PostgreSQL schema, leaving the other six PostgreSQL business tables empty.

**Architecture:** A small PowerShell wrapper invokes SQLite CLI to export reviewable PostgreSQL SQL. SQL checks the approved admin and emptiness of all seven target tables, imports only `meeting` transactionally, and validates its row count. Existing Flyway migrations remain responsible for creating the other tables.

**Tech Stack:** PowerShell, SQLite CLI, PostgreSQL `psql`, existing Flyway schema, disposable PostgreSQL container.

**Spec:** `docs/superpowers/specs/2026-11-30-sqlite-postgres-sql-migration-design.md`

## Global Constraints

- SQLite source is read-only; pause writes before export.
- Export only `meeting`; do not create tables or write to the other six PostgreSQL business tables.
- Require an explicitly selected empty disposable PostgreSQL target and exactly one specified approved admin.
- Set migrated `creator_id` to that admin UUID and `ownership_source` to `LEGACY_MIGRATION`.
- Reject invalid UUIDs, timestamps without timezone, invalid booleans, and schema mismatch.
- Import in one transaction; do not connect to production, switch databases, deploy, publish, or commit.

## Review Focus

- SQL literal escaping with backslash/apostrophe and Unicode: verify via PostgreSQL read-back.
- Multi-row export and source/target row count: fixture has multiple rows in two tables and must compare counts exactly.
- Timestamp parsing, UUID shape and null timestamps: malformed fixture must be rejected before SQL generation.
- Existing data and missing/unapproved admin: SQL must reject and leave target unchanged.
- Mid-import failure: assert all meeting writes roll back.

---

### Task 1: Meeting-only exporter and isolated rehearsal

**Files:**
- Create: `scripts/sqlite-postgres-migration/export-sqlite.ps1`
- Create: `scripts/sqlite-postgres-migration/fixture-source.sql` (only `meeting` source table)
- Use: `src/main/resources/db/migration/V*.sql` to create the disposable PostgreSQL target from the actual Flyway schema
- Create: `scripts/sqlite-postgres-migration/fixture-migration.sql` (one meeting row; no DDL)
- Create: `scripts/sqlite-postgres-migration/verify-fixture.ps1`
- Create: `scripts/sqlite-postgres-migration/README.md`

**Interfaces:**
- `export-sqlite.ps1 -SourceSqlite <path> -OutputSql <new-path>` generates a static SQL file; refuses missing `meeting`, unexpected columns, invalid meeting values, source overwrite, and existing output.
- SQL requires `psql -v migration_admin_id=<uuid>`, checks exactly one approved admin and that all seven target business tables are empty, imports only `meeting`, then checks the imported meeting count.
- Verifier accepts `SQLITE_PG_TEST_CONTAINER` naming a disposable local PostgreSQL container and exercises only that container's `migration_fixture` database.

- [x] Test first: create source fixture with a Unicode/quote/NULL meeting row and prove that current exporter lacks the required meeting-only mapping; record RED.
- [x] Implement exporter for only `meeting`, including UUID/timezone checks, safe PostgreSQL quoting, admin reassignment, explicit columns, transaction and row-count check.
- [x] Apply the repository's actual Flyway migrations to the disposable target; retain approved-admin preflight and no DDL in generated import output.
- [x] Verify empty-target success, non-empty target rejection, missing/unapproved admin, multi-row source, malformed timestamp rejection, source-to-export count, data fidelity and rollback.
- [x] Document explicit export and `psql` execution; state the repository SQLite file only has `meeting` and other target tables must already exist through Flyway.
- [x] Run `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/sqlite-postgres-migration/verify-fixture.ps1` with a disposable PostgreSQL container; expected all assertions pass and per-table target counts show only `meeting` rows added.
- [x] Run `git diff --check`.

### Task 2: Schema alignment and final review

**Files:**
- Modify: `scripts/sqlite-postgres-migration/README.md`
- Modify: `scripts/sqlite-postgres-migration/verify-fixture.ps1`

- [x] Compare source `meeting` columns and target `meeting` columns against `schema-sqlite.sql` and `V1__cloudmeet_postgresql_schema.sql`; document only `ownership_source` and `creator_id` transformations.
- [x] Verify other six target tables are checked empty but receive no INSERT; assert this after import.
- [x] Re-run fixture and diff whitespace validation; record that the tracked local SQLite source is not modified.
