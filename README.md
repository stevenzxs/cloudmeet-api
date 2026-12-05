# jitsi-meet-api

CloudMeet API，使用 Spring Boot + MyBatis Plus + PostgreSQL。

## 启动

```bash
mvn spring-boot:run
```

默认端口：`9000`

默认 API 前缀：`/mapi`

数据库 schema 由 Flyway 管理；应用使用 PostgreSQL。
PostgreSQL 是唯一支持的数据存储；仓库不包含 SQLite 运行时、测试后端或旧数据导入工具。

## 配置

本地运行需提供 PostgreSQL 实例，并通过环境变量配置连接。不要把真实密码提交到仓库或命令历史。

```bash
SERVER_PORT=9000
API_CONTEXT_PATH=/mapi
JITSI_MEET_DB_URL=jdbc:postgresql://localhost:5432/jitsi_meet
JITSI_MEET_DB_USERNAME=<database-user>
JITSI_MEET_DB_PASSWORD=<from-local-secret-store>
JITSI_TOKEN_APP_ID=<jitsi-app-id>
JITSI_TOKEN_APP_SECRET=<from-secret-store>
JITSI_ROLE_CHECK_SECRET=<from-secret-store>
JITSI_TOKEN_DOMAIN=<jitsi-domain>
JITSI_TOKEN_TTL_HOURS=168
```

在生产环境激活 `prod` 或 `production` Spring profile。启动校验要求 PostgreSQL JDBC URL、用户名、密码，Jitsi app ID、app secret、domain、内部 `JITSI_ROLE_CHECK_SECRET` 非空，TTL 为正数，并拒绝已知占位密钥 `change-me`。请从受保护的部署密钥管理设施提供数据库和签名密钥；不得使用占位值。

首次初始化管理员时启用一次性 bootstrap，并从受保护的部署密钥提供凭据：

```text
INITIAL_ADMIN_BOOTSTRAP_ENABLED=true
INITIAL_ADMIN_ACCOUNT=<initial-admin-account>
INITIAL_ADMIN_PASSWORD=<from-secret-store>
INITIAL_ADMIN_ENGLISH_NAME=<administrator-name>
INITIAL_ADMIN_CHINESE_NAME=<administrator-name>
```

bootstrap 默认开启；账号存在后再次启动不会覆盖现有管理员。若启用 bootstrap 但数据库中尚无管理员，缺失或无效的账号、密码或名称会在创建账号前拒绝初始化；生产环境因缺少有效凭据而终止启动。首次管理员创建完成后，建议关闭 `INITIAL_ADMIN_BOOTSTRAP_ENABLED` 并移除初始化凭据。生产环境还需配置 `JITSI_MEET_DB_URL`、`JITSI_MEET_DB_USERNAME`、`JITSI_MEET_DB_PASSWORD` 和独立的 Jitsi JWT 密钥。

运行自动化测试：

```bash
mvn -B test
```

PostgreSQL 集成测试使用本机 Docker/Testcontainers 启动隔离的一次性测试容器，不连接 QA 或生产数据库。

## 容器镜像

发布工作流 `.github/workflows/release-api.yml` 在分配版本后，除 `cloudmeet-api-<version>.tar.gz` Release 资产外，还会从同一分配提交构建并发布多平台（`linux/amd64`、`linux/arm64`）GHCR 镜像：

- 镜像：`ghcr.io/stevenzxs/cloudmeet-api:<version>`（同时标记 `:v<version>`）。
- 每个 GitHub Release 的说明和 Actions 运行摘要中都会给出不可变 digest 引用 `ghcr.io/stevenzxs/cloudmeet-api@sha256:<digest>`。
- Compose 部署时将该 digest 引用填入部署环境文件的 `IMAGE_API`（部署侧 `compose.yaml` 中为 `image: ${IMAGE_API:?required}`），不要使用浮动标签。

镜像本身不内置任何运行时配置。数据库连接、JWT 密钥、管理员初始化凭据等全部在容器启动时以环境变量注入（见上文“配置”），不得打进镜像或提交到仓库。使用 systemd 的部署仍可使用 Release 中的 JAR 压缩包，两种产物来自同一次发布。

## 接口

- `GET /mapi/open/desktop/meetings`：查询桌面端会议列表
- `POST /mapi/open/desktop/meetings`：创建即时会议记录
- `POST /mapi/open/desktop/meetings/schedule`：预定会议
- `POST /mapi/open/desktop/meetings/{roomName}/join-check`：加入会议前校验会议状态和密码
- `DELETE /mapi/open/desktop/meetings/{roomName}`：取消会议
- `POST /mapi/open/desktop/meetings/{roomName}/host-token`：校验主持人密钥并签发 Jitsi JWT
