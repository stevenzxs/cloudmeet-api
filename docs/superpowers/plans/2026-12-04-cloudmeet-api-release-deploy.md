# CloudMeet API Release and MCP Deployment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add version allocation, a GitHub Release containing a versioned Spring Boot JAR archive, deployment preflight tooling, and an MCP-only server deployment help skill.

**Architecture:** Node.js built-in modules maintain an atomic numeric version ledger. A manual main-only GitHub Actions workflow builds and releases one executable JAR archive without runtime configuration. Local deployment tooling performs preflight only; explicitly requested remote mutations are performed by `cloudmeet-api-help` through `ssh-mcp-server`.

**Tech Stack:** Node.js CommonJS and `node:test`, Maven/Java 17, GitHub Actions, Bash, OpenCode skill Markdown, ssh-mcp-server MCP.

**Spec:** `docs/superpowers/specs/2026-12-04-cloudmeet-api-release-deploy-design.md`

## Global Constraints

- Initial ledger version is `0.0.0`; allocation increments patch first, validates numeric three-part versions, checks overflow and atomically replaces the ledger.
- Release workflow is manually dispatched on `main`, commits/pushes the allocated ledger before build, and creates immutable `v<version>` GitHub Release with `cloudmeet-api-<version>.tar.gz`.
- Build uses the existing Java 17/Maven configuration and must identify exactly one executable Spring Boot JAR.
- Database credentials, JWT keys, administrator initialization passwords and all runtime configuration stay out of build inputs and release archives.
- Release workflow does not deploy. Local `deploy/deploy-api.sh` must not invoke ssh, scp, systemctl or connect to servers.
- Remote deployment occurs only on explicit user request through ssh-mcp-server; never guess SSH profile, install directory or systemd unit, and never request credentials.
- Confirm profile, host, install directory and service with the user before remote mutation; test the SSH profile first and verify service status after deployment.

## Review Focus

- Malformed, overflowing or concurrent version allocation must not corrupt or duplicate the ledger — test invalid versions, overflow and concurrent allocation in Task 1.
- Unexpected Maven output (zero or multiple executable JARs) must fail rather than package the wrong file — test candidate selection in Task 2.
- Archive packaging must exclude runtime secrets/config and preserve a deterministic, versioned name — verify archive contents in Task 2.
- Invalid or incomplete local deployment inputs must fail before any side effect — test preflight validation and verify no SSH-like command is invoked in Task 3.
- A release completion must not implicitly cause deployment, and an unconfirmed/untested SSH target must never be mutated — validate explicit release/deploy separation and MCP safety sequence in Task 4.

---

### Task 1: Version ledger and allocator

**Files:**
- Create: `deploy/version-ledger.cjs`
- Create: `deploy/version-ledger.json`
- Create: `deploy/version-ledger.test.cjs`

**Interfaces:**
- Produce `allocateNextVersion({ ledgerPath }) -> Promise<{ version, ... }>` consistent with the Jicofo allocator's CLI/API conventions; inspect and reuse the source project's interface where compatible.
- Ledger schema: `schemaVersion: 1`, initial `version: "0.0.0"`.

- [ ] **Step 1: Add tests** for initial allocation (`0.0.1`), patch carry (`0.0.9` to `0.1.0`), major carry, invalid version strings, overflow, malformed ledger, and concurrent allocation without duplicate versions.
- [ ] **Step 2: Run** `node --test deploy/version-ledger.test.cjs`; confirm the new tests fail before implementation.
- [ ] **Step 3: Implement** strict parsing, patch-first increment, overflow checks, atomic temporary-file replacement and safe serialization.
- [ ] **Step 4: Run** `node --test deploy/version-ledger.test.cjs`; all cases must pass.
- [ ] **Step 5: Compare** the allocator behavior and CLI contract with `D:/code/jitsi/cloudmeet-jicofo/deploy/version-ledger.cjs`, retaining API-specific names only where necessary.

### Task 2: Manual release workflow and archive validation

**Files:**
- Create: `.github/workflows/release-api.yml`
- Create: `deploy/workflow.test.cjs`
- Create: `deploy/archive.test.cjs` (or add archive assertions to the workflow test if that matches repository patterns)

