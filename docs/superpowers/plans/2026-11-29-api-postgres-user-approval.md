# PostgreSQL 与用户审批准入实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将 `jitsi-meet-api` 的持久化从 SQLite 迁移到 PostgreSQL，并为 CloudMeet 增加经管理员审批的账号登录、后台用户管理和服务端强制会议准入。

**Architecture:** 身份、会话、管理授权和 Jitsi token 签发全部由现有 Spring Boot API 实现；Vue 3 `jitsi-meet-web` 提供注册、登录和 `/admin` 界面。PostgreSQL 承载现有会议数据与新用户数据；显式 SQLite 导入工具负责完整迁移并将所有旧会议记录归属首个管理员、保留该归属为迁移归属而非真实创建者。

**Tech Stack:** Java 17, Spring Boot 3.5.16, MyBatis Plus, PostgreSQL, Flyway, JUnit/Spring Boot Test, Vue 3, TypeScript, Vite, Node regression tests, Docker Compose/Testcontainers（PostgreSQL 集成测试）。

**Spec:** `docs/superpowers/specs/2026-11-29-api-postgres-user-approval-design.md`

## Global Constraints

- 唯一账号；英文名、中文名必填且均不唯一。
- 注册用户默认 PENDING，审批前不可登录；REJECTED、DISABLED 账号也不能登录。
- 已审批并启用用户可使用所有获准会议功能；禁用后立即撤销业务会话、拒绝后续 API/新 Jitsi token，但不强制断开已有 Jitsi 连接。
- 首个管理员只由受保护的部署配置初始化；不设源码默认密码，现有管理员时不覆盖其凭证。
- 所有受保护 API 服务端鉴权；不能信任客户端 creatorId、role、moderator/affiliation；内部 lifecycle/host-role 保持独立服务鉴权。
- PostgreSQL 作为目标运行数据库；明确不迁移 SQLite 旧业务数据，QA PostgreSQL 从空业务数据开始使用。SQLite 源数据不导入，旧会议归属映射/旧数据切换/迁移验收均不属于当前交付。
- 密码用自适应哈希；认证会话使用 HttpOnly/Secure/SameSite Cookie，写操作有 CSRF 防护；秘密与 token 不进前端持久存储或日志。
- 不修改生产配置/生产服务，不执行生产切换，直到另有明确部署授权及切换方案确认。
- API 与 Web 使用各自修改分支；不改 Web `AGENTS.md` 固定的 Jitsi origin 配置。

## Review Focus

1. 账号大小写/规范化冲突（如 `User` 与 `user`）应由 API 与 PostgreSQL 唯一约束一致处理；Task 2 中覆盖并发重复注册。
2. 禁用并发请求/既有会话不得继续取得会议 token；Task 5 覆盖撤销后的 token 签发和并发状态检查。
3. 浏览器 Cookie + CSRF、跨源/子路径 `/cm/` 的会话行为；Task 6 覆盖受保护写请求与部署 base path。
4. 旧 SQLite 数据不迁移；禁止本计划或相关脚本把旧记录导入 QA/正式 PostgreSQL。
5. 服务端健康或 WebSocket 101 不代表完整会议/媒体可用；Task 9 把 token/Prosody/会议加入/JVB 媒体分别报告，未实测不得标通过。

---

## 仓库与文件布局

### API 仓库 `D:/code/jitsi/jitsi-meet-api`

- `pom.xml`：PostgreSQL/Flyway/安全/测试依赖；删除 SQLite 生产运行依赖但保留迁移工具所需 SQLite 驱动。
- `src/main/resources/application.yml`：PostgreSQL 默认运行 profile、Flyway 配置、安全配置和管理员初始化配置。
- `src/main/resources/db/migration/V*.sql`：PostgreSQL 目标 schema 与后续迁移。
- `src/main/java/.../config/DatabaseMigrator.java`、`config/typehandler/InstantSqliteTypeHandler.java`：移除 SQLite 专用启动行为/映射，替换为通用 PostgreSQL 时间映射。
- `src/main/java/.../auth/**`：用户状态、会话认证、CSRF、登录限速、会话撤销。
- `src/main/java/.../admin/**`：管理员用户检索、审批/拒绝、直接创建、禁用/启用、审计。
- `src/main/java/.../config/SecurityConfiguration.java`：明确路由 allowlist/deny-by-default、安全 Cookie 和方法授权。
- `src/main/java/.../controller/MeetingController.java`、`BannerLogoController.java`、内部 controllers：以认证主体取代可伪造 caller 字段，并逐路由实施策略。
- `src/main/java/.../service/JitsiTokenService.java`：绑定认证用户身份和可信会议角色，不能接受客户端角色。
- `src/test/java/.../**`：服务单测、路由授权矩阵、PostgreSQL Testcontainers、SQLite 导入与 token 契约测试。

