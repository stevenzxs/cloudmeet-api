# CloudMeet 原生客户端登录与同账号会议替换设计

**状态：** Proposed（已同意先做 Android 原生账号登录；本修订稿待确认；会议替换为独立后续阶段）  
**日期：** 2026-12-02  
**协调仓库：** `jitsi-meet-api`  
**涉及仓库：** `jitsi-meet-api`、`jitsi-android`、`jitsi-meet-web`、`jitsi-meet-electron`、Prosody 插件及其部署配置

## 问题与已确认行为

Android 需要 CloudMeet 账号登录，但登录后继续使用现有原生界面，而不是加载 Web 登录页。所有客户端认证为同一 CloudMeet 用户；多端登录态可并存。限制只作用于会议：同一 CloudMeet 用户在同一房间至多有一个活跃参会客户端，后加入者替换先加入者；其它房间和账号登录态不受影响。

当前 Web 登录调用 `/mapi/auth/login`，通过 `HttpOnly` `CM_SESSION` Cookie 维持会话；API 的 `AuthService` 当前在同一 Cookie 会话再次登录时撤销该会话并新建会话。API 的 `JitsiTokenService` 已能签发包含 `context.user.id` 的主持人 JWT，但该身份是基于房间主持人密钥生成的身份，不是账号身份。Android 现有 `LoginDialog` 是 XMPP/Jitsi 会议认证，不是 CloudMeet 账号登录。Prosody 部署插件已有内部 kick 端点和加入访问检查，但尚未验证它们能否以不可伪造的 CloudMeet 用户身份，原子化地替换旧占位者。

**Stage 0 证据补充（2026-12-02）：** Jitsi 上游已有 `mod_muc_flip`，它在 MUC session context 匹配同一 user ID，并在新 occupant joined hook 转移 affiliation/主持角色、踢除旧 occupant；该模块要求入会 presence 携带 `<flip_device/>` 和 JWT feature `flip=true`，并会绕过 MUC 密码/lobby，不能作为普通的无约束账号开关。deploy-local 源 compose 设置 `XMPP_MUC_MODULES=muc_host_transfer`；本机现存 CloudMeet Prosody 容器实际生成配置也未加载 `muc_flip`，尽管镜像包含该 Lua 文件。该容器 `prosodyctl check config` 通过，但启动日志报告 `muc_lobby_rooms` 缺 `cjson.safe`，`prosodyctl shell` 无法连接；不能用它证明运行时模块状态。另一个本地 `cloudmeet-local/prosody-core:dev` 缺 `lfs`，`prosodyctl about` 无法运行，且不是已验证等价的上游测试基础镜像。Web/Electron/Android 源码未发现发送该扩展；上游 `mod_muc_flip_spec.js` **8 passing (2m)**。临时 probes 中，HS256 签名 JWT 同身份顺序替换通过（**1 passing, 11s**）；现有 occupant 后两个同身份竞争 join 5/5 轮最终观察一个竞争者幸存（**5 passing, 29s**；只是单 Prosody 单 harness 有限排程观察，不构成原子性保证）；以及现有 JWT occupant 完成一次 XEP-0198 abrupt drop/resume 后，第三端同身份 flip 成功、旧端收到 unavailable（**1 passing, 12s**）。首次 reconnect probe 忘记调高测试房间 occupant cap，返回 `service-unavailable`；修正临时测试房间配置后重跑通过。所有临时 probe 已删除。未测 resume 失败/身份变化、多 worker、分布式故障和网络重试；测试 secret 与上游 Prosody 镜像并非 CloudMeet 目标服务。详见配套实施计划“阶段 0 回填”。因此上游机制、harness 级签名 JWT、有限竞争排程与一次正常 reconnect 路径已有证据，但目标部署、权限隔离与可靠并发语义仍未证实，不满足阶段准入门槛。

## 目标与非目标

### 目标

- Android 提供原生登录、会话恢复、退出和受保护 API 请求；原有欢迎页/会议 UI 保持原生。
- 新增移动会话不撤销现存 Web/Electron 会话；logout 只撤销当前客户端会话。
- 后续会议替换阶段中，Web、Electron、Android 入会 JWT 使用相同、稳定且服务端确认的 CloudMeet 用户 ID。
- 后续会议替换阶段中，会议侧按 `(room, CloudMeet user ID)` 限制一个活跃占位者，并在后加入者完成授权后移除旧占位者。
- 未认证用户/游客现有能力、主持人权限和会议密码校验不被意外扩大或绕过。

### 非目标

