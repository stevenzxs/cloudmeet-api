# Independent AI Minutes API Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** In `MEETING_MANAGEMENT` service-plan mode, call endpoints 7.2 and 7.3 for stage summaries and final meeting minutes, persist results by meeting, and continue serving the existing CloudMeet frontend contract.

**Architecture:** Add a provider abstraction at the current scheduler/service boundary and retain the current Bailian client as the default implementation. The system-level service-plan choice pairs Bailian ASR with its existing summary/minutes path, or meeting-management ASR with 7.2/7.3. Preserve the current `MeetingMinutesState` polling response used by current app-web, while storing structured §7.3 fields and todos separately for version-capable consumers. Disclosure, host authorization, pause/cancel generation fencing, transcript retention and no-store behavior remain enforced.

**Tech Stack:** Java, Spring Boot, `JdbcTemplate`, PostgreSQL/Flyway, Java `HttpClient`, JUnit and PostgreSQL integration tests.

**Spec:** `docs/superpowers/specs/2026-12-16-independent-asr-ai-provider-design.md` (in cloudmeet-jigasi); endpoint details: `cloudmeet-jigasi/docs/接口规范-实时语音识别-V1.5.md` §7.2–7.3.

## Global Constraints

- Default complete service plan remains Bailian; `MEETING_MANAGEMENT` is selected explicitly and cannot mix with Bailian ASR or LLM for a single meeting/session.
- Stage summary calls `POST /v1/ai/summary`; final generation calls `POST /v1/ai/minutes`.
- Results persist with a meeting foreign key; preserve the current `MeetingMinutesState` polling endpoint/shape, while storing structured §7.3 title, summary, decisions, risks and todos as version data. Raw transient provider responses are not the UI contract.
- Disclosure and host authorization remain required; pause/generation fencing must prevent stale responses from overwriting newer state.
- Send only necessary transcript text and non-sensitive meeting identifiers. Direct 2026-12-16 tests to 7.2/7.3 succeeded without Authorization or Cookie headers; do not forward CloudMeet user session credentials to these endpoints.
- No production deployment, provider activation or destructive migration is included.

## Review Focus

- Empty, oversized or sparse transcript input must not create malformed/empty final minutes; test validation, truncation/chunk strategy and deterministic status.
- Provider timeout, non-2xx, malformed JSON and missing fields must yield stable error codes/status without exposing response secrets; test each class.
- A pause/disclosure revocation or generation change while the HTTP request is in flight must discard stale results; test generation fencing.
- Concurrent scheduler workers and duplicate end-of-meeting triggers must not create duplicate versions; test PostgreSQL claim/idempotency behavior.
- Meeting removal/retention cleanup must cascade or expire stage/final records consistently; test migration/retention integration.

---

## File Structure

- `src/main/java/com/jitsimeet/api/transcript/MinutesProvider.java`: shared provider contract for incremental stage summary and final generation.
- `BailianMinutesClient.java`: preserve current provider behavior behind the contract.
- `IndependentAiClient.java`: §7.2/§7.3 HTTP request/response handling and error mapping.
- `MeetingMinutesScheduler.java`: provider selection for incremental stage summary, transaction claim and commit.
- `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesFinalizer.java`: idempotent end-of-meeting final-generation trigger and final version persistence, invoked from `MeetingService.end` after the authorized ENDED transition.
- `MeetingMinutesService.java` / `MeetingMinutesController.java`: preserve `MinutesState(content,version,status,updatedAt,lastErrorCode,disclosedAt)`, `GET /open/desktop/meetings/{roomName}/minutes`, existing summary/disclosure routes, host auth and `CacheControl.noStore()`.
- `src/main/resources/db/migration/V12__independent_meeting_minutes.sql` (next available Flyway version): meeting-linked stage/final history and idempotency state.
- `application.yml` and deployment templates: complete service-plan and endpoint settings. No Token field is needed for 7.2/7.3 per direct successful unauthenticated requests.
- Focused client, scheduler, service, controller and PostgreSQL integration tests under `src/test/java/com/jitsimeet/api/transcript/`.

### Task 1: Establish provider contract and explicit selection

**Files:**
- Create: `src/main/java/com/jitsimeet/api/transcript/MinutesProvider.java`
- Modify: `src/main/java/com/jitsimeet/api/transcript/BailianMinutesClient.java`
- Modify: `src/main/java/com/jitsimeet/api/transcript/MinutesProviderConfiguration.java`
- Modify: `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesScheduler.java`
- Modify: `src/main/resources/application.yml`
- Test: `src/test/java/com/jitsimeet/api/transcript/MinutesProviderConfigurationTest.java`