### Web 仓库 `D:/code/jitsi/jitsi-meet-web`

- `src/api/authApi.ts`、`adminUsersApi.ts`：账号/管理 API 合约；使用现有 `src/api/request.ts` 统一客户端。
- `src/stores/auth.ts`：只保存当前用户展示资料/认证状态，不存密码、会话 ID 或 Jitsi JWT。
- `src/router/index.ts`、新 `src/router/guards.ts`：登录、注册、待审、管理员路由体验守卫；不能代替后端授权。
- `src/views/LoginView.vue`、`RegisterView.vue`、`PendingApprovalView.vue`、`AdminUsersView.vue`：认证和管理页面。
- `src/api/meetingApi.ts`、`src/api/hostTokenApi.ts` 及 `src/stores/meeting.ts`：凭 Cookie 请求；受保护接口失败时不再本地降级成可执行状态。
- `tests/auth-*.test.mjs`、`tests/admin-users.test.mjs`：页面/路由/请求回归。

## 实施任务

### Task 1: PostgreSQL schema 与 Mapper 数据契约

**Files:**
- Modify: `jitsi-meet-api/pom.xml`
- Modify: `jitsi-meet-api/src/main/resources/application.yml`
- Create: `jitsi-meet-api/src/main/resources/db/migration/V1__cloudmeet_postgresql_schema.sql`
- Modify: `jitsi-meet-api/src/main/java/com/jitsimeet/api/config/DatabaseMigrator.java`
- Modify: `jitsi-meet-api/src/main/java/com/jitsimeet/api/config/typehandler/InstantSqliteTypeHandler.java`（删除或替换）
- Test: `jitsi-meet-api/src/test/java/com/jitsimeet/api/config/PostgresSchemaIntegrationTest.java`

**Interfaces:**
- Produces: PostgreSQL schema containing all current meeting/recovery/banner tables, indexes and constraints; Flyway owns schema evolution.
- Produces: production datasource selected via `JITSI_MEET_DB_URL`, PostgreSQL driver; explicit `sqlite-import` tool profile retains SQLite reader dependency.

- [ ] **Step 1: Write schema integration tests** asserting fresh PostgreSQL migration creates every current table and required unique/check/index constraints; verify Instant round-trip and banner booleans/epoch fields.
- [ ] **Step 2: Run `mvn -B -Dtest=PostgresSchemaIntegrationTest test`**; verify tests fail first because PostgreSQL migration/runtime wiring is absent.
- [ ] **Step 3: Add version-pinned PostgreSQL and Flyway dependencies; define PostgreSQL types and migration** for meeting, all recovery/authority/audit tables and meeting_banner, plus initial user/session/admin-audit tables. Configure a disposable PostgreSQL Testcontainer for tests.
- [ ] **Step 4: Replace SQLite startup DDL and SQLite-only Instant handler** with Flyway migrations and PostgreSQL-compatible Instant handling. Ensure DDL errors fail startup; remove `continue-on-error` schema initialization behavior.
- [ ] **Step 5: Run `mvn -B -Dtest=PostgresSchemaIntegrationTest test`**; expected: all schema, constraint and round-trip assertions pass.
- [ ] **Step 6: Commit** `feat(api): add PostgreSQL schema and Flyway migrations`.

### Task 2: User entity, validation, password hashing and registration

**Files:**
- Create: `auth/UserAccount.java`, `auth/UserStatus.java`, `auth/UserRole.java`, `auth/UserMapper.java`, `auth/UserService.java`, `auth/AuthProperties.java`
- Create: `auth/dto/RegisterRequest.java`, `auth/dto/UserProfileResponse.java`
- Create: `auth/UserServiceTest.java`
- Modify: PostgreSQL Flyway migration with unique normalized account index and required English/Chinese names.

**Interfaces:**
- `UserService.register(RegisterRequest): UserProfileResponse` creates `PENDING` user only.
- `UserService.findByNormalizedAccount(String): Optional<UserAccount>`.
- Account normalization: trim and lowercase with `Locale.ROOT`; field lengths/character rules are explicit constants and enforced both at request validation and database constraint level.
- Password hash uses BCrypt with explicit work factor; plaintext is never returned or logged.

