# Unify Jitsi Host Identity Design

## Intent
Use one canonical Jitsi moderator identity (`host-v1-…`) so Prosody's host-role mapping accepts host tokens and future issuance paths cannot accidentally use account UUIDs.

## Scope and constraints
- Keep `/host-token` authentication, host-key validation, meeting-state validation, JWT signing, expiry, room binding, and moderator authorization unchanged.
- Change only Jitsi JWT `context.user.id` identity selection to the meeting's canonical `host-v1-…` identity.
- Remove the UUID-based host-token issuance overload so there is one supported host identity contract.
- Keep business account UUIDs for application identity; do not change guest/no-token joining or other meeting APIs.
- Do not alter production configuration or deploy. The JWT `sub` domain is a separate follow-up.

## Approaches
1. **Canonicalize the host-token issuance path (selected):** route the authenticated, host-key-validated endpoint through the existing `host-v1` identity generator and remove the UUID-based issuer. This fixes the mismatch and prevents two Jitsi host identity conventions.
2. Teach Prosody to accept both UUID and `host-v1` identities: rejected because it preserves two contracts and expands server-side authorization behavior.

## Verification
Tests must assert host-token claims use a 51-character `host-v1-…` identity; the HTTP/service path still requires authenticated approved users, a valid host key, and a joinable meeting; host-key rotation changes the identity; guest joining remains unaffected. Run the API test suite/build.
