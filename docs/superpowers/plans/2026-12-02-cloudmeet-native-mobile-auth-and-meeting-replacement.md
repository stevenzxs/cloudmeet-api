# CloudMeet 原生移动登录与会议替换实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use `subagent-driven-development` (recommended) or `executing-plans` to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 第一阶段为 Android 提供原生 CloudMeet 账号登录与受保护 API 会话，同时保持 Web/Electron 会话并存及既有会议行为；同房间设备替换作为后续独立阶段。

**Architecture:** 阶段一 Android 使用 API 独立签发、可撤销的移动端会话凭据；Web/Electron 保持 Cookie 会话，Android 继续沿用现有会议身份与入会路径。后续阶段再统一账号会议 JWT 并实现 Prosody 替换。阶段 0 的未决 Prosody 验证阻断替换阶段，不阻断独立的移动登录。

**Tech Stack:** Spring Boot / Java（`jitsi-meet-api`）、React Native / TypeScript（`jitsi-android`）、现有 CloudMeet Vue/Web 与 Electron 客户端、Prosody Lua 插件与部署配置、JUnit、Jest/现有测试、真实/容器化 Jitsi 集成环境（按仓库实际配置确认）。

**Spec:** `docs/superpowers/specs/2026-12-02-cloudmeet-native-mobile-auth-and-meeting-replacement-design.md`

## Global Constraints

- Web Cookie 继续为 HttpOnly `CM_SESSION`；Android 不复制 Cookie、不使用 WebView 登录。
- 移动端 logout 只撤销当前移动会话；新增登录不撤销其它 Web/Electron/Android 会话。
- 账号身份来自 API 认证 principal；客户端不得提交或决定签名 JWT 的 user ID、room、moderator 权限。
- 会议替换属于后续阶段；第一阶段不改变既有会议 occupant、游客/匿名、主持人、密码/lobby 行为。
- 每阶段验证后必须将证据和决策更新到本总计划及设计状态；阶段 0 未决项只阻断依赖它们的替换工作。
- 不改动与任务无关的工作区文件；Android 仓库现存 `.gitignore` 修改须保留且不得混入本功能提交。

## Review Focus

- 同账号两个设备并发登录/退出时会话是否隔离？测试：移动会话 login/logout 与 Cookie session 并存、仅撤销当前移动会话。
- 恶意客户端能否伪造 `user.id`、room 或 moderator 并踢人/升权？测试：伪造 claims、错误 room 和普通 token moderator 负向用例。
- MUC 同时入场和旧 participant 重连会不会留双份或踢空房？测试：真实 Prosody 并发 join、重连和失败注入。
- 现有匿名/访客/主持人会议路径是否被登录门禁错误改变？测试：Web/Electron/Android 兼容矩阵。
- Android 的存储损坏、离线、服务端撤销、账号禁用是否安全失败且可恢复？测试：启动恢复、API 401/403、网络失败和安全存储读写失败。

---

## 执行与计划回填约定

每完成一个阶段的验证，必须更新本计划中的阶段状态、命令/环境、测试结果、证据链接或日志位置、缺陷和风险、批准继续与否。验证失败时先修订设计/计划或停工，不将未验证假设继续传递给后续阶段。多个仓库分别提交；不要把协调计划误当作跨仓库单一原子提交。每阶段代码完成后由用户确认是否进入下一阶段，除非用户另行明确授权连续实施。

### 阶段 0：现状盘点与 Prosody 技术可行性（阻断门）

**目的：** 证明稳定账号身份确实能到达 Prosody 入场逻辑，并确定安全替换位置、权限和竞态语义。

**涉及位置（先读再定改动）：**
- `jitsi-meet-api/src/main/java/com/jitsimeet/api/service/JitsiTokenService.java`
- `jitsi-meet-api/src/main/java/com/jitsimeet/api/controller/MeetingController.java`
- `jitsi-meet-api/src/main/java/com/jitsimeet/api/auth/SessionAuthenticationFilter.java`
- `jitsi-meet-web/src/components/MeetingStage.vue` 与 `src/api/meetingApi.ts`
- `jitsi-meet-electron/src/main.js` 及 Electron meeting renderer/token 调用位置
- `jitsi-android/react/features/welcome/components/WelcomePage.native.tsx`、meeting URL/token 流程
- `deploy-local/prosody/jitsi-plugins/mod_muc_kick_participant.lua`、`mod_muc_auth_ban.lua`、相关部署配置

