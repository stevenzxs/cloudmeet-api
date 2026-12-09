# CloudMeet API Maven Mirror Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Route both API release Maven builds through the Aliyun Maven Central mirror.

**Architecture:** Add one repository-owned Maven settings file that mirrors `central` to `https://maven.aliyun.com/repository/central`. Use it in the Docker build stage and in the GitHub Actions JAR build, keeping it out of the runtime image.

**Tech Stack:** Maven settings XML, Docker, GitHub Actions YAML.

**Spec:** `docs/superpowers/specs/2026-12-09-cloudmeet-api-maven-mirror-design.md`

## Global Constraints

- Keep dependency coordinates and versions unchanged.
- Both Maven build paths use the same settings file.
- Do not include Maven settings in the runtime image.
- Do not dispatch or rerun a release workflow during implementation.

## Review Focus

- Mirror must match `central` without unintentionally redirecting unrelated repositories; validate the settings XML and mirrorOf value.
- Docker build must consume settings only in the build stage; inspect stage boundaries and final image COPY directives.
- Release JAR job must pass the same settings file to Maven; inspect the workflow command.
- Aliyun URL must be exact and use HTTPS; validate the parsed XML value.
- Existing build dependencies and tests remain unchanged; run Maven tests and a local Docker build when available.

---

### Task 1: Add shared Maven mirror settings and wire both release builds

**Files:**
- Create: `.mvn/settings.xml`
- Modify: `Dockerfile`
- Modify: `.github/workflows/release-api.yml`

**Interfaces:**
- Produces: `.mvn/settings.xml` with mirror id `aliyun-central`, `mirrorOf` value `central`, and URL `https://maven.aliyun.com/repository/central`.
- Docker build consumes it using Maven's `-s /workspace/.mvn/settings.xml` option.
- GitHub Actions build consumes it using `mvn -s .mvn/settings.xml -B package`.

- [x] **Step 1: Create the shared settings file**

Add Maven settings XML declaring the Aliyun URL as a mirror for `central` only.

- [x] **Step 2: Use settings in the Docker build stage**

Copy `.mvn/settings.xml` into the Maven build stage and add `-s /workspace/.mvn/settings.xml` to both Maven commands. Do not copy settings to the runtime stage.

- [x] **Step 3: Use settings in the GitHub Actions JAR build**

Change the Maven package command to `mvn -s .mvn/settings.xml -B package`.

- [x] **Step 4: Validate configuration and behavior**

Run `mvn -s .mvn/settings.xml -B test` and `docker build -t cloudmeet-api:mirror-check .`. The full suite passed (232 tests, 0 failures, 1 skipped), and the Docker build succeeded with dependencies downloaded from Aliyun. The runtime stage copies only the packaged JAR, not Maven settings.

- [x] **Step 5: Review the final diff**

Run `git diff --check` and inspect the three changed files; no release workflow dispatch is part of this task.