- [ ] **Step 1: Write tests** for registration defaults, required English/Chinese names, duplicate case-insensitive account, concurrent duplicate insert constraint, BCrypt verification and registration DTO rejection of client-supplied role/status.
- [ ] **Step 2: Run `mvn -B -Dtest=UserServiceTest test`**; expected: missing service/schema behavior fails.
- [ ] **Step 3: Implement user domain, mapper, validation and service**; map English/Chinese names as non-unique required columns, account normalization as unique.
- [ ] **Step 4: Run `mvn -B -Dtest=UserServiceTest test`**; expected: all registration and hash tests pass.
- [ ] **Step 5: Commit** `feat(api): add pending user registration model`.

### Task 3: Server-side login session, logout, CSRF and session revocation

**Files:**
- Create: `auth/AuthController.java`, `auth/AuthService.java`, `auth/SessionRepository.java`, `auth/SessionCookieService.java`, `auth/CsrfConfiguration.java`, `auth/LoginRateLimiter.java`
- Create: `auth/AuthControllerTest.java`, `auth/SessionRevocationTest.java`
- Modify: `application.yml`, `pom.xml`, `SecurityConfiguration.java`

**Interfaces:**
- `POST /auth/login` accepts account/password, creates opaque random server-side session only if status is APPROVED and returns profile without secrets.
- `POST /auth/logout` revokes current server-side session and clears cookie.
- `GET /auth/me` returns profile/status only for active APPROVED session.
- Session cookie: `HttpOnly`, `Secure`, `SameSite=Lax` (CSRF required on unsafe methods), scoped to `/mapi`; session ID stored hashed server-side with expiry and user ID.
- `SessionRepository.revokeAllForUser(UUID)` called on disable; each authenticated request checks current account state.

- [ ] **Step 1: Write tests** proving pending/rejected/disabled login fails, approved login succeeds, login rotates session ID, cookie flags/path are correct, expired/revoked session fails, disabling revokes active sessions, unsafe cookie-authenticated request without CSRF fails, and repeated failures are rate-limited.
- [ ] **Step 2: Run `mvn -B -Dtest=AuthControllerTest,SessionRevocationTest test`**; expected: missing authentication behavior fails.
- [ ] **Step 3: Implement session persistence, cookie handling, CSRF and rate limits** with no token in JSON or logs.
- [ ] **Step 4: Run targeted tests**; expected: approved flow passes and all negative states fail closed.
- [ ] **Step 5: Commit** `feat(api): add secure approval-aware account sessions`.

### Task 4: Admin provisioning, approval/rejection and audit

**Files:**
- Create: `admin/AdminUserController.java`, `admin/AdminUserService.java`, `admin/AdminAuditMapper.java`, `admin/InitialAdminBootstrap.java`
- Create: `admin/dto/AdminCreateUserRequest.java`, `AdminUserResponse.java`, `AdminUserPageResponse.java`, `UserStatusChangeRequest.java`
- Create: `admin/AdminUserControllerTest.java`, `admin/InitialAdminBootstrapTest.java`
- Modify: PostgreSQL migration for audit records and admin bootstrap metadata; `application.yml` for one-time bootstrap credentials.

**Interfaces:**
- `GET /admin/users?status=&q=&page=&size=` requires ADMIN.
- `POST /admin/users` adds APPROVED USER (not ADMIN) with temp credential and `mustChangePassword=true`.
- `POST /admin/users/{id}/approve`, `/reject`, `/disable`, `/enable` require ADMIN and write audit events.
- Bootstrap creates first ADMIN only if no admin exists; no-op if an admin exists; production startup fails if bootstrap is required but secure values are absent.

- [ ] **Step 1: Write tests** for non-admin 403, list filters, approve/reject transitions, direct creation with forced password change, disable/re-enable, audit actor/target/action, and idempotent first-admin bootstrap without overwriting an existing admin.
- [ ] **Step 2: Run `mvn -B -Dtest=AdminUserControllerTest,InitialAdminBootstrapTest test`**; expected: absent admin behavior fails.
- [ ] **Step 3: Implement admin services/controllers and bootstrap**; ensure secret values never appear in logs or audit payloads.
- [ ] **Step 4: Run targeted tests**; expected: authorization and transitions pass.
- [ ] **Step 5: Commit** `feat(api): add admin approval and account controls`.

### Task 5: Protect all existing meeting routes and issue user-bound Jitsi tokens

**Files:**
- Modify: `config/SecurityConfiguration.java`
- Modify: `controller/MeetingController.java`, `controller/BannerLogoController.java`
- Modify: `service/MeetingService.java`, `service/JitsiTokenService.java`
- Modify: relevant DTOs to remove caller-authoritative creator/role values.
- Test: `MeetingRouteAuthorizationMatrixTest.java`, `JitsiUserTokenAuthorizationTest.java`, existing meeting/host-transfer tests.