**Interfaces:**
- Workflow dispatch has no user-controlled runtime-secret inputs; fixed release ref is `main`.
- Archive name is exactly `cloudmeet-api-<version>.tar.gz`; release tag is `v<version>`.

- [ ] **Step 1: Add workflow contract tests** asserting `workflow_dispatch`, main-only allocation, non-cancelling concurrency, minimal required token permissions, allocation commit/push before build, Java 17/Maven build, artifact handoff, immutable GitHub Release and no deployment/secret inputs.
- [ ] **Step 2: Add archive selection test** with zero, exactly one and multiple executable-JAR candidates; only exactly one candidate is accepted.
- [ ] **Step 3: Run** `node --test deploy/workflow.test.cjs deploy/archive.test.cjs`; confirm failure before workflow/selection implementation.
- [ ] **Step 4: Implement** workflow using the actual Maven output discovered from `target/`; fail on zero/multiple candidate executable jars, package only the JAR and non-secret metadata, upload artifact, then create the release with `v<version>` and the named archive.
- [ ] **Step 5: Run** the Node tests and inspect the archive manifest in a local packaging check; confirm no application config, database files, logs, JWT/admin secrets or unrelated files are included.

### Task 3: Local deployment preflight helper

**Files:**
- Create: `deploy/deploy-api.sh`
- Create: `deploy/deploy-api.test.cjs`

**Interfaces:**
- Script accepts a user-supplied release archive and explicit deployment metadata; document exact environment/CLI inputs in `--help`.
- Script is local-only: validates inputs/archive and prints a target summary, then exits without remote actions.

- [ ] **Step 1: Add tests** for help output, missing/invalid archive, missing target metadata, accepted archive and target summary; assert that script source does not invoke `ssh`, `scp`, `systemctl`, or remote execution.
- [ ] **Step 2: Run** `node --test deploy/deploy-api.test.cjs`; confirm failure before script implementation.
- [ ] **Step 3: Implement** strict parameter validation, archive-name/version validation, readable preflight output and a clear statement that remote deployment is performed through the MCP skill, not this script.
- [ ] **Step 4: Run** `node --test deploy/deploy-api.test.cjs`; all checks must pass.

### Task 4: `cloudmeet-api-help` skill

**Files:**
- Create: `skills/cloudmeet-api-help/SKILL.md`

**Interfaces:**
- Release path uses GitHub Actions tools for workflow availability, one dispatch on `main`, and polling of the exact returned run ID to terminal status.
- Deployment path uses only `ssh-mcp-server` tools; list profiles if unspecified, ask user to choose, test selected profile first, and require target confirmation before mutation.

- [ ] **Step 1: Draft skill workflow** distinguishing release-only from explicitly requested deployment; document release success/failure reporting and no automatic redeploy/retry.
- [ ] **Step 2: Specify safe MCP deployment sequence**: user selects profile; `ssh_monitor action:test`; gather/confirm host, install directory, systemd unit and archive version; transfer via the specific SSH file tool; use `ssh_exec` (or detached job/status tools for slow work) to install and restart only the confirmed unit; verify with service-status and report outcome. Never use shell-local SSH/SCP or ask for credentials.
- [ ] **Step 3: Add safety cases** in skill instructions: limited/rejected/no-route profile means stop; failed transfer/install/restart means stop and report; never infer paths or service names; no deployment following release unless explicitly requested.
- [ ] **Step 4: Review** the skill against the `ssh-mcp-server` instructions supplied in the session and the design spec; confirm all mutations are gated by explicit confirmation and all results are verified.

### Task 5: End-to-end local verification

**Files:**
- Verify all files from Tasks 1–4; modify only for issues found.

- [ ] **Step 1: Run** `node --test deploy/*.test.cjs`; all tests must pass.
- [ ] **Step 2: Run** `bash -n deploy/deploy-api.sh` in a Bash-compatible environment.
- [ ] **Step 3: Run** `git diff --check` and inspect the full diff for credentials, accidental runtime configuration, release/deploy boundary violations and unexpected files.
- [ ] **Step 4: Validate** the Maven artifact naming/output assumptions from the repository's existing build configuration; do not change `pom.xml` application version unless evidence requires it.