- [ ] 梳理每个客户端游客、普通参会者和主持人的 JWT/匿名入会路径，记录实际 API、principal 与角色来源；以代码位置/测试证据更新本计划。
- [ ] 在目标 Prosody/Jitsi 版本验证入会事件可读取已验签 `context.user.id`，并能安全定位同房间旧 occupant；不得用客户端上报的 `participantId` 代替身份验证。
- [ ] 验证服务端/Prosody 驱逐权限边界、同账号并发 join、旧端自动重连及替换失败策略；覆盖同一账号不同房间和不同账号同房间。
- [ ] 做一次威胁检查：确认客户端无内部 kick 凭据、无任意 occupant 驱逐能力，JWT claims 中 user/room 不可由客户端控制。
- [ ] **阶段门：** 将发现、测试输出、可行/不可行决定及需要调整的设计写回本计划与设计文档；不可行时停止后续阶段，先提交备选架构给用户评审。

**阶段 0 回填（2026-12-02）：** 状态 `已完成源码盘点；运行时/并发验证未完成，阻断`。

- **API 认证与身份：** `SessionAuthenticationFilter`（`jitsi-meet-api/src/main/java/com/jitsimeet/api/auth/SessionAuthenticationFilter.java:20-27`）只读取 `CM_SESSION` Cookie 并把 profile 放入 SecurityContext；当前未见 Bearer/mobile credential 分支。`CurrentUser.requireApproved()` 从 `UserProfileResponse.id`（账号 UUID）构造当前账号。`AuthService.login()` 只有传入相同用户的 existing session 时撤销该 session（`AuthService.java:25-39`）；session repository 按 session hash 存储。`JitsiTokenService` 目前签发主持人 JWT：user id 为 `host-v1-` + HMAC(room, hostKey)，`moderator=true`、`affiliation=owner`（`JitsiTokenService.java:41-67,80-97`），不是 CloudMeet 账号身份。`MeetingController` 的 `join-check` 与 `participants/join` 要求已批准用户；`host-token` 以当前用户和房间主持人密钥签发 token（`MeetingController.java:144-179`、`MeetingService.java:192-245`）。`participants/join` 仅更新会议状态，不是 Prosody occupant 授权/登记通道。
- **客户端入会路径：** Web `MeetingStage.vue:533-585` 仅在存在 `hostKey` 时取 `host-token`，否则无 JWT 加入；Web host-token API 提交 hostKey/displayName（`jitsi-meet-web/src/api/hostTokenApi.ts:14-27`）。Electron 主进程 invite 只将 room、displayName、password、可选 hostKey 传给 Web meeting window（`jitsi-meet-electron/src/renderer.js:960-984`），没有独立普通账号 JWT 入会路径证据。Android `cloudmeet/meetingService.ts:144-192` 先调用 `join-check`，无 hostKey 时直接返回无 JWT 会议 URL；有 key 时请求主持人 token。现有 `WelcomePage.native.tsx` 通过 `appNavigate(url)` 保持原生导航。未登录匿名入会是现状路径；普通 CloudMeet 账号会议身份尚无统一 JWT。
- **Prosody 身份与能力：** 上游 Jitsi `resources/prosody-plugins/mod_muc_flip.lua` 使用 `event.origin.jitsi_meet_context_user.id` 匹配同一 MUC occupant 的 session context；`mod_auth_token.lua` 明确保留 `jitsi_meet_context_user` 与 features（字段白名单及 stream resume 复制），因此“已验签 JWT context 可被 MUC 模块读取”有源码证据。上游 `tests/prosody/mod_muc_flip_spec.js` 覆盖通过 test observer 注入 session context 的顺序替换、guest/flip=false/无旧 occupant 拒绝、主持人角色转移与 lobby；但这是模块级真实 Prosody Docker harness，不是 CloudMeet 生产镜像或真实 JWT 全链路证据。测试文件没有并发 join、旧端重连、跨房间/不同账号替换矩阵。
- **部署和调用缺口：** 部署源仓库为 `jitsi-meet-prosody`；Prosody 模板 MUC `modules_enabled` 只固定加载 `muc_hide_all`、`muc_meeting_id`、`muc_jwt_owner` 等，并通过 `XMPP_MUC_MODULES` 扩展（`docker/prosody/rootfs/defaults/conf.d/jitsi-meet.cfg.lua:331-340`）。deploy-local 源 `compose.yaml:80` 设置 `XMPP_MUC_MODULES: muc_host_transfer`，未启用 `muc_flip`；本机现存 `cloudmeet-local/prosody:dev` 容器 `/run/prosody/config/conf.d/jitsi-meet.cfg.lua` 的实际 MUC `modules_enabled` 包含 `token_verification`，不含 `muc_flip`，guest 配置仍 `allow_empty_token=true`。镜像 `/prosody-plugins/` 虽包含 `mod_muc_flip.lua`，但这仅证明文件打包，不证明加载。该容器 `prosodyctl check config` 退出 0，但日志显示 `muc_lobby_rooms` 加载因找不到 `cjson.safe` 而报错；`prosodyctl shell` 返回无法连接，故不能从该容器证明运行时模块状态或完成真实 JWT→MUC 探针。上游测试配置显式加载 `muc_flip`（`jitsi-meet/tests/prosody/docker/cfg/conference.cfg.lua:12-21`）。Android、Web、Electron 源码均未发现 `flip_device` 发送逻辑。
- **安全/并发限制：** `mod_muc_flip` 要求新入会 presence 携带 `<flip_device/>` 且已验签 token 的 `context.features.flip` 为 true；满足时它会赋予新端 member affiliation、绕过房间密码/lobby，并把旧 occupant 的 affiliation/主持角色转移后踢除（`mod_muc_flip.lua:57-95,117-159`）。故该 feature 不是无副作用的普通客户端 flag；不能在未限定 CloudMeet 账号身份、会议权限、密码/lobby语义前开放。插件用共享 `room._data.flip_participant_nick` / `kicked_participant_nick` 暂存一次替换对，没有源码或上游测试证明同 room 并发 join 的序列化/原子语义。额外临时并发 probe 在上游测试 harness 中以现有 occupant + 两个同时发起的替换 join 进行 5 轮观察：每轮两个 join 请求均 fulfilled，原 occupant 被踢，两个竞争者都曾被 observer 看见入房，随后恰有其中一个收到 unavailable（每轮 `replacementKicked:[true,false]`）；5/5 最终观测为一个竞争者幸存。这只描述该单进程/harness 下这组排程的有限观察，不证明跨时序原子性，未覆盖多 worker、分布式部署、网络丢包、hook error 或失败重试；不得据此解除并发准入门槛。旧端 MUC occupant nick 与 CloudMeet 账号 UUID 的映射仍需确认失败/重试时不误踢。
- **探针执行：** 测试目录执行 `npm ci` 安装 450 packages；npm 报告 22 vulnerabilities（1 low、10 moderate、10 high、1 critical），没有运行 audit fix。Docker Hub 恢复后成功拉取 `prosodyim/prosody:13.0`（digest `sha256:12bc0b9b5ff8e2198557e53c7261dce90728557ecf0f1906c4eea3869a6bee44`），`npm run test:one -- mod_muc_flip_spec.js` **8 passing (2m)**，覆盖 guest/flip-disabled/无旧 occupant 的标记剥除、同用户新设备踢旧端、被踢 presence 标记、主持人角色转移及 lobby 交互。随后运行临时 Mocha probe（均未修改 tracked tests，运行后删除）：(a) 两个独立连接使用 HS256 签名 JWT 声明相同 `context.user.id` 和 `flip=true`，第二端发送 `<flip_device/>` 后第一端收到 `type=unavailable`，**1 passing (11s)**；(b) 已有 occupant + 两个并发同身份 flip join，5 轮均观察到两个 join fulfilled、原 occupant 被踢、两个竞争者都曾被广播入房，随后恰一个竞争者收到 unavailable（每轮 `replacementKicked:[true,false]`），单 harness 最终观察为一个幸存者，**5 passing (29s)**；(c) 现有 occupant 的客户端执行 XEP-0198 abrupt drop/resume（使用相同签名 JWT 和 `previd`），resume 完成后第三端以相同身份 flip，旧 occupant 收到 unavailable，**1 passing (12s)**。首次 (c) 探针因忘记将 observer 计入房间 occupant cap 得到 `service-unavailable`，修正仅限探针房间上限后重跑通过；这次失败不作为模块缺陷证据。以上证明上游测试 harness 下的顺序 token identity、有限竞争排程和一次正常 SMACKS resume→flip 路径，不构成并发原子性/异常重连保证；未覆盖丢失 resume、轮换为不同身份或不匹配 room 的 JWT、多个 worker、分布式部署、packet loss、hook error、失败重试。所有 JWT 使用测试 secret，测试镜像非 CloudMeet 目标镜像。本机 CloudMeet 容器配置未加载 `muc_flip`，Prosody shell 无法连接；真实目标 token→MUC 探针仍未完成。
- **准入决定：** 身份传播和顺序 flip 的上游机制获得源码/测试级可行性证据；完整 Stage 0 的目标部署/安全/并发项未通过，**只阻断后续会议替换阶段，不阻断 Android 登录阶段**。替换前仍需锁定 CloudMeet Prosody/Jitsi 镜像、验证真实签名 JWT、定义受限 flip 权限并证明并发/重连/跨房间语义。阶段 0 只读核验没有改产品代码；API 两份文档仍未跟踪；Android `.gitignore` 既有修改保留。