**Interfaces:**
- `CurrentUser.requireApproved(): UserAccount` yields authenticated active user or 401/403.
- Every public meeting route except explicit auth/register routes requires approved user.
- Internal lifecycle/host-role routes retain their existing independent service-secret policy.
- Token issuance receives `CurrentUser`, room, and validated host credential/ownership; role is derived server-side; no client field controls `moderator` or `affiliation`.

- [ ] **Step 1: Write route-matrix tests** for every existing meetings, history, join-check, host-token, participants/join, end, banner, logo upload/delete route across anonymous, pending, rejected, disabled, approved USER, and ADMIN; assert creatorId spoof attempts cannot cross ownership.
- [ ] **Step 2: Run targeted tests**; expected: anonymous and non-approved calls expose current gaps.
- [ ] **Step 3: Apply server authorization to controller/service boundary** and remove reliance on client-provided creatorId for identity; bind Jitsi token user ID/name to account profile while keeping participant role unless meeting ownership/host credential proves host.
- [ ] **Step 4: Run full API suite `mvn -B test`**; expected: route matrix passes and existing host-transfer/recovery tests remain green.
- [ ] **Step 5: Commit** `feat(api): enforce approved-user meeting access`.

### Task 6: Web auth state, registration/login pages and safe API behavior

**Files:**
- Create: `src/api/authApi.ts`, `src/stores/auth.ts`, `src/router/guards.ts`
- Create: `src/views/LoginView.vue`, `RegisterView.vue`, `PendingApprovalView.vue`
- Modify: `src/router/index.ts`, `src/App.vue`, `src/api/request.ts`, `src/api/meetingApi.ts`, `src/api/hostTokenApi.ts`, meeting store fallback behavior.
- Test: `tests/auth-flow.test.mjs`, `tests/meeting-auth-fail-closed.test.mjs`

**Interfaces:**
- `authApi.register/login/logout/me` use same-origin API; browser relies on secure cookies and `credentials: include`, never stores password/session/Jitsi JWT.
- Auth store exposes profile/status and `refreshCurrentUser(): Promise<UserProfile | null>` only.
- Router guards require approved account for meeting routes; admin checks are UX-only and server remains authoritative.

- [ ] **Step 1: Write Node regression tests** for required unique account/password/English/Chinese fields, pending approval page, login/logout/me, credentials include, router gating, no credential persistence, and API failure not falling back to local meeting execution.
- [ ] **Step 2: Run `npm test`**; expected: tests fail before auth UI/API integration.
- [ ] **Step 3: Implement API client, auth store, routes and views**; keep Jitsi origin configuration unchanged.
- [ ] **Step 4: Modify protected meeting API flows to fail closed** on 401/403/network failure while preserving harmless offline display only where it cannot authorize/create/join/control a meeting.
- [ ] **Step 5: Run `npm run verify`**; expected: regression tests, Vue typecheck/build and WebView syntax checks pass.
- [ ] **Step 6: Commit** `feat(web): add approved-user registration and login`.

### Task 7: Admin users UI

**Files:**
- Create: `src/api/adminUsersApi.ts`, `src/views/AdminUsersView.vue`, `src/components/admin/UserForm.vue`, `UserStatusBadge.vue`
- Modify: `src/router/index.ts`, `src/router/guards.ts`, navigation entry points.
- Test: `tests/admin-users.test.mjs`

**Interfaces:**
- Admin API functions: `listUsers`, `createUser`, `approveUser`, `rejectUser`, `disableUser`, `enableUser`.
- `/admin` requires locally known ADMIN for UX, but every request also requires API ADMIN authorization.
- User forms require unique account, password policy, English name and Chinese name; names have no uniqueness validation.

- [ ] **Step 1: Write tests** for admin-only route, visible user status/actions, approval/rejection, direct add, disable/enable confirmation, duplicate account response and non-unique name acceptance.
- [ ] **Step 2: Run `npm test`**; expected: admin page tests fail before view/API are present.
- [ ] **Step 3: Implement admin API and management UI** with pagination/status filtering, accessible labels, pending-action confirmation and no password display after creation.
- [ ] **Step 4: Run `npm run verify`**; expected: all Web tests/build/syntax checks pass.
- [ ] **Step 5: Commit** `feat(web): add administrator user management`.

### Task 8: SQLite → PostgreSQL 历史数据导入（不执行）

