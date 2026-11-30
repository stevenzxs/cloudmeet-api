# jitsi-meet-api PostgreSQL 与用户审批准入设计

## 意图

将 `jitsi-meet-api` 从 SQLite 迁移到 PostgreSQL，并在 API 内建立账号、审批和会议准入能力；将用户登录、注册和管理员操作页面放进现有 Vue 3 `jitsi-meet-web`。目标是只有已审批且未禁用的用户能登录和使用会议；不得依赖前端隐藏操作来实施授权。

## 已确认需求

- 采用 API 内建身份体系，不新增独立认证服务。
- 用户以唯一账号和密码注册/登录；英文名、中文名都必填，二者均不唯一。
- 用户可以自行注册；注册账号处于待审批状态，审批前不能登录。
- 管理员可以审批注册、直接添加用户、禁用和重新启用用户。
- 已审批且启用的用户可以使用全部现有会议功能；待审批/禁用用户不能使用会议操作。
- 管理页面放在 `jitsi-meet-web`，即 CloudMeet Vue 业务前端，不放进 Jitsi Meet 核心页面。
- 当前决策：不迁移 SQLite 旧业务记录；PostgreSQL/QA 从空业务数据开始。历史记录导入、管理员归属映射和旧数据切换不属于本次交付。
- 管理员禁用用户后立即撤销其业务会话并拒绝后续 API/新会议 token；不强制断开已经建立的 Jitsi 会议连接。
- 首个管理员通过受保护的部署时配置初始化；不能有源码默认密码。

## 当前实现与约束

- API 是 Spring Boot 3.5 / Java 17 / MyBatis Plus，数据库配置默认 SQLite；schema 由 `schema-sqlite.sql` 启动初始化，另有 SQLite 专用增量迁移器和 `InstantSqliteTypeHandler`。
- 现有会议 controller 的 `/open/desktop/meetings` 下有列表、创建、预约、加入校验、token、结束、历史、横幅等接口；当前不是统一的登录授权边界，须逐项纳入服务端准入。
- `JitsiTokenService` 负责 HS256 Jitsi token 签发；不得把 Jitsi app secret 放进浏览器或普通用户会话。
- Web 有 Home、Desktop、Invite、Meeting 等路由，当前会议数据逻辑包含本地缓存回退。对要求登录的受保护操作，API/网络失败必须 fail closed，不得退回本地权限。
- Web 的 `AGENTS.md` 限制现有 Jitsi origin 配置，本任务不修改该配置。
- API 与 Web 两个仓库当前均为干净的 `main` 分支；正式实现遵守知识库分支规范，先创建修改分支再编码、测试、提交、合入 main、删除修改分支。

## 目标与非目标

### 目标

1. PostgreSQL 成为目标运行数据库；旧 SQLite 业务数据不迁移，本次不提供或执行正式旧数据导入。
2. 用户状态有明确生命周期：`PENDING`、`APPROVED`、`REJECTED`、`DISABLED`；状态变化有管理员、时间及审计记录。
3. 账号密码安全存储和认证；等待审批用户无法建立登录会话。
4. 所有受保护会议 API 由服务端检查当前用户状态；有效用户可申请相应会议操作，禁用后立即拒绝新的受保护请求和会议 token 签发。
5. Jitsi token 的身份声明基于认证用户，并保持与 Prosody 的签发/验签配置契约一致；不得错误地把普通用户提升为主持人。
6. `jitsi-meet-web` 提供注册、登录、待审批/拒绝反馈、管理员用户列表/审批/新增/禁用/启用页面。
7. 每服务测试与 API+Web+Prosody+Jicofo+JVB 的联合回归分层执行，报告真实会议媒体验收的覆盖边界。

### 非目标

- 不新增独立身份服务、OAuth/SSO、短信/邮件验证码、找回密码、MFA 或多租户。
- 不改 Jitsi Meet 上游 UI、媒体协议、Caddy 公网路由或现有 Jitsi origin 配置。
- 不在本设计批准前改生产服务、轮换生产 Jitsi 密钥或执行生产数据库切换。
- 不导入旧 SQLite 数据；不删除、重置或改写 SQLite 源文件。

## 方案比较

### A. API 内建身份与审批（选定）

认证、审批和会议准入都在现有 API；Vue 业务 Web 作为 UI。复用现有运行单元，授权检查与 Jitsi JWT 签发同服务完成，降低跨服务授权错误风险。