- 将浏览器 `CM_SESSION` Cookie 复制到 Android，或在 Android 使用 WebView 登录。
- 限制用户同时登录的设备数，或因会议替换而注销其它端账号。
- 让客户端持有 Jitsi 签名密钥或直接对其他参会者执行踢人。
- 在未经验证前承诺只依赖客户端 `participants/join` 上报实现强一致替换。

## 约束与术语

- **账号身份**：`UserAccount.id`（UUID）等不可变的服务端用户标识；不得使用显示名、账号文本或客户端提交的 `participantId` 作为授权身份。
- **客户端会话**：API 服务端可单独撤销的移动端 opaque bearer credential；与浏览器 Cookie 会话并存，不复用 Cookie 值。
- **会议占位者**：Prosody MUC 中经验证的 JWT 身份及对应 occupant/resource；必须由服务端签名 JWT 映射，客户端不能指定他人 occupant。
- **替换**：服务端/会议侧拒绝旧会话继续保持同房间身份，并允许新授权 occupant 完成入会；不改变用户账号会话。
- 既有 Web/Electron 的无账号/匿名参与方式是否继续允许，必须保留现状，除非产品另行批准改变。

## 提议方案

### 1. 原生 Android 客户端会话

第一阶段在 API 建立单独的移动端凭据契约：登录验证沿用现有账号状态、密码策略和限流；成功返回用户 profile 与高熵、不可预测、可服务端撤销的移动端 session credential。Android 使用操作系统安全存储保存凭据，通过 `Authorization: Bearer` 访问受保护 API，凭据不写入 Redux 持久状态、日志或普通偏好设置。`/auth/me` 和 logout 必须能识别并仅作用于对应的移动凭据。普通 Web 登录继续使用 HttpOnly Cookie；两类会话各自独立，可同账号并存。第一阶段冻结 endpoint/响应、会话 TTL 和 Android secure-storage 选择。

移动会话采用 opaque 随机值并由服务端存储/校验；是否使用一次性 refresh token 轮换，不在设计阶段虚构成已有能力。首期至少要有明确 TTL、单会话撤销、账号禁用即时失效、传输 TLS、重放风险控制及移动端安全存储。若实现 refresh token 轮换，需定义并测试复用检测和令牌族撤销。

### 2. 后续阶段：会议身份与替换

第一阶段不改变会议身份或入会路径；Android 现有匿名/访客会议入口保持工作，账号登录只控制 CloudMeet 账号能力。后续会议身份阶段再由 API 对通过 CloudMeet 认证且获准入会的用户签发普通参会 JWT，JWT 的 `context.user.id` 必须是 `UserAccount.id` 的稳定编码；room 必须由服务器从已验证请求路径/会议记录绑定。主持人 JWT 保留既有主持人授权，普通账号 JWT 不得升为 moderator。Web/Electron 与 Android 后续统一账号会议令牌契约，并保持既有主持人 token 兼容。

优先验证 Prosody 是否能在 MUC 入会边界读取已经验证的 Jitsi context user ID、查找同房间旧 occupant，并以 Prosody 权限安全移除旧 occupant。现有上游 `mod_muc_flip` 是可供验证的原型，不等于 CloudMeet 生产部署能力：启用它还会绕过密码/lobby并转移 affiliation；必须为 CloudMeet 账号 token 明确受限的权限语义。替换要考虑资源同时入场的竞态：同账号并发两次 join 时最终只能有一个 occupant，不能由未认证 HTTP 客户端或伪造 user ID 触发 kick。现有源码通过共享 room data 暂存待替换 nick，但缺少并发安全证据。**后续替换阶段未准入。** 目标部署、真实签名 JWT、权限边界及并发/重连/跨房间验证必须在实现替换前完成，但不阻断第一阶段 Android 登录。若 Prosody 无法提供足够的信任/原子性，再评估受信 API 协调器；内部 kick 凭据不得下发客户端，故障与重试语义在该阶段另行定稿。

### 3. 第一阶段 Android 产品流程

- 应用启动/进入欢迎页时恢复移动会话并请求 `/auth/me`；有效则显示现有原生首页，失效则显示原生 CloudMeet 登录屏。
- 登录成功后回到原生首页；未认证时保留现有游客/匿名会议能力，需账号认证的 CloudMeet API 仍要求登录。
- API 返回未授权时清理失效凭据并回到登录流程；主动 logout 只撤销移动会话。
- 会议信息和会议认证 UI 不与现有 XMPP `LoginDialog` 混用。

## 第一阶段系统交互图