### 阶段 1：Android 原生会话与 API 契约

**前置条件：** 本阶段设计稿获批；确认已有账号登录范围、移动凭据策略及游客会议保持现状。阶段 0 的 Prosody 验证不是本阶段前置条件。

**目标仓库/候选文件：** `jitsi-meet-api/src/main/java/com/jitsimeet/api/auth/`、`controller/`、`service/JitsiTokenService.java`、配置与对应 `src/test/java`。具体文件在契约批准后确认。

- [ ] 编写 API 契约决策：独立移动 endpoint、请求/响应 schema、opaque token 保存与验证、TTL/撤销、401/403/429、CSRF/CORS 适用边界；明确 Cookie 路由兼容。
- [ ] 先写失败测试：同账号 Cookie 会话与多个移动会话共存；移动 logout 仅撤销当前 session；账号禁用/过期 session 不能认证；重复登录不撤销已有 session。
- [ ] 实现最小移动 session 认证适配，使 `/me`、受保护 endpoint 能识别明确的移动 bearer credential，同时不改变浏览器 Cookie 行为。
- [ ] 明确第一阶段不新增普通参会 JWT，不更改既有 host-token、匿名入会或会议权限路径；新增回归测试确保这些路径兼容。
- [ ] 运行 API auth、token、controller 单元/集成测试及既有完整测试命令；记录命令、结果与未覆盖风险。
- [ ] **阶段门：** 更新总计划与设计里的最终移动 API schema、credential 生命周期及安全测试证据；通过后可进入 Android 登录实现。

