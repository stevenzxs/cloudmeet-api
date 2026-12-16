---
name: cloudmeet-api-help
description: Use whenever the user asks to release, publish, check, or deploy the CloudMeet API, including upgrading a named server/profile or retrying a deployment. API server deployment always uses Docker Compose through ssh-mcp-server; do not use systemd/JAR deployment for the server. Never deploy without explicit confirmation of target and version.
---

# CloudMeet API Release and Deployment

## Scope

- Repository: `stevenzxs/cloudmeet-api`
- Workflow: `.github/workflows/release-api.yml`
- Release asset: `cloudmeet-api-<version>.tar.gz`, containing the executable Spring Boot JAR only.
- The release workflow allocates a version, publishes a JAR archive and GHCR container image, and creates a GitHub Release; it never deploys to a server.
- Database credentials, JWT secrets, administrator initialization passwords, environment files, database files and other runtime configuration must remain external to the archive and the image. The image is deployment-neutral: supply all runtime values as container environment at deployment time, never as build inputs.

## Release workflow

1. Use GitHub Actions MCP tools to verify `release-api.yml` is active in `stevenzxs/cloudmeet-api` if availability is not known.
2. Trigger the workflow exactly once with `ref: "main"`; do not substitute another ref or dispatch a duplicate run.
3. Record the returned run ID and URL. Monitor that exact run using `get_run` until it reaches a terminal state. Dispatch acceptance or a successful build job alone is not release success: the `release` job must also succeed, which requires both the archive build and the `publish-image` job.
4. Bind release facts to the exact run just triggered. Read the successful `publish-image` job summary/output and the resulting GitHub Release notes. Record run ID, allocated version, release commit SHA, asset name, image name, both version tags, full immutable digest, Compose reference, and Release URL together. The digest from this run's `publish-image` output is the source of truth. Never reuse a digest from an earlier release, prior conversation, current server, or memory. If the current run's full digest cannot be retrieved, stop and retrieve it; do not infer it from a tag, old run, or truncated value.
5. On success, report the allocated immutable version, asset name, GHCR image tags and immutable digest-pinned reference, and GitHub Release URL. Confirm the full digest in this run's image-publish output agrees exactly with the digest in the Release notes. On failure, report the failed job and error details; do not claim an asset, image or release exists unless verified.
6. A completed release does not authorize deployment. Continue to deployment only if the user explicitly requests it.

## Explicit server deployment via Docker Compose and ssh-mcp-server only

CloudMeet API server upgrades are always Docker Compose deployments. Do not inspect for or select a systemd/JAR deployment path. Never run local `ssh`, `scp`, `systemctl`, shell SSH clients, deployment scripts that connect remotely, or any other remote access path. Do not request passwords, keys, passphrases or tokens; credentials belong in the configured MCP profiles.

1. If the user did not name a profile, call `ssh_monitor` with `action: "list"`, show the configured profile names and ask the user to select one. Never guess a profile based on host similarity.
2. For a selected profile not yet tested in this task, call `ssh_monitor` with `action: "test"` before any other remote operation. Proceed only if its state is `ready`. Stop for `limited`, `no-route` or `rejected` and report the result.
3. Determine the target directory and Compose service from the user or read-only inspection. Display the exact profile/host, Compose directory/file, service name, version, and image reference; ask the user to confirm these details before any mutation. Do not assume systemd unit names.
4. Verify the exact release digest reference on the target server before editing configuration. Use only the full digest recorded from the current release run—not any digest found in earlier conversation or another release. Check its availability with Docker. Also resolve the current release's `<version>` and `v<version>` tags using a command that prints the resolved digest (for example, `docker buildx imagetools inspect <tag>` and capture its `Digest:` plus platform manifests; `docker manifest inspect` redirected to `/dev/null` proves availability only, not identity). Compare full `sha256:...` values against the current run's digest. Keep index digest and platform-specific manifest digests distinct; treat them as equivalent only when inspection output establishes the relationship and platform. A published package page or a successful pull alone does not prove identity.
5. If tag resolution returns a different digest, first determine whether the values are an OCI index versus a platform-specific manifest; report full values and evidence. Do not call them inconsistent or equivalent without evidence. If the difference cannot be resolved, stop before changing Compose. If the release digest is unavailable but a version tag is available, explain that tags are mutable and show the exact values. Ask for explicit confirmation before using a tag as a temporary pull reference; do not silently substitute it. After an explicitly authorized pull, resolve the tag on the target and pin its immutable digest in Compose. Never leave a mutable tag as the final Compose image; if the digest cannot be resolved, stop before recreating, restore the previous Compose configuration, and report any non-compliant residue.
6. Back up the existing Compose file to a version-specific path. Change only the `cloudmeet-api` image reference, preserve `.env`, runtime configuration and all other services, validate the Compose configuration, then pull and recreate only the API service (for example, `docker compose pull cloudmeet-api` followed by `docker compose up -d --no-deps cloudmeet-api`). Use the confirmed directory and Compose file. For slow commands, use `ssh_exec` with `detach: true` and follow the job with `ssh_job_status` / `ssh_job_output`.
7. Verify the API container is running and inspect its configured image/digest and startup logs or an appropriate health endpoint. Confirm the Compose file and the recreated container both reference the immutable digest (`repository@sha256:...`), not a mutable tag. Report profile, host, Compose service, deployed reference, backup path and verification results. If pull/recreate fails, preserve or restore the original Compose configuration and verify the old container remains running; do not claim success.

## Safety and failure handling

- No remote mutation before explicit confirmation of profile/host, Compose directory/file, service and version.
- Do not infer image availability from the GitHub Release page alone; verify the exact digest or tag from the target server before changing Compose.
- A connection test that is not `ready`, a failed file transfer, failed installation, failed restart or unverifiable service state is a stop condition. Report what completed and what did not; do not silently retry or target a different server.
- Do not use or ask the user to paste SSH credentials.
- Never deploy automatically after release, and never dispatch another release run automatically after failure.