```mermaid
sequenceDiagram
    actor U as 用户
    participant A as Android 原生客户端
    participant API as CloudMeet API
    participant DB as 用户/会话存储

    U->>A: 输入账号密码
    A->>API: POST 原生登录（待冻结契约）
    API->>DB: 验证账号并创建独立移动会话
    DB-->>API: 用户 ID + session
    API-->>A: profile + opaque credential
    Note over W,DB: 浏览器 CM_SESSION 与移动会话独立并存
    Note over A,API: 登录阶段不改变会议 JWT 或 MUC 入会路径
    Note over A,DB: Web Cookie 与移动会话独立并存
```

## API 与组件边界（提议，不是现成接口）

| 边界 | 责任 | 不变量 |
|---|---|---|
| API 移动认证适配器 | 原生登录、me、当前会话 logout；与 Cookie 会话隔离 | 不撤销同账号其他会话；账号禁用后不能继续认证 |
| Android auth/session 层 | 原生表单、凭据安全存储、请求注入、失效恢复 | 会议认证和账号认证分开；不记录密钥 |
| 后续 API 会议 token 服务 | 基于认证 principal 签发普通参会 JWT | 服务端决定 room/user ID/权限；绝不接受客户端指定 user ID |
| 后续 Prosody 入会替换边界 | 校验 Jitsi 身份并替换同房间重复账号 occupant | 无权实体不能驱逐 occupant；并发加入最终至多一个 |
| Android 会议行为（阶段一） | 保持既有会议认证和入会路径 | 不改变游客、主持人或会议密码语义 |
| 后续 Web/Electron 适配 | 使用已有浏览器 Cookie 会话获取账号会议身份 | Cookie 不被导出；主持人权限和游客行为兼容 |

API 草案（须由第一阶段的安全与兼容性验证冻结）：移动端登录/当前用户/当前会话退出使用独立的 `/auth/mobile/*` 路由。普通参会 token endpoint 与替换属于后续阶段。不要把当前 `/participants/join`（客户端上报会议加入事件）视为授权或占位者登记接口，也不要以该上报完成踢人。

## 替代方案

### A. 分阶段：先原生 Android 会话，再统一会议身份与替换（推荐）

- 优点：先交付独立可验收的原生登录，不将 Prosody 竞态验证设为登录前置；保持 Web Cookie 和现有会议行为。
- 缺点：第一阶段尚不实现跨端同账号会议替换；后续仍需统一各端身份并验证会议层安全。
- 决策：先做 API 移动会话与 Android 原生登录/API 接入，设备替换作为独立后续里程碑。

### B. Android WebView/系统浏览器登录并共享网站 Cookie

- 优点：可复用现有登录表单/API，短期 UI 重用多。
- 缺点：用户已明确不接受网页套壳；Cookie 与 CSRF 跨端管理复杂；仍不能解决同房间账号替换。
- 决策：拒绝。

### C. 只在 Android 本地登录，客户端直接请求内部 kick 或自行退出旧端

- 优点：看似可缩小 API/Prosody 修改。
- 缺点：客户端可伪造身份/驱逐他人，竞态与版本差异导致策略失配；不满足可信强制规则。
- 决策：拒绝。

### D. 一次性交付登录、跨端身份与会议替换

- 优点：单次交付覆盖全部目标。
- 缺点：范围和回归风险大，Android 登录被 Prosody 安全/并发验证绑定阻塞。
- 决策：不采用；分阶段交付且清楚标记能力边界。

## 安全、失败模式与风险缓解

| 风险 | 严重度 | 缓解/验证 |
|---|---|---|
| 客户端伪造稳定用户 ID 并驱逐受害者 | Critical | ID 仅从 API 已认证 principal 写入签名 JWT；Prosody 只信任验证后 context；负向集成测试 |
| 移动 credential 泄露或被日志采集 | High | 高熵 opaque token、TLS、安全存储、日志脱敏、当前会话单独撤销；Android 存储/日志测试 |
| 同一用户并发 join 导致两端都留下或都被踢 | High | 在真实 Prosody/Jicofo 环境验证序列化/竞态；定义胜者与重试语义；并发集成测试 |
| Web/Electron 现有主持人或游客入会回归 | High | 先盘点所有入会 JWT 与访客路径；保持角色 claims；跨端回归矩阵 |
| 服务端移动 session 改动意外改变 Web 会话撤销 | High | 单独 credential 类型/查找路径；回归测试证明 Cookie 登录和 logout 原行为不变 |
| 旧账号资料变化造成身份碰撞/漂移 | Medium | UUID 为唯一身份，不用名称/账号作 key；迁移和旧 JWT 有界兼容策略 |
| Prosody hook 缺少可信入会事件/驱逐 API | High | 阶段 1 原型与源码核对；不通过则暂停替换实现，先单独评审替代架构 |
| 替换失败造成误以为已加入 | Medium | 显示明确失败/重试状态；服务端与客户端埋点区分授权失败、旧 occupant 清除失败、网络故障 |

