#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Usage: deploy/deploy-api.sh [--help]

Local deployment preflight only. This script never connects to or changes a server.
Actual transfer and systemd operations must be performed through cloudmeet-api-help
using ssh-mcp-server after explicit target confirmation.

Required environment:
  CLOUDMEET_API_ARCHIVE      Path to cloudmeet-api-<major>.<minor>.<patch>.tar.gz
  CLOUDMEET_API_HOST         Explicit target host for the preflight summary
  CLOUDMEET_API_SSH_USER     Target SSH username (metadata only; no connection made)
  CLOUDMEET_API_INSTALL_DIR  Explicit installation directory
  CLOUDMEET_API_SERVICE      Explicit systemd unit name
EOF
}

fail() {
  echo "Error: $*" >&2
  exit 1
}

if [[ "${1:-}" == "--help" || "${1:-}" == "-h" ]]; then
  usage
  exit 0
fi
[[ $# -eq 0 ]] || fail "Unknown argument: $1 (use --help)"

: "${CLOUDMEET_API_ARCHIVE:?CLOUDMEET_API_ARCHIVE is required}"
: "${CLOUDMEET_API_HOST:?CLOUDMEET_API_HOST is required}"
: "${CLOUDMEET_API_SSH_USER:?CLOUDMEET_API_SSH_USER is required}"
: "${CLOUDMEET_API_INSTALL_DIR:?CLOUDMEET_API_INSTALL_DIR is required}"
: "${CLOUDMEET_API_SERVICE:?CLOUDMEET_API_SERVICE is required}"

[[ -f "$CLOUDMEET_API_ARCHIVE" ]] || fail "Archive not found: $CLOUDMEET_API_ARCHIVE"
archive_name="$(basename "$CLOUDMEET_API_ARCHIVE")"
if [[ ! "$archive_name" =~ ^cloudmeet-api-((0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*))\.tar\.gz$ ]]; then
  fail "Archive name must be cloudmeet-api-<major>.<minor>.<patch>.tar.gz"
fi
version="${BASH_REMATCH[1]}"
tar -tzf "$CLOUDMEET_API_ARCHIVE" >/dev/null 2>&1 || fail "Archive is not a readable gzip tar file"
mapfile -t members < <(tar -tzf "$CLOUDMEET_API_ARCHIVE")
if [[ "${#members[@]}" -ne 1 || "${members[0]}" != *.jar || "${members[0]}" == */* ]]; then
  fail "Archive must contain exactly one top-level executable JAR"
fi
[[ "$CLOUDMEET_API_HOST" != *$'\n'* && "$CLOUDMEET_API_HOST" != -* ]] || fail "Invalid host"
[[ "$CLOUDMEET_API_SSH_USER" =~ ^[A-Za-z_][A-Za-z0-9_.-]*$ ]] || fail "Invalid SSH username"
[[ "$CLOUDMEET_API_INSTALL_DIR" == /* && "$CLOUDMEET_API_INSTALL_DIR" != *$'\n'* ]] || fail "Install directory must be an absolute path"
[[ "$CLOUDMEET_API_SERVICE" =~ ^[A-Za-z0-9_.@-]+\.service$ ]] || fail "Service must be an explicit systemd .service unit"

cat <<EOF
CloudMeet API deployment preflight (no server changes performed)
  archive: $CLOUDMEET_API_ARCHIVE
  version: $version
  target:  $CLOUDMEET_API_SSH_USER@$CLOUDMEET_API_HOST
  install: $CLOUDMEET_API_INSTALL_DIR
  service: $CLOUDMEET_API_SERVICE

This script does not connect to the target. Use cloudmeet-api-help and
ssh-mcp-server for remote deployment after confirming this target.
EOF
