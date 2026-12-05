---
name: cloudmeet-api-help
description: Use when the user asks to release or deploy the CloudMeet API, inspect its release workflow, or perform the post-release systemd deployment handoff. Remote deployment is only through ssh-mcp-server and only after explicit confirmation.
---

# CloudMeet API Release and Deployment

## Scope

- Repository: `stevenzxs/cloudmeet-api`
- Workflow: `.github/workflows/release-api.yml`
- Release asset: `cloudmeet-api-<version>.tar.gz`, containing the executable Spring Boot JAR only.
- The same workflow publishes a multi-platform (`linux/amd64`, `linux/arm64`) GHCR image `ghcr.io/stevenzxs/cloudmeet-api` built from the allocated release commit, tagged `<version>` and `v<version>`. The immutable digest-pinned reference `ghcr.io/stevenzxs/cloudmeet-api@sha256:<digest>` is recorded in the Actions run summary and the GitHub Release notes; use that exact reference for `IMAGE_API` in Compose-based deployments (`image: ${IMAGE_API:?required}` in the deployment `compose.yaml`).
- The release workflow allocates a version and builds a GitHub Release plus the GHCR image; it never deploys to a server.
- Database credentials, JWT secrets, administrator initialization passwords, environment files, database files and other runtime configuration must remain external to the archive and the image. The image is deployment-neutral: supply all runtime values as container environment at deployment time, never as build inputs.

## Release workflow

1. Use GitHub Actions MCP tools to verify `release-api.yml` is active in `stevenzxs/cloudmeet-api` if availability is not known.
2. Trigger the workflow exactly once with `ref: "main"`; do not substitute another ref or dispatch a duplicate run.
3. Record the returned run ID and URL. Monitor that exact run using `get_run` until it reaches a terminal state. Dispatch acceptance or a successful build job alone is not release success: the `release` job must also succeed, which requires both the archive build and the `publish-image` job.
4. On success, report the allocated immutable version, asset name, GHCR image tags and immutable digest-pinned reference, and GitHub Release URL. On failure, report the failed job and error details; do not claim an asset, image or release exists unless verified.
5. A completed release does not authorize deployment. Continue to deployment only if the user explicitly requests it.

## Explicit server deployment via ssh-mcp-server only

Never run local `ssh`, `scp`, `systemctl`, shell SSH clients, deployment scripts that connect remotely, or any other remote access path. Do not request passwords, keys, passphrases or tokens; credentials belong in the configured MCP profiles.

1. If the user did not name a profile, call `ssh_monitor` with `action: "list"`, show the configured profile names and ask the user to select one. Never guess a profile based on host similarity.
2. For a selected profile not yet tested in this task, call `ssh_monitor` with `action: "test"` before any other remote operation. Proceed only if its state is `ready`. Stop for `limited`, `no-route` or `rejected` and report the result.
3. Obtain and display the exact target host/profile, install directory, systemd unit name, archive version and archive source. Do not infer a directory or unit from repository names, previous sessions or defaults. Ask the user to confirm all target details before any mutation.
4. Verify the release asset exists and download it locally using an available GitHub/release mechanism. Run `deploy/deploy-api.sh` only as a local preflight if useful; that script never deploys.
5. Transfer the archive with the specific `ssh_upload` MCP tool. Verify the remote file exists and matches the intended archive before installation. On transfer failure, stop; do not install or restart.
6. Use `ssh_exec` for short remote commands, or `ssh_exec` with `detach: true` for slow work and follow it with `ssh_job_status` / `ssh_job_output`. Install only into the user-confirmed directory, retain existing runtime configuration, point the confirmed systemd unit at the new executable JAR, and restart only that confirmed unit. Do not overwrite secrets or unrelated files.
7. For a user-confirmed Compose-based installation instead of systemd, deployment means setting the confirmed `IMAGE_API` value to the released digest-pinned reference `ghcr.io/stevenzxs/cloudmeet-api@sha256:<digest>` in the confirmed environment file and recreating only the confirmed API service from the confirmed compose files (for example `docker compose up -d` limited to the `api` service) via `ssh_exec`. Never overwrite other environment values, secrets or compose files, and never pull or restart unrelated services.
8. Verify the unit using `ssh_service_status` and inspect useful service output if needed. Report the profile, host, installed version, unit status and any failure. Never report success when the MCP tool could not verify it.

## Safety and failure handling

- No remote mutation before explicit confirmation of profile/host, install directory, systemd unit and version.
- A connection test that is not `ready`, a failed file transfer, failed installation, failed restart or unverifiable service state is a stop condition. Report what completed and what did not; do not silently retry or target a different server.
- Do not use or ask the user to paste SSH credentials.
- Never deploy automatically after release, and never dispatch another release run automatically after failure.
