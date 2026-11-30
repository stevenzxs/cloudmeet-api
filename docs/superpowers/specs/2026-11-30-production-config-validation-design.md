# Production Configuration Validation Design

## Intent

Make production startup fail closed when authentication/token-signing configuration is missing or left at a known placeholder, while correcting the API setup guidance to match the PostgreSQL runtime. This prepares safe QA validation without reading QA or production secrets.

## Goals

- In `prod`/`production`, reject missing PostgreSQL connection settings, internal role-check secret, or Jitsi token settings; reject the `change-me` Jitsi app signing secret at startup.
- When admin bootstrap is enabled and no administrator exists, require valid initial administrator credentials; do not silently start an unusable deployment.
- Preserve non-production defaults and behavior.
- Document the PostgreSQL runtime environment variables and initial-admin bootstrap flow without including real secrets.
- Add regression tests and run the full API suite.

## Non-goals

- Connecting to QA or production, reading secret values, changing deployment files, or modifying databases.
- Changing token/session formats or broadening configuration changes beyond startup validation and README guidance.
- Committing, merging, pushing, or deploying.

## Approaches

1. **Production-profile validation (selected):** validate critical configuration at startup only in `prod`/`production`; preserve local/test behavior. This catches unsafe deployment configuration without disrupting existing test fixtures.
2. **Change all defaults globally:** remove placeholders and require values in every environment. Rejected because it would break local development and tests unnecessarily.
3. **Rely on runtime token issuance validation:** rejected because invalid configuration would be discovered only when a meeting attempts token issuance, rather than at startup.

## Design

- Implement a production-only startup validator for PostgreSQL JDBC URL/username/password, internal role-check secret, Jitsi token app ID/app secret/domain, and positive TTL; reject blank values and the known `change-me` placeholder secret.
- Ensure the existing first-admin bootstrap, when enabled with no admin present, fails on invalid/missing account or password regardless of profile. Existing production fail-fast behavior remains; valid credentials remain supplied through protected environment configuration.
- Update the API README to describe PostgreSQL variables and secure bootstrap, remove stale SQLite/default-secret startup claims, and avoid embedding deployable credentials.
- Test missing/placeholder values, valid values, and bootstrap preconditions using isolated unit/context tests.

## Verification

- Focused configuration/bootstrap tests.
- Full `mvn -B test` with Testcontainers where available.
- `git diff --check` in the API repository.
- No external environment access.