**阶段 1 回填：** 状态 `未开始`；API 移动会话契约：待填；测试/证据：待填；准入决定：待填。

### 阶段 2（后续）：账号会议身份与 Prosody 同房间替换

**前置条件：** 另行确认进入替换阶段；目标部署、权限边界及并发/重连准入证据通过；账号会议 JWT 契约单独设计并获批。

**目标仓库/候选位置：** `deploy-local/prosody/jitsi-plugins/`、Prosody 测试/镜像与部署模块配置；若代码实际归属于独立 `jitsi-meet-prosody` 仓库，先核实其 source-of-truth、构建同步规则与测试命令，不在部署副本和上游副本盲目双改。

- [ ] 为目标 Prosody hook 编写/建立集成测试 harness，先固定验证后的 user ID、room、occupant 映射和无身份访客行为。
- [ ] 实现只对有效 CloudMeet 账号 JWT 启用的重复账号策略；非账号/匿名访客按已确认的旧行为处理，主持人角色不改变替换 key。
- [ ] 实现会议侧安全替换：对 `(room, userId)` 串行化或以经验证可行的 MUC 原子机制确保并发 join 最终只留一个 occupant；禁止用户输入指定旧 occupant。
- [ ] 测试正向顺序替换、同时 join、断线重连、旧 token 重试、同账号不同房间、不同账号同房间、伪造身份、替换服务错误/超时。
- [ ] 验证 metrics/log 不输出 bearer token/完整 JWT；加入替换成功/失败/冲突计数和可关联但不含敏感凭据的诊断字段。
- [ ] 执行 Prosody 静态检查/单测/容器集成测试；输出部署配置升级、回滚和新旧客户端兼容条件。
- [ ] **阶段门：** 更新本计划与设计中的实际 hook、并发保证、降级/失败语义和日志指标；关键集成测试未过不得进入 Android/Web rollout。

**阶段 2 回填：** 状态 `未开始`；hook/并发策略：待填；测试/证据：待填；准入决定：待填。

### 阶段 3（后续）：Web/Electron 账号会议身份互通

**前置条件：** 后续账号会议身份与替换阶段获批且可在集成环境验证。

**目标仓库/候选位置：** `jitsi-meet-web/src/api/`、`src/components/MeetingStage.vue`、store；`jitsi-meet-electron/src/main.js` 和 renderer bridge/token 流程。不得在 Electron 主进程暴露 Jitsi signing secret。