**Interfaces:**
- Produces `String summarize(String newTranscript, String previousSummary)` and `FinalMinutes generateFinal(String fullTranscript, String meetingId)` contract, with a typed final response; use one shared complete-plan selection (`BAILIAN` / `MEETING_MANAGEMENT`) rather than independently selecting ASR and LLM providers. Default plan is Bailian.

- [ ] **Step 1: Write failing configuration tests** asserting absent plan selects Bailian, `MEETING_MANAGEMENT` selects only the meeting-management ASR+summary/minutes set, and unknown/missing selected-plan endpoints fail closed. Include a negative test that the selection model cannot produce Bailian ASR with 7.2/7.3 or 7.1 with Bailian LLM.
- [ ] **Step 2: Run focused tests and verify RED.**
- [ ] **Step 3: Add the provider interface and adapt Bailian client** preserving its current summarize input/output behavior; do not introduce changes to Bailian prompt/schema.
- [ ] **Step 4: Wire one shared complete-plan configuration** with default `BAILIAN`; assert scheduler and finalizer use the paired provider and never independently choose LLM/ASR providers.
- [ ] **Step 5: Run focused configuration and existing `BailianMinutesClientTest` tests.** Expected: pass with old behavior retained.

### Task 2: Add meeting-associated stage/final persistence

**Files:**
- Create: `src/main/resources/db/migration/V12__independent_meeting_minutes.sql` (confirm next migration number immediately before implementation)
- Modify: `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesService.java`
- Test: `src/test/java/com/jitsimeet/api/transcript/MeetingMinutesServiceTest.java`
- Integration test: `src/test/java/com/jitsimeet/api/transcript/MeetingMinutesSchedulerPostgresIntegrationTest.java`

**Interfaces:**
- Produces meeting-keyed stage/final persistence with unique idempotency key and version; `MeetingMinutesService.read` returns the existing `MinutesState(content, version, status, updatedAt, lastErrorCode, disclosedAt)` contract. Final-version storage includes title, summary, decisions, risks and todo rows; project the legacy `content` field deterministically from those sections without discarding structured values.

- [ ] **Step 1: Write failing repository/service tests** for saving a stage summary, saving a final generated version once, repeated idempotency key not duplicating, and preserving current `MeetingMinutesService.read` response.
- [ ] **Step 2: Verify RED** against the current single-row schema.
- [ ] **Step 3: Add additive, FK-cascading schema** for stage summaries/final versions with explicit unique keys, timestamps and JSON/content fields needed by §7.3; avoid rewriting existing rows.
- [ ] **Step 4: Implement persistence methods** that atomically insert/update by meeting id and idempotency key. Keep structured final fields/todos; project the legacy `content` as summary text (falling back to `summary + decisions + risks`) without changing response fields.
- [ ] **Step 5: Run focused unit and PostgreSQL migration/integration tests.** Expected: cascade, uniqueness and current response contract pass.

### Task 3: Implement independent 7.2 and 7.3 clients

**Files:**
- Create: `src/main/java/com/jitsimeet/api/transcript/IndependentAiClient.java`
- Test: `src/test/java/com/jitsimeet/api/transcript/IndependentAiClientTest.java`
- Modify: `src/main/resources/application.yml`

**Interfaces:**
- Implements `MinutesProvider`; `summarize(...)` maps §7.2 response to stage summary text; `generateFinal(...)` maps §7.3 JSON to typed `FinalMinutes` fields consumed by persistence.

- [ ] **Step 1: Write failing HTTP contract tests** for exact method/path, auth header, request fields, successful 7.2 and 7.3 response parsing, and Unicode transcript handling.
- [ ] **Step 2: Write failing provider-failure tests** for timeout, non-2xx, malformed JSON, missing required output and oversized input; assert stable sanitized error codes.
- [ ] **Step 3: Verify RED** with `IndependentAiClientTest`.
- [ ] **Step 4: Implement endpoint/timeouts configuration** and HTTP request/response mapping using the interface spec's exact fields. Do not add Authorization or Cookie forwarding; contract tests must confirm requests work without CloudMeet session credentials.
- [ ] **Step 5: Run client tests**; expected no token or response body is logged.

### Task 4: Route stage summary through 7.2 without changing page contract

**Files:**
- Modify: `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesScheduler.java`
- Test: `src/test/java/com/jitsimeet/api/transcript/MeetingMinutesSchedulerTest.java`
- Integration test: `src/test/java/com/jitsimeet/api/transcript/MeetingMinutesSchedulerPostgresIntegrationTest.java`

