# CloudMeet API Release and MCP Deployment Design

## Intent

参考 `cloudmeet-jicofo`，为 `cloudmeet-api` 增加通用版本分配、可部署 JAR 归档的构建发布流程、部署辅助工具及 `cloudmeet-api-help` 技能，支持后续通过 `ssh-mcp-server` 部署到 Linux systemd 服务。

## Goals

- 增加严格校验、带测试的三段式数值版本分配器和版本台账。
- 手动 GitHub Actions workflow 仅在 `main` 上分配版本、构建 Spring Boot 可执行 JAR、包装为版本化归档并发布 GitHub Release。
- 增加本地部署辅助脚本，用于校验部署参数、准备并校验待发布归档；它不得直接运行 ssh/scp 或连接服务器。
- 新增 `cloudmeet-api-help` skill，能触发/监控发布；用户明确要求部署后才通过 `ssh-mcp-server` MCP 操作服务器。

## Non-goals / Boundaries

- Release workflow 不部署服务器。
- 本地脚本不直接执行 `ssh`/`scp`，不得绕过 `ssh-mcp-server`。
- 不将数据库凭据、JWT 密钥、管理员初始化口令或其他运行配置写入归档、workflow 构建参数或 GitHub Release。
- 不在 skill 中猜测 SSH profile、远端安装目录或 systemd unit。

## Selected Approach

**Versioned JAR archive + SSH/systemd deployment through `ssh-mcp-server`** is selected. This matches Jicofo's Maven archive/release model while keeping all remote server activity within the configured SSH MCP boundary. A local script that itself uses SSH is rejected because it would bypass the required MCP deployment path; Docker/Compose release is not selected because the user chose the JAR/systemd route.

## Design

- `deploy/version-ledger.cjs` and `version-ledger.json`: schemaVersion 1, initial `0.0.0`, patch-first increment with overflow checks, atomic ledger replacement, Node built-in tests.
- `release-api.yml`: manual dispatch, main-only allocation job with non-cancelling concurrency, commit/push ledger before build, build using Java 17 and Maven, identify exactly one Spring Boot executable JAR, package as `cloudmeet-api-<version>.tar.gz`, upload artifact, create GitHub Release with immutable `v<version>` tag and archive asset. No runtime credentials enter the build or release.
- `deploy/deploy-api.sh`: local preflight/package helper for a user-supplied archive and deployment metadata. It validates archive and parameters, prints an explicit target summary, and does not invoke SSH/SCP/systemctl. Actual remote file transfer and service control are done only by `cloudmeet-api-help` via MCP.
- `cloudmeet-api-help`: use GitHub Actions tools to verify/dispatch once/monitor same release run; for deployment, list SSH profiles and ask the user to select one, call `ssh_monitor action:test` first, then use specific SSH MCP file/exec/job tools to transfer the archive and update/restart the explicitly identified systemd unit. Do not ask for secrets; profile credentials remain in MCP configuration. Require explicit confirmation of host/profile, install directory and service before remote mutation. Report each operation and verify service status afterward.
- Help skill must distinguish release-only requests from deploy requests. Do not deploy merely because a release completed; deploy only when explicitly requested.

## Open Implementation Details

- Derive artifact naming and JAR location from the actual Maven build output; fail if zero or multiple candidate executable JARs are found.
- Use the existing Java/Maven project configuration; do not change application version in `pom.xml` as part of allocation unless repository evidence requires it.
- Follow `ssh-mcp-server` instructions for profile listing, initial connection test, safe transfer, slow jobs and structured verification.