> **状态：已取消。** 用户已决定 SQLite 旧业务数据不要，当前 PostgreSQL/QA 环境从空业务数据开始。下列旧导入工作仅留作历史方案记录，不实现、不运行、不把 SQL 导入任何数据库；如未来需要迁移，须重新确认范围与目标。

**Files:**
- Create: `tools/sqlite-to-postgres/SqliteImportCommand.java` (or repo-standard CLI package), `MigrationReport.java`, import tests/README.
- Test: `SqliteToPostgresImportIntegrationTest.java` with fixture generated from actual current schema.
- Modify: API tool/profile config and test fixtures only; never mutate production DB in this task.

**Interfaces:**
- CLI requires explicit source SQLite path, PostgreSQL URL/credentials via protected env/secret, bootstrap admin ID, and `--dry-run` or `--apply`.
- Import is transactional where supported, idempotent by migration batch/source identity, fail-fast on invalid/conflicting data, and emits JSON/Markdown report with no secrets or PII values.
- All legacy meeting rows map to first admin as migration owner with `ownership_source=LEGACY_MIGRATION`, distinct from actual creator identity.

- [ ] **取消：不创建 SQLite 导入 fixture 或迁移演练。**
- [ ] **取消：不实现 SQLite 导入工具。**
- [ ] **取消：不导入旧数据，也不执行历史归属映射。**
- [ ] **取消：无 SQLite 导入测试或迁移验收。**
- [ ] **取消：不提交导入工具。**

### Task 9: Deployment contract, integrated test environment and release gates

**Files:**
- Modify: API `Dockerfile`, API deployment docs/examples, Compose template only in repository-owned deploy source when authorized/available.
- Modify: Web regression scripts/tests as needed.
- Test: API Postgres integration suite; Web `npm run verify`; deployment contract tests; integration test runbook.

**Interfaces:**
- Runtime API requires PostgreSQL URL and independently supplied Jitsi token secret, session settings, and first-admin bootstrap secret only for initial bootstrap.
- PostgreSQL readiness dependency and Flyway completion gate API readiness.
- No production endpoint or credentials are embedded in tests or docs.

- [ ] **Step 1: Write deployment contract checks** asserting production config cannot select SQLite accidentally, secrets are required/no defaults, API waits for PostgreSQL migration, and image contains no SQLite runtime DB.
- [ ] **Step 2: Run contract tests**; expected: current runtime contract fails.
- [ ] **Step 3: Update API container/runtime docs and non-production Compose test fixture** for PostgreSQL, health checks, protected secrets and retained banner-logo mount; do not touch production deployment files without separate approval.
- [ ] **Step 4: Run API `mvn -B test`, Web `npm run verify`, and the disposable full-stack integration suite**; expected: all component suites pass, with integration assertions for register→pending denial→approval→login→meeting token→Prosody accept→disable→session/token denial.
- [ ] **Step 5: Run browser joint test** with two approved users: registration/approval, meeting creation/join, participant/host roles, JVB-selected media, disable policy and persistence check. Record actual browser evidence; if devices/media unavailable mark media not verified, never infer from HTTP 101 or healthy containers.
- [ ] **Step 6: Commit** `test: verify postgres auth and meeting integration`.

### Task 10: PostgreSQL 验收（无 SQLite 切换/迁移）

**Files:**
- Create: `docs/postgres-cutover-runbook.md`, migration verification template, rollback checklist.
- Test: runbook rehearsal in disposable environment using copied non-production SQLite fixture only.

- [ ] 验证 PostgreSQL schema、API/Web 与认证准入，不导入 SQLite 历史记录。
- [ ] 不执行数据库切换或生产迁移；生产部署另行审批。

## Self-review: spec coverage

- PostgreSQL schema/runtime: Task 1.
- User fields/status/password/registration: Task 2.
- Login/session/logout/CSRF/rate-limit/revocation: Task 3.
- Admin approvals/rejection/direct add/disable/enable/bootstrap/audit: Task 4.
- All meeting route authorization/Jitsi role/Prosody token contract: Task 5.
- Web auth, pending flow, fail-closed local fallback, `/admin`: Tasks 6-7.
- SQLite 旧数据迁移：明确不在当前范围内，不执行。
- Service-level and joint real-browser/media tests: Task 9.
- Secret isolation, no production work, Web origin constraint: Global Constraints and Task 9 gates.

## Execution notes

- Use separate feature branches in both repositories per `D:\knowledgebase\README.md`; do not edit `main` directly.
- Run tests at each task boundary; do not combine independent failed fixes. A failure in one layer blocks dependent integration claims.
- Production deployment, JWT secret rotation, or database cutover is not authorized by this implementation plan.
