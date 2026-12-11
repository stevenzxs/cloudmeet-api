# Meeting Minutes Instant Binding Fix Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix participant disclosure writes that fail because PostgreSQL JDBC cannot infer the SQL type of `java.time.Instant`.

**Architecture:** Convert only the two `Instant` values passed by `MeetingMinutesService.recordParticipantDisclosure` to `java.sql.Timestamp`. Add a regression assertion that verifies both actual JDBC arguments are timestamps.

**Tech Stack:** Java 17, Spring `JdbcTemplate`, JUnit 5, Mockito, Maven.

**Spec:** Inline diagnosis: PostgreSQL reports `Can't infer the SQL type to use for an instance of java.time.Instant` from `recordParticipantDisclosure`.

## Global Constraints

- Keep the fix local to participant disclosure persistence.
- Do not modify schema, API contracts, unrelated time writes, or deployment state.

## Review Focus

- Both `updated_at` and `disclosed_at` bind as JDBC-compatible timestamps — assert both arguments in the regression test.

---

### Task 1: Bind disclosure timestamps explicitly

**Files:**
- Modify: `src/test/java/com/jitsimeet/api/transcript/MeetingMinutesServiceTest.java`
- Modify: `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesService.java`

- [ ] Update `hostCanRecordParticipantDisclosureForThisMeeting` to capture the JDBC update arguments and assert arguments 1 and 2 are `java.sql.Timestamp`; run it to verify it fails because current arguments are `Instant`.
- [ ] Convert both `Instant.now()` arguments in `recordParticipantDisclosure` using `java.sql.Timestamp.from(...)`.
- [ ] Run `mvn -Dtest=MeetingMinutesServiceTest test` and then `mvn test`; both must pass.
