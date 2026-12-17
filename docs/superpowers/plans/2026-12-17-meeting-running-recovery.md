# Meeting RUNNING Recovery Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Automatically transition meetings that have remained RUNNING for at most 24 hours to ENDED so stale rows no longer block meeting-service settings.

**Architecture:** Add an API scheduled recovery service that selects and atomically closes eligible meeting rows through a conditional database update. Finalize meeting minutes using the existing idempotent `MeetingMinutesFinalizer`; retain the current settings guard and do not infer room emptiness from browser participant events.

**Tech Stack:** Java, Spring Boot scheduling, MyBatis mapper, PostgreSQL, JUnit/Spring tests.

**Spec:** `docs/superpowers/specs/2026-12-17-meeting-running-recovery-design.md`

## Global Constraints

- Recovery threshold defaults to 24 hours and configuration must not raise the hard maximum above 24 hours.
- Scheduler period is 5 minutes by default and configurable.
- Only rows with `status='RUNNING'`, `started_at <= now() - threshold`, and `ended_at IS NULL` may be closed.
- Do not change or remove AI settings' active-meeting protection.
- Do not modify production records as part of implementation or tests.
- A meeting may be marked ended at 24 hours even if participants remain.
- A browser `participantLeft` event alone must not end a meeting.

## Review Focus

- Exactly-at-threshold timestamp: must be recovered; immediately-before threshold must not.
- Concurrent status/ended_at change: must not be overwritten.
- Multiple scheduler instances/retries: update and finalization must remain idempotent.
- Meeting finalizer/provider failure: recovery should remain observable and retry semantics must be clear.
- Null `started_at`: must not be treated as timed out.

---

### Task 1: Atomic timeout transition and recovery service

**Files:**
- Modify: `src/main/java/com/jitsimeet/api/mapper/MeetingMapper.java`
- Create: `src/main/java/com/jitsimeet/api/service/MeetingRunningRecoveryService.java`
- Create: `src/test/java/com/jitsimeet/api/service/MeetingRunningRecoveryServiceTest.java`

**Interfaces:**
- Produces: `List<MeetingMapper.RecoveredMeeting> recoverTimedOut(Instant cutoff, int batchSize)` and a dedicated transactional `MeetingRunningRecoveryClaimService.claimTimedOut(Instant cutoff, int batchSize)`, returning meeting IDs only after the update commits.
- Produces: scheduled service with positive `app.meeting.recovery.interval-ms` (default `300000`) and `app.meeting.recovery.timeout-ms` (default `86400000`, hard-capped at 24 hours).

- [x] **Step 1: Write tests** for cutoff boundary semantics (repository-level integration), null start exclusion, ended/cancelled exclusion, and repeat execution returning no further transitions.
- [x] **Step 2: Run tests and verify they fail** because the mapper recovery operation/service do not exist.
- [x] **Step 3: Implement** one PostgreSQL `UPDATE ... WHERE ... RETURNING` conditional update that sets `status='ENDED'` and `ended_at=CURRENT_TIMESTAMP`, guarded by RUNNING, non-null old `started_at`, and null `ended_at`; cap each run to a batch of 100 using a CTE with `FOR UPDATE SKIP LOCKED`; schedule it at the configured fixed delay.
- [x] **Step 4: Run focused tests** and verify boundary, exclusion, and idempotency assertions pass.
- [x] Add configuration-boundary coverage proving timeout must be positive and cannot exceed 24 hours.

### Task 2: Finalize minutes for recovered meetings

**Files:**
- Modify: `src/main/java/com/jitsimeet/api/mapper/MeetingMapper.java`
- Modify: `src/main/java/com/jitsimeet/api/service/MeetingRunningRecoveryService.java`
- Create/modify: `src/test/java/com/jitsimeet/api/service/MeetingRunningRecoveryServiceTest.java`

**Interfaces:**
- Consumes: `MeetingRunningRecoveryClaimService.claimTimedOut(Instant cutoff, int batchSize)` and existing `MeetingMinutesFinalizer.finalizeMeeting(String meetingId)`.
- Produces: recovery service invokes finalization for each successfully transitioned meeting only.

- [x] **Step 1: Write a failing test** asserting finalization is invoked once for each transitioned meeting and never for ineligible rows.
- [x] **Step 2: Run the test** and verify it fails before finalization wiring exists.
- [x] **Step 3: Implement** invocation of the existing finalizer for IDs returned by Task 1; log recovered count and per-meeting finalization failures without stopping other IDs. Commit state transition before calling the external minutes provider through the separate transactional claim service.
- [x] **Step 4: Test idempotency**: repeated scheduler invocation must not transition/finalize the same meeting again; finalizer failure must be logged and not prevent remaining meetings. Note: failed finalization is not retried by this query.
- [ ] **Step 5: Run API test suite** and verify all relevant tests pass (full suite currently running).

### Task 3: Verify configuration and regression boundaries

**Files:**
- Modify: `src/test/java/com/jitsimeet/api/admin/AiProviderSettingsServiceTest.java` (or existing matching test)
- Modify: `src/test/java/com/jitsimeet/api/service/MeetingRunningRecoveryServiceTest.java`

- [x] **Step 1: Add regression assertions** that active-meeting settings protection remains unchanged before recovery and the row no longer counts as RUNNING after timeout recovery.
- [x] Verify an unexpired RUNNING meeting still blocks settings writes, while the recovered meeting no longer blocks them.
- [x] **Step 2: Verify no client participant-left path calls the end-meeting API**; do not add that behavior because the event cannot prove the room is empty.
- [x] **Step 3: Run focused admin/recovery tests**; full API suite still running.

## Self-review

- Spec coverage: hard timeout, 5-minute configurable schedule, atomic conditional update, idempotency, finalizer invocation, failure visibility, unchanged settings guard, and no browser leave inference are covered above.
- A single UPDATE ... RETURNING operation is required; a separate select-then-update must not be used because it can race and misreport which meetings this invocation owns.
- The scheduler finalizer error path must not roll back the already-committed meeting status. The existing finalizer marks failed work as FAILED and is idempotent, but a failed finalization of an already ENDED meeting is not automatically retried by this recovery query; log the failure clearly and test that it does not interrupt later meetings. Do not claim the scheduler retries finalization on a later run.