- [ ] 为 Web Cookie principal 获取/使用普通账号 meeting JWT 增加失败测试；确认主持人 token 续签、游客/匿名流程保持权限兼容。
- [ ] 实现 Web token 获取和会议加入集成；账号 ID 只由认证 API 推导，浏览器仍只持有 Cookie 会话。
- [ ] 为 Electron 登录后及会话失效路径补充测试，使用受控 API/renderer 通道，不复制 Cookie/token。
- [ ] 实现 Electron 普通账号 token 获取/注入；保持最小权限 IPC 边界，不暴露 signing secret。
- [ ] 验证跨端会议加入替换，且账号会话保持有效。
- [ ] 执行 Web/Electron 类型检查、lint、测试并记录兼容差异。
- [ ] **阶段门：** 列出实际适配的各客户端路径、测试证据和未迁移 legacy path。

**阶段 3 回填：** 状态 `未开始`；secure storage：待填；命令/设备/证据：待填；准入决定：待填。

### 阶段 4：Android 原生认证和会话恢复

**前置条件：** 阶段 1 移动 API 契约已冻结。Android 登录实现不依赖 Web/Electron 会议身份改造或 Prosody 替换。

**目标仓库/候选文件：** `jitsi-android/react/features/authentication/`（新增 CloudMeet auth 子边界，勿混入 XMPP `LoginDialog`）、`react/features/welcome/components/`、API client/config、Android secure storage 原生模块及相应测试。先核实现有安全存储依赖和 Redux 生命周期。

- [ ] 为 auth state/use cases 写单测：未登录、恢复中、有效、过期/撤销、登录错误、logout、网络暂不可用；账号 auth state 与会议认证分离。
- [ ] 用既有 UI 架构构建原生账号登录视图；成功后留在现有原生欢迎界面。
- [ ] 实现移动 bearer 注入与 secure storage；凭据不得进入 Redux persistence、日志或普通 AsyncStorage。
- [ ] 启动恢复会话并请求 `/me`；401/账号禁用清理凭据，暂时网络失败可恢复但不伪报已登录。
- [ ] 接入确需账号身份的管理 API；保持会议入会路径及游客/主持人行为不变。
- [ ] 实现当前设备 logout；验证不撤销其他 Web/Electron/Android 会话。
- [ ] 运行 `npm run tsc:native`、`npm run lint:ci` 和相关测试；目标设备回归冷启动、密码错误、过期、离线、logout、游客/主持人会议加入。
- [ ] **阶段门：** 回填 secure storage、导航门禁、验证命令/设备/结果；未达标则修正设计。

**阶段 4 回填：** 状态 `未开始`；路径/版本：待填；命令/证据：待填；准入决定：待填。

### 阶段 5（后续）：跨端会议 E2E、发布与回滚验收

**前置条件：** Android 登录阶段及后续会议身份/替换阶段均已批准并完成，跨仓库版本/部署顺序已由维护者批准。

- [ ] 建立环境部署序列与回滚办法：API 接受移动认证/JWT、Prosody 替换能力、各客户端发布的前后兼容矩阵；先验证 server-first rollout 是否安全。
- [ ] 自动化/手工执行 spec 测试矩阵 1–8，至少覆盖 Android 与 Electron、Android 与 Web 两组交叉顺序，并收集服务端及客户端证据。
- [ ] 验证 API/Prosody 中断或超时时的失败模式：无未授权替换；用户可恢复；日志不含密码、cookie、bearer 或完整 JWT。
- [ ] 运行所有受影响仓库的类型检查、lint、单测、integration/E2E 与 Android build；输出准确命令和退出码。
- [ ] 更新 spec 状态、各仓库操作/配置文档和此计划验收表；若任何测试或未解决风险不满足门槛，标记阻断而非宣称完成。

**阶段 5 回填：** 状态 `未开始`；部署版本：待填；E2E 证据：待填；未解决风险：待填；最终验收：待填。

## 总体验收记录

| 验收项 | 结果 | 证据 |
|---|---|---|
| 同账号多端登录会话互不撤销 | 待执行 | 待填 |
| 同账号同房间后加入者替换旧参会者（后续阶段） | 未开始 | Android 登录阶段不覆盖 |
| 不同会议/不同账号不互相影响 | 待执行 | 待填 |
| 未授权身份不能伪造/驱逐/升权 | 待执行 | 待填 |
| Android 原生 UI 与安全会话恢复 | 待执行 | 待填 |
| Web/Electron/Android 现有主持人、访客及会议能力回归 | 待执行 | 待填 |