### B. 独立身份服务

新增认证服务，并由 API 与前端集成。适合未来跨多应用复用身份，但会增加部署、会话验证、密钥和运维边界；当前范围不需要。

### 不采用：仅前端门禁

不能阻止直接调用当前开放会议 API、旧客户端调用或直接访问 Jitsi，因此不满足“非法用户禁用所有操作”。

## 身份与状态模型

- `account`：必填、规范化后唯一。设计阶段建议去除首尾空白并按大小写不敏感比较；唯一约束必须落在 PostgreSQL 数据库层。
- `password_hash`：只保存使用成熟自适应密码哈希算法生成的不可逆哈希（优先 Argon2id；若现有运行环境不便使用，则用经审查的 BCrypt），绝不保存明文或可逆加密口令。
- `english_name`、`chinese_name`：必填、非唯一；写入前 trim，限制合理长度并拒绝空白值。
- `status`：`PENDING` / `APPROVED` / `REJECTED` / `DISABLED`；默认注册为 `PENDING`。管理员可批准或拒绝待审申请；已批准账号可被禁用/重新启用，重新启用恢复为 `APPROVED`。禁用与审批状态分开建模或用明确状态转换保证“禁用”不会被普通资料更新覆盖。拒绝后的账号不能登录；重新申请规则由实现计划确定，默认建议管理员可将其重新置为 `PENDING`。
- `role`：至少 `USER`、`ADMIN`。只能已有管理员创建/授予 ADMIN；注册请求不能指定角色。
- 审计字段：创建时间、更新时间、审批人和审批时间、禁用/启用操作者与时间；安全审计不记录密码、会话 token、Jitsi JWT。
- 唯一管理员约束及首管理员创建过程必须避免公开注册接口自助提权。

## API 与授权边界

建议 API 逻辑分区（最终 URI 由实现计划统一）：

- 公开：注册、登录；仅认证：登出、当前用户资料。
- 管理员：用户分页/筛选、审批、直接创建用户、禁用/启用、角色与状态查看。
- 认证用户：现有会议创建、预约、列表、历史、加入校验、结束、banner 及所需文件授权路由。
- 内部服务：现有受网络/服务凭据保护的内部 lifecycle/host-role 路由维持独立授权策略，不因用户会话而放宽；路由必须明确列入安全矩阵。

拒绝规则：未认证请求 401；待审批/禁用用户不得登录，已存在会话对应账号变为非 APPROVED 时后续 API 请求也拒绝；非管理员调用管理 API 返回 403。所有会议接口由服务端身份取得用户 ID，不能信任客户端传入 `creatorId`、用户角色或 moderator 标记。会议资源需做所有权/既有主持人凭据检查，不因“有效用户可用全部功能”而让任意用户接管他人会议。

## 会话与 Jitsi token

- 登录采用 HTTPS 下的服务端验证会话。建议使用随机不透明 session ID 的 `HttpOnly; Secure; SameSite` Cookie，服务端保存会话并能按用户禁用立即撤销；避免将长期认证 bearer token 存在 `localStorage`。
- 写操作需有 CSRF 防护；登录需限速、统一错误消息并记录不含秘密的审计事件。
- 登出撤销会话；禁用账号应撤销该用户全部会话。若实施期间选择无状态 access JWT，必须提供短时有效期和禁用状态在线检查/撤销机制，不能仅等待 token 到期。
- Jitsi token 是另一种用途的短时房间凭证，仅在服务端确认账号 APPROVED、会议有效、用户有目标房间权限后签发；固定允许算法和必要 claims，JWT 不得接收客户端任意注入的 moderator/affiliation。
- 主持人角色由会议所有权/现有 host-key 转换机制决定，普通已审批参会人仍为 participant。需兼容并显式收敛当前 host-token 和匿名 join-token 路径，防止旧 `/open` 路由绕过。
- 已发出的 Jitsi JWT 在自然过期前可能仍有效；禁用即时生效的边界是新 API/token 操作立即拒绝。管理员禁用用户时撤销业务会话，但不主动断开已建立的 Jitsi 连接；这是明确接受的剩余风险。

## 注册、审批和管理流程

