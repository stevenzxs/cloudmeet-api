# CloudMeet API Maven Mirror Design

## Intent

Use the Aliyun Maven Central mirror for both API release build paths to reduce
build failures caused by Maven Central rate limiting.

## Goals

- Configure Maven Central artifact resolution through Aliyun.
- Apply the same settings to the Docker multi-platform image build and the
  GitHub Actions executable JAR build.
- Keep dependency coordinates and versions unchanged.

## Non-goals

- Do not change application dependencies or Maven lifecycle behavior.
- Do not add retries or another mirror unless the Aliyun mirror is unavailable.
- Do not dispatch or rerun a release workflow as part of this change.

## Approaches

- Dockerfile-only mirror configuration: limited to image builds, leaving the
  release JAR job exposed to Maven Central throttling.
- Shared Maven settings for both build paths (selected): a single settings
  file is used by Docker and GitHub Actions, avoiding configuration drift.

## Design

Add a repository-owned Maven settings file that mirrors Maven Central to
`https://maven.aliyun.com/repository/central`. Copy/use this settings file in
the Docker build stage and pass it to the GitHub Actions Maven invocation.
The runtime image must not include Maven settings.

## Validation

Verify Maven can resolve dependencies using the settings file, run the project
test suite, and inspect the Docker build configuration to ensure only the build
stage consumes Maven settings.