**Interfaces:**
- Consumes selected `MinutesProvider` and Task 2 meeting-associated stage persistence; existing transcript high-water mark and disclosure/pause rules stay authoritative.

- [ ] **Step 1: Write failing scheduler tests** proving Independent calls 7.2 with only new segment text plus previous summary/window metadata, persists stage output once, and never calls Bailian in Independent mode.
- [ ] **Step 2: Add failing stale-result tests** proving pause/generation change rejects a delayed provider result.
- [ ] **Step 3: Verify RED** in unit and PostgreSQL integration tests.
- [ ] **Step 4: Implement selected-provider execution and transactional commit** reusing existing claim/generation fencing and setting current status/error fields.
- [ ] **Step 5: Run scheduler and PostgreSQL integration suites**; expected existing Bailian scheduler tests remain green.

### Task 5: Trigger and persist final 7.3 minutes

**Files:**
- Create: `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesFinalizer.java`
- Modify: meeting lifecycle completion integration point identified by searching the API's `ended_at`/meeting status transition (record exact class during implementation).
- Test: `src/test/java/com/jitsimeet/api/transcript/MeetingMinutesFinalizerTest.java`
- Integration test: `src/test/java/com/jitsimeet/api/transcript/MeetingMinutesSchedulerPostgresIntegrationTest.java` or a dedicated lifecycle integration test.

**Interfaces:**
- Consumes `MinutesProvider.generateFinal(fullTranscript, meetingId)` and Task 2 final version persistence. Trigger occurs once when meeting reaches ended state; final status maps to current page polling contract.

- [ ] **Step 1: Add a failing `MeetingServiceTest` assertion** proving authorized `MeetingService.end` invokes a finalization collaborator once after transition to ENDED; duplicate end is idempotent and unauthorized end never invokes it. Current transition is `MeetingService.end(String, EndMeetingRequest)`.
- [ ] **Step 2: Write failing tests** for normal end triggers exactly one 7.3 request, duplicate lifecycle delivery is idempotent, and missing/empty transcript does not call provider.
- [ ] **Step 3: Verify RED.**
- [ ] **Step 4: Implement finalizer** to load ordered persisted transcript, claim an idempotency key, call selected provider and persist typed final result/version. The current 7.3 endpoint has no length guard and the spec recommends caller-side chunking for long meetings; before implementation, set an explicit maximum payload/chunk merge policy and test it rather than silently dropping transcript. If generation is asynchronous, do not perform the external call while holding the meeting-end transaction; enqueue/claim after commit.
- [ ] **Step 5: Add failure/retry tests** and verify a failed final generation is visible via existing status/error fields and can retry without duplicating accepted versions.
- [ ] **Step 6: Run finalizer and PostgreSQL integration tests.**

### Task 6: Preserve frontend/API and deployment behavior

**Files:**
- Modify: `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesService.java`
- Modify: `src/main/java/com/jitsimeet/api/transcript/MeetingMinutesController.java` only if response headers/status adaptation is required.
- Modify: `src/main/resources/application.yml` and repository deployment templates for runtime variables.
- Test: `MeetingMinutesServiceTest`, controller security/cache tests and transcript retention tests.

**Interfaces:**
- Consumes Task 2–5 storage and status; frontend endpoint/JSON field names and auth headers remain unchanged.

- [ ] **Step 1: Write regression tests** for unchanged `MinutesState` JSON fields, `GET /open/desktop/meetings/{roomName}/minutes` and POST route paths, `Cache-Control: no-store`, approved-user/host authorization, disclosure requirement and pause semantics with Independent provider selected.
- [ ] **Step 2: Verify RED** for any unmet compatibility contract.
- [ ] **Step 3: Implement only required projection/header/config mapping**; preserve current public endpoint paths and avoid exposing provider-native JSON.
- [ ] **Step 4: Run transcript/minutes test suites and full API test suite.** Expected all existing and new tests pass.
- [ ] **Step 5: Review migrations and config for backward compatibility, secret safety, retention/cascade, and no production activation.**

## Cross-Repository Handoff

The Jigasi plan provides final transcript segments through the existing internal transcript ingest route with stable `(meeting_instance_id, segment_id)` idempotency and session-relative event times. `TranscriptIngestRequest` currently limits each text to 20,000 characters; the finalizer loads ordered persisted segments, translates them into a single bounded transcript payload, and does not assume one ingest record equals one AI request. Verify lifecycle timestamp conversion before enabling finalization. No production deployment is included.