1. 注册提交账号、密码、英文名、中文名；服务器校验规范化账号唯一、强度/长度和字段必填，创建 PENDING 用户。
2. PENDING 用户不能登录；登录界面给出明确“等待审批”反馈但不泄露账号是否存在的其他敏感状态。REJECTED 用户不能登录。
3. ADMIN 可批准或拒绝 PENDING 用户；可直接添加 APPROVED 用户（是否需要首登改密由实现计划明确，默认建议一次性随机密码/管理员设临时密码并强制修改）。
4. ADMIN 可禁用或重新启用用户。禁用后撤销会话，之后的会议请求和新 Jitsi token 全部被拒绝。
5. 管理员操作记录操作者、目标、动作、时间；不能记录凭证或完整 token。

## PostgreSQL 与数据迁移

- 删除 SQLite JDBC driver 作为生产运行依赖，添加 PostgreSQL JDBC driver；从 SQLite-specific schema/init 和 TypeHandler 解耦为 PostgreSQL 兼容迁移机制（建议 Flyway，需在实现计划确认并锁版本）。禁止由 Spring `schema.sql` 静默吞掉 DDL 错误。
- PostgreSQL schema 覆盖所有现有实体与约束：meeting、meeting_creator_recovery、host_transfer_operation、meeting_host_authority、creator_host_reclaim、host_transfer_recovery_audit、meeting_banner，以及新增 user/session/admin-audit 表。梳理 SQLite TEXT 时间、INTEGER 布尔/epoch、CHECK/索引和唯一约束到 PostgreSQL 明确类型；保证 MyBatis 参数/返回映射一致。
- SQLite 历史业务数据导入已从当前范围移除；不执行导出、导入、旧会议归属映射或切换演练。未来重新提出迁移需求时须另行确认目标、范围及授权。
- PostgreSQL schema 与新业务数据验收不包含旧 SQLite 迁移核验；不进行数据库切换演练。
- `BANNER_LOGO_DIRECTORY` 单独保留并确认其持久化 mount；文件不因关系数据库迁移丢失。数据库事务无法涵盖文件系统，迁移/回滚文档要标注两类数据的协调方式。

## 管理 UI

- `jitsi-meet-web` 增加注册、登录、审批等待/拒绝状态页面与 `/admin` 布局。
- 管理区至少提供用户列表（账号、英文名、中文名、状态、创建/审批时间）、待审批筛选、批准/拒绝、直接添加、禁用/重新启用；管理操作显示二次确认与结果。
- 路由守卫只改善体验；服务端始终执行鉴权。会话过期/禁用统一清会话并跳转登录，401/403 不回退本地缓存进行会议操作。
- 不将密码、会话 ID、Jitsi JWT持久化到浏览器存储或日志。UI 需可访问性、表单校验、重复提交防护与清楚的待审批状态反馈。

## 首管理员初始化

- 通过仅部署人员可访问的环境配置提供首个管理员账号和一次性初始化密码/秘密；应用首次启动在事务中创建管理员并立即要求登录后修改密码。不能把值写入版本库、镜像、前端、启动日志或 SQL 种子文件。
- 初始化必须幂等：数据库已有管理员时不重置/覆盖其口令；缺少必需安全值时生产环境启动失败，不以默认口令继续运行。运行完可清除一次性初始化秘密。
- 环境变量命名、密码重置/首次改密机制、容器 secret 供应方式由实现计划结合当前部署链确认；不要把现有 `JWT_APP_SECRET` 当管理员密码。

## 安全威胁与控制

| 威胁 | 必需控制 |
|---|---|
| 匿名/旧客户端直接调用公开会议 API | 对照全路由矩阵逐条默认拒绝；集成测试验证未认证全部受保护接口均 401。 |
| 待审批/禁用用户绕过前端或重用会话 | 服务端每次请求校验账号状态；禁用时撤销会话；测试旧会话与历史调用。 |
| 自助管理员提权 | 注册 DTO 不接受 role/status；唯一管理员初始化只走受保护配置；管理员路由做服务端 ADMIN 检查。 |
| 密码泄露、撞库/暴力尝试 | 自适应哈希、最小密码策略、登录限速、统一错误响应、审计与秘密脱敏。 |
| CSRF/XSS 窃取会话或越权写 | HttpOnly/Secure/SameSite cookie、CSRF token/校验、CSP/输出编码、严格 CORS。 |
| JWT 算法/claims 混淆或主持人提权 | 服务端固定算法和 room/domain/aud/exp；按数据库授权构造身份与角色；Prosody 合同测试。 |
| SQLite 到 PostgreSQL 数据损坏/遗漏 | 备份、显式导入、逐表计数/校验、业务 API 回归、失败不切流量。 |
| 管理员滥用或不可追责 | 追加式审计；限制敏感数据；记录操作者/目标/时间，不记录口令/token。 |