## 分阶段验证门槛与成功指标

本设计在每个阶段验证后更新配套总计划文件 `docs/superpowers/plans/2026-12-02-cloudmeet-native-mobile-auth-and-meeting-replacement.md`，记录证据、未通过项、调整后的边界和下一阶段准入条件。禁止跳过失败门槛直接进入跨端实现。

| 阶段 | 可验证结果 | 准入门槛 |
|---|---|---|
| 0. 现状/会议侧 spike | **已完成有限上游验证；目标部署、安全与并发尚未验证**，证据见配套计划 | 不阻断 Android 登录；替换阶段准入仍需完成目标部署和权限策略验证 |
| 1. Android 账号会话与原生登录 | API 测试覆盖多会话并存、logout 隔离、账号状态；Android 测试覆盖恢复、失效、退出 | 原生登录可用；Web Cookie 不变；游客、主持人和既有会议路径回归通过 |
| 2. 账号会议身份与设备替换 | 统一 API JWT、客户端适配和 Prosody 替换；覆盖权限、不同账号/房间、并发和重连 | 满足原始替换规则且故障语义明确；未达成则不启用替换 |
| 3. 跨端验收 | Web/Electron/Android 登录态和会议回归 | 多端会话互不注销；若阶段 2 完成，同房间替换正常 |

## 测试矩阵（验收）

1. 同账号 Web 登录后 Android 登录：两端账号会话都有效；反向顺序同样成立。
2. A、B 同账号同房间先后入会：B 完成授权入会后 A 离开会议；两端账号登录态仍有效。
3. 同账号不同房间、不同账号同房间：互不踢出。
4. 同房间同账号两次近同时入会：最终只留下一个；不会因竞态清空双方，胜者/失败者反馈确定。
5. 未认证、被禁用、未批准账号、伪造 `user.id`、错误 room JWT：不能驱逐或冒充现有参会者。
6. 当前移动端 logout 不撤销 Web/Electron 或其它移动会话；账号禁用则所有会话都不能再请求新 token。
7. Web/Electron 原主持人签发、主持人权限、会议密码、访客/匿名会议行为不回归。
8. Android 凭据不存在、损坏、过期、服务端不可达、登录限流：不崩溃、不误进受保护业务；可恢复。

## 第一阶段实现前需冻结的问题

1. 移动会话首期 TTL、服务端撤销和是否需要 refresh；不得臆造现有 refresh 能力。
2. Android 登录后哪些 API 需账号认证，哪些访客会议能力维持匿名；建议不改变现有会议入会策略。
3. Android 是否需要注册 UI？当前范围仅覆盖已有账号登录。

Web/Electron 普通会议身份、Prosody flip 权限、并发胜者和重连语义留待替换阶段冻结，不是 Android 登录准入条件。

## 范围与追溯

| 需求 | 设计元素 | 主要验证位置 |
|---|---|---|
| Android 原生登录后保留现有界面 | Android auth/session 层 + 原生入口门禁 | Android auth/state/导航测试及设备验收 |
| 多端同账号登录态并存 | API 独立移动 session 与 Cookie session | API AuthController/AuthService/session 集成测试 |
| 当前客户端 logout 隔离 | 按 credential/session ID 撤销 | API 会话生命周期测试 + 跨端验收 |
| 同房间后加入者替换先加入者（后续阶段） | 账号 JWT 身份 + Prosody MUC 替换 | Prosody 集成/并发测试，跨客户端 E2E |
| 其他会议和账号不受影响（后续阶段） | 替换 key 为 `(room, userId)` | Prosody 多房间/不同用户负向测试 |
| 权限不升级 | 第一阶段不更改会议权限；后续分离 moderator 与普通 user token | API JWT claims 单测 + 各端回归 |

## 设计完成标准

- 第一阶段 API 移动会话与 Android 原生登录设计获批，且会话隔离和既有会议行为回归测试通过。
- 设备替换开始前，API 与 Prosody 信任边界、并发策略和错误响应被测试固定；不接受客户端提交 participantId 作为可信身份。
- 每阶段验收结果写回总计划后才进入下一阶段；所有矩阵条目有明确自动化/手动责任人和证据。
- `Android` 使用原生 UI 与系统安全存储；浏览器 Cookie 策略未被削弱；会议替换单独验收，不作为登录阶段完成条件。