## 测试与验收

### 服务单体回归

- API 单元/集成：密码哈希；账号规范化与唯一冲突；注册默认 PENDING；PENDING/REJECTED/DISABLED 登录拒绝；批准用户可登录；非 ADMIN 管理端 403；管理员审批/拒绝/创建/禁用/启用；禁用撤销既有会话；CSRF/CORS/rate-limit 关键规则；配置缺失 fail-fast。
- API 安全矩阵：所有现有会议读写、主持人/参会人 token、join-check、banner/logo、内部 lifecycle/host-role 路由分别覆盖匿名、普通启用用户、PENDING、DISABLED、ADMIN，并验证 creatorId/角色不可由客户端伪造。
- PostgreSQL 集成：Flyway 从空库执行；时间/布尔/索引/约束；全套 DAO/Mapper CRUD。不包含 SQLite 导入测试。
- Web：注册校验和待审批提示、登录/登出、管理员路由、审批/创建/禁用/启用、会话失效处理、API 401/403 时不走本地缓存；既有会议 UI 在登录后回归。
- Prosody/Jitsi 集成契约：有效普通用户 token 以 participant 身份通过；授权主持人以 owner/moderator 通过；PENDING/DISABLED/伪造角色 token 不签发或被拒；域、app ID、secret 的配置契约一致但测试日志不得泄露值。

### 联合验收

1. 新用户注册 → 未批准登录失败 → 管理员批准 → 登录成功。
2. 用户创建/预约会议、主持人获取 token、参会者入会；核对 JWT 角色与 Prosody 验证结果。
3. 管理员禁用该用户 → 已有业务会话后续请求拒绝、新会议 token 无法签发；重新启用后按策略重新登录恢复。
4. 至少两名已审批用户在真实浏览器入会；再按环境和设备可用性验证双向媒体、JVB 选择、重连、退出。没有浏览器/媒体设备时标为未验收，不以服务健康替代。
5. 本次不迁移 SQLite 旧数据，不执行 SQLite 切换或回滚演练。

## 部署、兼容与回滚

- 这是 API+Web+PostgreSQL 的跨项目改造，部署需同步更新 API image、Web 静态资源与 PostgreSQL 服务/配置；当前生产实例此前使用 SQLite，schema 迁移和窗口需独立批准。不得在本设计阶段连接生产执行。
- API 与 Web 仓库分别测试/发布，部署 manifest 必须锁定互相兼容的版本；新旧 Web/API 的会话协议不兼容时使用维护窗口或明确兼容策略。
- 回滚保留 SQLite 原始只读备份、旧 API image digest、旧 Web 资源和切换记录。回滚应用需恢复旧 API+SQLite 配置；PostgreSQL 新写入如何处理/是否允许回退必须在切换前决定，不能默认双向转换。
- 首管理员 secret、Jitsi app secret、会话签名/存储 secret 分别管理，不能复用同一 secret；不将任何生产真实值写入设计、测试输出或工件。

## 待实现者决定（在工程计划中落定，不改变已确认产品行为）

- 会话存储具体实现（PostgreSQL 表或 Spring Session JDBC）、会话有效期与并发会话策略。
- 用户名允许字符、大小写规则、最大长度；密码最小长度与密码轮换策略。
- 用户直接添加时临时密码/首登强制改密的安全交互。
- 数据迁移工具的打包形式、冻结写入窗口，以及切换后回退期间 PostgreSQL 新写入的处理策略。
- 已确认：用户进入正在进行的会议后被管理员禁用时，只撤销业务会话并阻止后续 API/新 token，不主动断开现有 Jitsi/XMPP 会话。
- 真实邮件通知不在本次范围；注册用户通过登录页查询待审批状态。

## 实施范围建议

1. API：PostgreSQL 兼容 schema/迁移、数据访问改造、用户/会话/管理 API、全路由认证授权、会议 token 绑定用户状态、单体测试。
2. SQLite 旧数据：不迁移、不导入、不执行切换。
3. Web：注册/登录/待审批、账号资料、管理员 `/admin` 用户管理、会议 API 鉴权接入和原功能回归。
4. 联合环境：API、Web、PostgreSQL、Prosody 契约及真实浏览器会议验收。

设计审批后再编写逐步工程计划；未经批准不开始实现或生产操作。
