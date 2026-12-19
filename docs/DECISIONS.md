# CloudOps Hub 决策记录

沿用 [AGENTS.md](../AGENTS.md) 和前序架构审查确定的技术路线。已采纳代表技术方向已确认，实际落地状态见 [PROGRESS.md](PROGRESS.md)。

| 决策 | 状态与落地 | 理由与适用条件 |
| --- | --- | --- |
| 模块化单体、单 Maven 模块 | 已采纳。单模块工程已建立，领域划分随业务实现落地。 | 以一个应用进行构建和部署，降低开发和联调成本。用领域包及公开应用接口保持边界，避免跨领域直接访问 Mapper。 |
| JDK 17、Spring Boot 4.0.10、Maven Wrapper | 已采纳。已写入 POM 和构建入口。 | 固定项目编译基线，沿用现有 Spring MVC、校验和依赖管理。通过 Wrapper 统一构建入口。新增组件时核实与该基线的兼容性。 |
| MySQL 8 | 已采纳。已在 MySQL 8.0.42 隔离测试库验证连接。 | 关系模型适合表达租户、成员和资源归属，利用事务、索引和唯一约束保障业务写入与查询。 |
| MyBatis-Plus | 已接入，租户 Mapper 读写已验证。 | 复用常见 Mapper、CRUD 和分页能力，同时保留对复杂 SQL 的控制。接入前核实官方 Spring Boot 4 Starter 与当前版本的兼容性。租户范围仍需在数据访问与测试中落实。 |
| Flyway | 已接入。Day 18 验收 V7 → V8 与遗留执行恢复，Day 19 在 MySQL 8.0.42 隔离环境验收 V8 → V9、空库 V1–V9 及重复启动。 [Day 18 迁移验收](PROGRESS.md#day-18--失败重试与中断恢复) · [Day 19 验收](PROGRESS.md#day-19--操作审计) | 把表结构演进记录为可审查、可复现的版本化 SQL。先在隔离 MySQL 验证迁移及再次启动，修正已在共享环境执行的迁移时追加新版本。 |
| 用户身份与租户内角色（2026-12-07） | 已采纳并通过 MySQL 数据层验收。 | 平台用户可加入多个租户。每个 `(tenant_id, user_id)` 对应一个 `ADMIN` 或 `MEMBER` 角色；按这两个字段共同查询，使同一用户在不同企业可以具有不同角色。 |
| Spring Security 服务端会话 | Day 6 确认，Day 7 已实现并通过浏览器验收。空闲超时为 30 分钟，登录成功更新会话 ID，登出使会话失效并清除 Cookie。 [手工验收记录](PROGRESS.md#day-7-前端会话联调) | 第一版是单体内的同源浏览器工作台，服务端会话便于在刷新时恢复身份，并由服务端在登出后立即撤销访问。JWT 留待独立 API 客户端或跨服务认证需求明确后评估。 |
| 隔离演示账号与 Argon2id 凭据 | Day 7 已应用 V3，`platform_user_credential.user_id` 为主键并引用 `platform_user.id`，`password_hash` 保存带随机盐和参数的 Argon2id 哈希。项目负责人已创建隔离演示账号 `cloudops-demo`。 [V3 SQL](../src/main/resources/db/migration/V3__create_platform_user_credential.sql) | 初始化密码由负责人在本机隐藏输入。既有用户和成员关系沿用原 ID，尚无凭据的用户按凭据无效处理。V3 只定义表结构。 |
| 会话 Cookie 与 CSRF | Day 7 已实现。浏览器通过同源 Cookie 关联会话，登录和退出前获取 CSRF Token，后端校验写请求。 [登录接口契约](PROJECT_CONTEXT.md#登录接口契约) | 本机通过 Vite 代理相对路径 `/api` 并使用回环 HTTP。应用默认使用 `Secure` Cookie，HTTPS 演示域名到部署阶段决定。 |
| 已认证身份与平台用户 ID 映射 | Day 7 已实现并通过真实 MySQL Web 验收。Spring Security 验证凭据后，从可信认证对象的用户详情读取 `platform_user.id`，映射为 `PlatformUserPrincipal`。 [角色查询接口](PROJECT_CONTEXT.md#角色查询接口) | 平台身份与租户角色分别处理。成员查询同时约束目标 `tenant_id` 和可信 `user_id`。Day 8 已验收真实企业列表与角色切换。 |
| 所属企业列表的 ID 表示 | Day 8 已通过 ID 精度验证、真实 MySQL 回归和浏览器验收。 [Day 8 验收记录](PROGRESS.md#day-8--所属企业列表与角色切换) | 新列表使用十进制字符串保留 `long` ID 的全部精度，Java 和 MySQL 继续使用 `long` 和 `BIGINT`。已有角色和认证响应延续数字型 ID，页面用列表中的字符串发起切换和角色查询。 [所属企业列表契约](PROJECT_CONTEXT.md#所属企业列表契约) |
| 云资源的租户复合外键 | Day 14 已随 V5 落地并通过真实 MySQL 验收。 [数据模型与租户约束](PROJECT_CONTEXT.md#数据模型与租户约束) | `cloud_resource(tenant_id, cloud_account_id)` 引用 `cloud_account(tenant_id, id)`，数据库拒绝跨企业关联。应用访问仍带上租户条件。 |
| 模拟云账号唯一性与资源导入去重 | Day 12 已验收 `MOCK` 账号唯一性。Day 14 已验收 `VM_INSTANCE` 重复导入保留主键、旧观测保留现有值及并发去重。 [Day 14 入库验收](PROGRESS.md#第一步--资源入库已验收) | 账号按 `(tenant_id, provider, external_account_id)` 唯一。资源按 `(tenant_id, cloud_account_id, resource_type, region, external_resource_id)` 唯一。外部 ID 大小写敏感。重复导入更新原行，本次未发现的资源保留，资源下线规则留到同步阶段。 |
| 云账号和资源列表的字符串游标 | 云账号列表 Day 12 已验收。资源查询 API 的组合筛选和游标分页 Day 14 已通过 MySQL 验收，工作台首屏已通过浏览器验收。资源筛选和游标分页界面已通过 Day 15 浏览器验收。 [API 共用规则](PROJECT_CONTEXT.md#api-共用规则) · [Day 15 验收](PROGRESS.md#day-15--资源筛选与游标分页) | 按 `id DESC` 连续翻页，默认 `20` 条、最多 `100` 条。读取 `limit + 1` 行判断是否还有下一页，用最后一条已返回记录的字符串 ID 作为游标，末页返回 `null`。首版分页响应包含列表和游标。 |
| 同步任务创建与请求幂等 | Day 16 已通过真实 MySQL 和浏览器验收，首次创建返回 `201 PENDING`，重放返回 `200`、原任务 ID 和当前状态。 [创建接口](PROJECT_CONTEXT.md#创建同步任务接口) | 由 `(tenant_id, cloud_account_id, requested_by_user_id, idempotency_key)` 唯一约束裁决并发。命中指定唯一约束后用锁定读查回已提交任务，即使授权查询已建立较早的事务快照也能看到原任务。复合外键保护租户归属。 |
| 同步任务调度与结果 | Day 17 已通过隔离 MySQL 和浏览器验收。调度需显式启用，页面手动刷新。 [执行与结果契约](PROJECT_CONTEXT.md#执行同步任务与查询结果) | Spring 定时查候选，由带租户范围的 MySQL 条件更新裁决并发领取。领取独立提交，适配器在事务外读取。资源入库与成功状态同事务，失败在回滚后独立落库。 |
| 执行有效期与重试 | Day 18 已验收真实重启和旧执行者迟到场景。过期执行标记为中断失败，管理员手动重新排队同一任务。 [重试契约](PROJECT_CONTEXT.md#重试失败任务) | 领取时原子递增执行编号，由 MySQL UTC 时钟决定有效期。终态落库校验编号和有效期，防止旧执行提交资源或改写新状态。列表提供可重试标志，服务端限制失败码和总计三次执行。重试沿用原任务身份与创建幂等键。 |
| Redis | 后续评估接入，具体用途和时机待定。 | 优先验证 MySQL 上的正确性。有明确缓存需求后，再确定键的租户隔离、失效策略和故障时的行为。 |
| Codex 模式 B | 已采纳，适用于项目的全部技术协作。 | 在同一个工作入口完成讨论、实现、测试和项目管理。项目上下文、验收记录与技术取舍保存在仓库，供新聊天接续。 |

## Day 19 操作审计决策

下列决策于 2026-12-12 落地，功能和技术验收通过。 [审计契约](PROJECT_CONTEXT.md#操作审计) · [Day 19 验收记录](PROGRESS.md#day-19--操作审计)

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 独立 `audit` 领域 | 多个业务需要记录关键动作。业务通过审计写入服务追加事件，审计查询通过租户公开服务完成授权。 | 保留单 Maven 模块和已有领域边界，避免业务之间直接调用 Mapper。Spring 上下文冒烟与 MySQL 全量回归通过。 |
| 审计与业务同事务 | 业务状态与审计需要一致。`AuditLogWriter` 用 `Propagation.MANDATORY` 加入现有事务，审计写入异常回滚对应业务变更。 | 审计不可写时，相关操作也会失败。真实 MySQL 注入审计插入故障，验证账号登记、任务创建、重排、资源与三类终态的事务边界。 |
| 同步执行故障的恢复 | 审计故障或提交结果不确定时，执行器沿用执行编号与有效期，由扫描恢复仍在运行的任务。 | 每条过期候选独立处理，持续故障可能延迟恢复。真实 MySQL 验证故障解除后可继续扫描，提交不确定分支使用单元测试模拟，真实提交瞬间断连待测。 |
| 审计去重 | 并发提交、重试和扫描可能竞争同一业务状态。由业务条件更新决定哪次变更成功，事件唯一键再保护租户、对象、动作及轮次组合。 | 不保存原始幂等键。真实 MySQL 验证同键创建、并发重排和扫描，以及迟到执行均不会产生额外事件。 |
| `USER` 和 `SYSTEM` | 人工动作与后台执行具有不同责任主体。人工动作使用可信会话用户，系统事件不填用户 ID，人工重试另存原任务发起人。 | 用内部 ID 追溯人物和对象，避免把后台动作归给发起人。真实数据库与浏览器核对了实际重试人与原发起人不同、系统操作者为空和界面展示。 |
| 保存历史业务 ID | 审计需要保留当时的主体和对象。租户归属以外键保护，操作者、发起人及对象保留历史 ID，由可信业务写入点校验对象归属。 | 避免审计依赖当前对象行，写入点负责校验租户。V9 元数据、四项 `CHECK`、真实审计写入及跨企业查询均已验证。首版不回填历史，创建企业和添加成员审计留后续。 |
| 本企业 `ADMIN` 才能查询 | 审计含企业操作信息。每次读取基于可信会话与目标企业管理员校验，查询显式过滤租户。 | 普通成员仍能使用获授权的业务读视图。真实会话验证管理员查询、普通成员和其他企业拒绝、身份和角色伪造无效。 |
| 字符串 ID 与游标分页 | 浏览器须准确传递全部 `BIGINT` ID。按 `id DESC` 和可选 `beforeId` 读取 `limit + 1`，使用末条实际返回记录作为续页游标。 | 首版按游标连续翻页，无总数查询。隔离库和浏览器验证了大整数精度、跨企业游标、末页和空页。当前查询计划来自小样本，大规模性能待验证。 |
| 审计请求 10 秒上限 | 首屏挂起曾使当前企业无法恢复。首页、刷新和续页统一设置 10 秒等待上限，超时可重试，续页保留结果与游标。 | 首屏等待时仍禁用刷新，超时后可在原企业恢复。Step 4.1 通过代理挂起三种请求，并复验取消、同游标重试和迟到响应。 |
| `403` 触发受限角色复核 | 审计权限变化曾留下旧管理员身份和按钮。工作台先撤下旧入口，再查询当前企业的服务端角色，一轮最多自动复核一次。持续拒绝时等待人工重试。 | 复核期间暂时卸载受保护面板。真实降权验收确认 `MEMBER` 合法读取仍可用，持续代理 `403` 只触发一次自动复核。Day 20 观察到同企业人工恢复后资源筛选重置，保留方式列为第五周体验优化候选。 |

## Day 20 联调与验收决策

2026-12-12 确认下列验收做法。正式技术路线与现有业务契约沿用 Day 19 基线。 [第四周验收](PROGRESS.md#day-20--双企业联调与第四周验收)

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 独立复验库保留原证据 | 中文夹具需要重建，原专项库用于追溯。使用新库独立执行空库迁移 V1–V9、初始化夹具和复验，保留原库与原证据。 | 两套基线分别核对。新库再次启动无待迁移版本，原库复验前后业务快照一致。 |
| 临时初始化工具显式使用 UTF-8 | Windows 上的 JDK 17 默认以 GBK 读取 UTF-8 源文件，中文在编译时已失真。临时工具以 `javac -encoding UTF-8` 编译，以 `java -Dfile.encoding=UTF-8` 运行。 | 数据库继续采用 `utf8mb4`。编码探针复现旧库字节，新库的企业、账号和资源名称同时通过数据库、API 与浏览器核对。长期维护方式留第五周评估。 |
| 区分响应状态、代理注入与历史证据 | 登记的原始成功响应曾漏采，分段幂等证据缺少一次连续操作。响应头单独采集，响应体仅保存脱敏业务字段。代理分别记录上游真实状态与浏览器收到的模拟状态，幂等键只记录是否相同。 | R01 保留三次原始 `201`。S02 需保持同页、同会话，一次连续验证真实 `201`、模拟 `503`、同键真实 `200` 与唯一任务及审计。复用历史的用例在验收矩阵单独标明。 |

## Day 21 自动化验收决策

依据 Day 21 独立回归和两轮浏览器实测确认下列约定。 [验收结果](PROGRESS.md#day-21--综合质量验收) · [操作手册](ACCEPTANCE.md)

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| Node.js 与 Edge CDP | 复用已验证的浏览器操作与 HTTP 采集方式，以 PowerShell 统一编排。网关在回环地址提供生产 `dist` 和同源 API。 | 沿用现有工具和依赖。Windows、Edge 及 CDP 变更仍需验证。两轮实测均覆盖 A01–A10，Day 20 的 44 项矩阵继续用于完整业务验收。 |
| 每轮独立空库及账号 | 使用新库和两个本轮专用账号，分别限定迁移权限和运行权限。预检核对实例、当前库、空库状态与实际授权。 | 重跑前需重新准备空库和账号。独立只读快照核对了两轮 V9、业务归属及审计，原演示库和回归库的快照保持一致。 |
| 最小夹具走业务服务 | 种子按 UTF-8 编译与运行，准备两个企业、A/B 角色、甲的 1 个分页账号和 19 条资源。主流程登记、同步和重试由浏览器触发，业务 ID 动态获取。 | 保留真实权限、状态变更及审计写入。两轮均核对了分页、同名资源和租户内审计，复杂异常继续单独验收。 |
| 必验失败返回非零 | 以逐项报告校验十项 `PASS`，失败、未执行、报告缺失或清理失败均返回非零。仅关闭本轮进程并核对端口归属。 | 首次监听归属检查返回非零，改用 JDK 实际进程后两轮退出码均为 `0`，端口已释放。 |
| 证据按允许列表脱敏 | 独立保存响应状态与必要业务字段，凭据通过子进程环境传递。失败截图绑定实际操作的 A/B 会话，仅在预期同源工作台且无密码输入框时采集。 | 诊断依赖步骤、稳定错误类别、业务 ID 和必要截图。验收报告可复核，浏览器配置目录仅作本机诊断。 |

## Day 22–23 工作台恢复与同源启动决策

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 写结果未知时先读状态 | 重试可能尚未转发，也可能已被后端接受。前端结束 10 秒等待后提示结果未确认，自动读取任务并基于最新轮次与可重试状态提供后续操作。 | 不自动重发写请求。服务端继续以执行编号校验重试。两种挂起分别核对了真实 HTTP、任务轮次和唯一重试审计。 |
| 有限角色复核和人工恢复 | 首查、自动复核共用 10 秒上限。超时或明确失败可人工重查。挂载和请求绑定企业，切换时取消旧操作与角色读取。 | 角色重新确认前收起管理员入口。实际浏览器验证首次登录、复核超时、旧请求取消、单次自动复核和真实 `401`。 |
| 外置前端产物，由正式 JAR 同源提供 | 使用 Spring Boot 静态资源配置提供同一检出的 Vite `dist`，API 仍走 `/api/v1`。用专用账号在一次性初始化步骤迁移并造数，正式应用只带运行账号。 | 同一 Spring Boot 进程提供页面和 API。回环 HTTP 演示单独关闭 Secure Cookie，正式应用默认值保持开启。正式部署和干净复验均验证资源、会话、CSRF 和双企业业务链路。 [部署说明](DEPLOYMENT.md) |

## S1 · CI 与工程纪律（2026-12-18）

Day 25 交付后由项目负责人确认的含金量优化首个切片。目标不是新业务，而是把已经写进 [AGENTS.md](../AGENTS.md) 的口头规范变成可执行的检查，并把只能在本机跑的证据变成可复现的流水线。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| GitHub Actions 流水线 | 仓库此前没有任何 CI，验证依赖本机 PowerShell、手工环境变量和仓库外证据。新增 `.github/workflows/ci.yml`：后端 `mvnw test`（含 MySQL 集成）、前端 `pnpm install --frozen-lockfile && pnpm run build` 两步独立 job。 | 不在本地复制一套“类 CI”脚本，直接把仓库入口作为门禁。当前本机无 Node/Docker 环境，流水线本身将在首次推送后由远端验证；本轮不宣称已跑通。 |
| Testcontainers 作为集成测试默认底座 | 集成测试目前要求外部 `CLOUDOPS_MYSQL_IT_URL` 等 5 个环境变量；换机器或新贡献者无法跑。新增 `testcontainers-mysql` 测试依赖与一个共享的测试数据源启动器：**优先使用已有 `CLOUDOPS_MYSQL_IT_*`（保持本机/CI 的既有验收路径不变），未设置时启动 MySQL 8.0.42 容器并注册 `spring.datasource.*` / `spring.flyway.*` 属性**。 | 不改变原有 `mysql-it` profile 与 `EnabledIfSystemProperty` 开关——有 Docker 的环境由显式属性启用，无 Docker 的本机继续按旧方式跳过。容器起不来时给出包含缺失环境变量与 Docker 不可用的明确诊断，而不是静默跳过。验证：本机无 Docker，只验证回退与诊断分支，容器路径由 CI 验证。 |
| ArchUnit 架构守卫 | 多个 Controller 各自复制了私有 `ApiError` record 与 `error()` 方法，与“统一映射”的规范不一致；领域间也无人阻止 Controller 直接引用 Mapper。新增 `ArchitectureTest`：禁止 `controller` 包直接依赖 `mapper` 包；禁止 `dto` 包出现 MyBatis/JPA 实体注解；禁止在 controller 中声明第二个 `ApiError`/错误响应 record；禁止跨领域直接访问对方 Mapper（`identity`/`tenant`/`cloudaccount`/`inventory`/`sync`/`audit` 的 controller、service、dto不得 import 其他领域 mapper）。 | 先写失败测试再看它引出的违规，比先改代码后补规范更可信。允许 `common` 与同领域 mapper 被本领域 service 使用；`SyncJobController` 等引用 `CloudAccountNotFoundException`（公开 Service 异常）不受限。 |
| 统一错误响应与 ID 解析 | 新增 `common.web.ApiErrorResponse` 与 `common.web.ApiResponses.error(...)`，替换 5 个 Controller、2 个 advice 和 `ApiSecurityConfiguration` 里的私有副本；`TenantMemberController` 与 `TenantController` 改用 `ApiQueryParameters.parseId`，使所有接口统一无前导零 ID 规则。 | 保留 `TenantController` 返回 `ApiErrorResponse` 的现有字段名 `code`/`message`，前端无需改动。旧的 `/tenants/007/...` 从“可接受”变为 `400 INVALID_TENANT_ID`，与 Day 8 契约的文字（正整数）和其余接口一致——该行为是收口的一部分，已在测试中显式锁定。 |
| 叙事诚实化 | `PROGRESS.md`/`ROADMAP.md`/`PROJECT_CONTEXT.md` 开头维持“25 个开发日的计划口径”，但新增一段说明：项目由 AI 协作生成，git 首次提交 2026-12-05、最终交付提交 2026-12-13（共 9 个日历日、33 个提交），25 是开发日计划与学习节奏，不是自然日历天数。 | 对面试者、协作者和未来的自己诚实；不删除原有 Day 验收证据，只补充口径说明。 |

**未纳入本切片**（留待后续切片，各自 1–2 会话闭环）：V10 审计扩展与成员角色变更并发不变量、调度公平性与 `SKIP LOCKED`、审计过滤索引与基准、真实 HTTP 适配器、凭据加密、可观测性、Spring Session 多实例、Playwright/k6。

## S2 · V10 审计扩展：创建企业与添加成员（2026-12-18）

Day 19 的首版审计只覆盖六类事件，`docs/PROJECT_CONTEXT.md` 与 Day 19 记录都明确留下“创建企业和添加成员审计留作后续扩展”。S2 补齐这两类事件；角色修改与“最后一名管理员”并发不变量拆到下一个切片，不在此范围内。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| V10 扩展 `audit_log` 的约束，不建新表 | 新增 `V10__extend_audit_log_for_tenant_events.sql`：先 `DROP CHECK ck_audit_log_target`、`ck_audit_log_action`、`ck_audit_log_outcome`，再以相同名字重建并扩展允许集合——`TENANT_CREATED`（`target_type='TENANT'`、用户操作、`execution_number=0`）与 `TENANT_MEMBER_ADDED`（`target_type='TENANT_MEMBER'`、用户操作、`execution_number=0`）；`requested_by_user_id` 仅 `SYNC_JOB` 必填，其余目标类型必须为空；成功类动作包含新动作且 `reason_code` 为空。 | 沿用 V9 思路：状态机不变量下沉到数据库 CHECK；重建同名约束使 `MODIFY` 风格集中在一处。只新增迁移、不改已执行的 V1–V9。MySQL 8 支持 `DROP CHECK` / `ADD CONSTRAINT ... CHECK`；存量行（六类旧事件）仍满足新约束。验证：集成测试在空库上执行 V1–V10，另在本地 MySQL 8（如可用）核对迁移。 |
| 审计写入点与事务 | `TenantService.createTenant` 在插入 `tenant` 与首位 `ADMIN` 后、同一事务内 `audit.append(AuditEvent.tenantCreated(tenantId, creatorId))`；`TenantMemberService.addExistingUser` 在插入 `MEMBER` 后、同一 `@Transactional` 内 `audit.append(AuditEvent.tenantMemberAdded(tenantId, callerId, memberId))`。审计写入失败（`AuditWriteException`）回滚企业/成员写入，与 Day 19 的 `Propagation.MANDATORY` 契约一致。 | 复用 `AuditLogWriter` 的 `MANDATORY` 传播，不需要新的事务边界；`addMember` 低层方法保持无审计，供创建企业首位管理员等路径直接调用，避免重复事件与循环依赖。`TenantService` 目前构造器只注入 `TenantMapper`、`TenantMemberService`；新增 `AuditLogWriter` 参数会牵动 `TenantControllerTest` 的 `@Import` 与单测 mock。验证：真 MySQL 集成测试断言两事件与业务行同事务；审计故障注入回滚测试加入 S2 用例。 |
| 事件模型与不变量 | `AuditEvent.Action` 新增 `TENANT_CREATED(USER, TENANT, SUCCEEDED, false)`、`TENANT_MEMBER_ADDED(USER, TENANT_MEMBER, SUCCEEDED, false)`；`TargetType` 新增 `TENANT`、`TENANT_MEMBER`。构造器校验沿用现有逻辑：`TENANT_CREATED` 的 `actorUserId` 必须等于 `requestedByUserId`（创建即操作者）；`TENANT_MEMBER_ADDED` 的 actor 是操作管理员，`targetId` 是成员记录 ID；两者 `executionNumber=0`、`reason=null`。新工厂：`AuditEvent.tenantCreated(tenantId, creatorId)`、`AuditEvent.tenantMemberAdded(tenantId, callerId, memberId)`。 | 与 `SYNC_JOB_CREATED` 的“创建者即发起人”规则一致。`TENANT_MEMBER_ADDED` 记录的是成员记录 ID 而非目标用户 ID——因为对象是“成员关系”行、且 `tenant_member.id` 就是该行的主键；操作者 + 原发起人字段对成员事件无意义，DB CHECK 要求 `requested_by_user_id IS NULL`。 |
| 查询、DTO 与前端 | 查询路径（Mapper/`AuditLogQueryService`/`AuditLogItemResponse`）按枚举自然兼容，无需新 SQL；`frontend/src/auth.ts` 的 `isAuditLogItem` 当前只接受 `CLOUD_ACCOUNT`/`SYNC_JOB` 两种 `targetType`，需扩展为 `TENANT`/`TENANT_MEMBER`；`AuditLogsPanel` 的 `actionLabels` 增加“创建企业/添加成员”，`targetType` 标签增加“企业/成员”。 | 前端严格响应校验是项目既有做法；不加则新审计事件在浏览器里被当作“Unknown”或整页校验失败。`cloudops-review`/文档的审计清单同步更新为八类事件。 |
| 测试与证据 | 先写失败测试：`AuditLogWriterTest`/`AuditEvent` 新工厂不变量、`AuditLogControllerTest` 新 `TargetType` 响应映射；真 MySQL 集成测试扩展 `TenantCreationIntegrationTest` 断言 `TENANT_CREATED`，`TenantMemberIntegrationTest`/`TenantMemberControllerIntegrationTest` 断言 `TENANT_MEMBER_ADDED`，并补“审计写入失败回滚企业/成员写入”的故障注入。 | 与 Day 19/S1 的“先红后绿 + 真库验证”一致；`AuditLogWriter.append` 用 MANDATORY，因此故障注入可通过 MyBatis 拦截器在审计 INSERT 处抛错实现（沿用 `TenantMemberIntegrationTest.InsertBarrier` 模式）。 |

**未纳入本切片**：角色修改/移除成员接口与“最后一个管理员”并发不变量、审计时间范围过滤与索引基准、调度公平性、真实 HTTP 适配器、凭据加密、可观测性、Spring Session 多实例、Playwright/k6。

## S3 · 成员角色修改与移除 + 最后一名管理员不变量（2026-12-18）

Day 9/10 只实现创建企业与添加已有成员；`docs/PROJECT_CONTEXT.md` 的“尚未确定”把成员角色修改/移除留给后续。S3 补齐这两个管理动作，并把“租户至少保留一名管理员”变成可验证的并发不变量。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 接口契约 | 新增 `PUT /api/v1/tenants/{tenantId}/members/{userId}`，JSON 请求体 `{"role":"ADMIN"|"MEMBER"}`，成功 `200` + `{"tenantId":"101","userId":"1002","role":"ADMIN"}`；`DELETE /api/v1/tenants/{tenantId}/members/{userId}`，成功 `204` 无正文（`Cache-Control: no-store`）。两者都要求目标企业 `ADMIN` 会话 + 有效 CSRF，调用者身份取自认证主体；`tenantId`、`userId` 走统一 `ApiQueryParameters.parseId`（无前导零、1..Long.MAX_VALUE）。 | 与现有 `/members` 路由（`POST` 添加）和 `/members/me`（`GET` 自查）保持 REST 语义和 DTO 命名一致；用户以路径 `userId` 定位，错误体沿用 `ApiErrorResponse` 的 `code`/`message`，错误码沿用现有风格，新增 `TENANT_MEMBER_NOT_FOUND`（404）与 `TENANT_LAST_ADMIN_REQUIRED`（409）。 |
| 最后一名管理员不变量与并发裁决 | 同一租户内成员管理写入在 `@Transactional` 事务中执行，先用 `SELECT ... FOR UPDATE` 按 `(tenant_id, user_id)` 锁定**调用者**成员行并复核 `ADMIN`（防止并发降权后仍以旧权限执行）；再按 `(tenant_id, user_id)` 锁定**目标**成员行（不存在 → 404，跨租户不可见与不存在同样 404）。当目标当前是 `ADMIN` 且本次把其改为 `MEMBER` 或删除时，在同一事务内用 `SELECT id FROM tenant_member WHERE tenant_id = ? AND role = 'ADMIN' ORDER BY id FOR UPDATE` 锁定该租户全部 ADMIN 行并计数：若除目标外没有其他 ADMIN → 抛 `TenantLastAdminRequiredException` → 409 且零写入；否则执行 `UPDATE tenant_member SET role = ? WHERE tenant_id = ? AND user_id = ?` 或 `DELETE FROM tenant_member WHERE tenant_id = ? AND user_id = ?`。 | 思路与同步任务的“锁定 + 条件更新”一致：用 InnoDB 行锁把同一租户的成员管理写操作串行化，避免两个 ADMIN 并发互相降级时都读到“还有另一个 ADMIN”。锁定 ADMIN 行集合的顺序固定（`ORDER BY id`）以降低死锁概率；调用者先锁再锁目标，天然保证“互为目标的并发请求”被串行化且后到者在锁内复核失败或看到最新计数。所有判定和写入在同一事务内完成，失败回滚且无部分写入。验证：真 MySQL 集成测试用并发线程（`CyclicBarrier` 在两个 `UPDATE` 前会合）断言只有一个请求成功、另一个 409，且租户仍至少有一名 ADMIN；再断言顺序调用的“唯一管理员降级/移除 → 409、库无变化”。 |
| 审计与前端范围 | S3 不新增审计事件类型：`audit_log` 的事件唯一键是 `(tenant_id, target_type, target_id, action, execution_number)`，而同一成员可能被反复改角色/添加/移除，缺少稳定的序号维度；新增事件需要 V11 迁移与去重设计，留给后续切片单独评估。也不改前端：当前没有企业成员列表接口，成员管理页面同样留到后续切片，本切片只交付 API 与服务层不变量。 | 保持每个切片可独立验收；不以“顺手加”的方式引入未验证的审计与前端状态机改动。`PROJECT_CONTEXT.md` 的成员接口契约与 `PROGRESS.md` 记录本切片的边界；`DECISIONS` 记录该延伸项。 |
| 测试与证据 | 先红：`TenantMemberControllerTest` 的 Web 层状态码/错误码/参数校验/DTO 断言，`TenantMemberIntegrationTest` 的“最后一名管理员”并发与顺序用例；再实现并通过无数据库回归。 | 与 S1/S2 一致：契约、错误码、越权零写入、并发不变量都有断言；真 MySQL 并发用例在 CI 的 Testcontainers MySQL 8 上验证，本机无 MySQL/Docker 时按开关跳过并如实记录。 |

**未纳入本切片**：成员变更审计（见上）、成员列表接口与前端成员管理页面、成员邀请/所有权验证、调度公平性、审计过滤索引与基准、真实 HTTP 适配器、凭据加密、可观测性、Spring Session 多实例、Playwright/k6。

## S4 · 审计查询过滤与复合索引（2026-12-18）

S3 之后的切片：让管理员按动作、结果、对象类型与时间范围筛选审计记录，并配上可解释的复合索引；不改写既有分页契约，不引入新依赖或新基础设施。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 查询参数契约 | `GET /api/v1/tenants/{tenantId}/audit-logs` 新增可选参数：`action`（`AuditEvent.Action` 枚举名）、`outcome`（`SUCCEEDED`/`FAILED`）、`targetType`（`CLOUD_ACCOUNT`/`SYNC_JOB`/`TENANT`/`TENANT_MEMBER`）、`occurredFrom`、`occurredTo`（UTC ISO 8601 时间，可带 `Z` 或偏移；按 UTC 解析）。参数按 AND 组合，与既有 `limit`、`beforeId` 并存；分页仍按 `id DESC`，过滤不改变 `nextCursor` 语义。任一参数格式或取值非法、`occurredFrom` 晚于 `occurredTo` 时返回 `400 INVALID_QUERY_PARAMETERS`。 | 枚举、时间点复用现有错误码，不新增“每类参数一个错误码”的扩散；`action` 与 `targetType` 的枚举集合由后端枚举约束（`valueOf` 解析失败即 400），避免客户端自由字符串。时间解析用 `Instant.parse`，拒绝无时区的本地时间文本。OCR 类文本搜索（`message`、失败原因）不在本切片。 |
| SQL 与索引 | `AuditLogMapper.selectTenantPage` 改为 `<script>` 动态条件：`tenant_id = ?` 必选，其余按非空追加（`AND action = ?`、`AND outcome = ?`、`AND target_type = ?`、`AND occurred_at >= ?`、`AND occurred_at <= ?`、`AND id < ?`）；`ORDER BY id DESC LIMIT ?`，参数全部绑定。新增 `V11__add_audit_log_filter_indexes.sql`：`(tenant_id, action, id)`、`(tenant_id, outcome, id)`、`(tenant_id, target_type, id)`、`(tenant_id, occurred_at, id)`（`occurred_at` 范围过滤时的范围扫描；时间等值前缀与 `id` 排序前缀按索引列序使用）。 | 不建“万能单列索引”，按查询形状建复合索引；过滤值通常低基数（如 `SUCCEEDED`）时组合选择性一般，但范围/动作过滤能显著减少回表候选。索引数量与写入开销的取舍：审计写入是单行 INSERT，4 个二级索引的开销可接受；若未来枚举扩大或数据量激增再评估覆盖索引 `(tenant_id, action, id, occurred_at, ...)`。验证：`EXPLAIN` 覆盖“无过滤首页”“按 action”“按时间范围”“组合过滤”四类查询（在具备 MySQL 环境时记录；本机无 MySQL，SQL 绑定测试用 MyBatis `Configuration` 验证动态条件与参数顺序）。 |
| 服务与 DTO 传递 | `AuditLogQueryService.list` 增加过滤参数（可选值对象 `AuditLogFilter`），保持 `requireTenantAdmin` 在最前、`limit + 1` 取行与游标计算不变；`AuditLogController` 负责解析字符串参数为枚举/`Instant` 并映射 400。 | 与现有“Controller 解析输入、Service 授权与查询、Mapper 参数化”的分层一致；参数对象避免 8 个长参数列表。 |
| 前端与范围 | 前端 `auth.ts` 的 `readAuditLogs` 增加可选过滤参数转发（类型层），`AuditLogsPanel` 的筛选 UI 不在本切片（避免无构建环境下的 UI 大改）；浏览器冒烟未覆盖新过滤参数。 | 本机无 Node/pnpm，无法验证前端构建；API 层参数是可选的、向后兼容，UI 留待后续切片。 |

**未纳入本切片**：审计面板筛选 UI 与浏览器冒烟、`reasonCode`/`actorUserId` 过滤、文本搜索、`EXPLAIN` 基准脚本入库（留待有 MySQL 环境或 CI 补测）、成员变更审计、调度公平性、真实 HTTP 适配器、凭据加密、可观测性、Spring Session 多实例、Playwright/k6。

## S5 · 真实 HTTP 云适配器与弹性（2026-12-18）

`CloudInstanceReader` 接口在 Day 13 就为多厂商预留；S5 交付第二家 provider `HTTP`：一个真正走网络、带超时/重试/熔断、能对失败分类的适配器，并配 WireMock 故障注入测试。仍不改动同步调度与审计事务边界。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| provider 枚举扩展 | `cloud_account.provider` 的 CHECK 在 V4 写死为 `'MOCK'`。新增 `V12__allow_http_cloud_provider.sql`：DROP 并重建 `ck_cloud_account_provider` 为 `provider IN ('MOCK', 'HTTP')`；`RegisterCloudAccountRequest` 的 `@Pattern` 改为 `MOCK|HTTP`；`CloudAccountService` 新增 `PROVIDERS = Set.of("MOCK","HTTP")` 与 `registerAccount(tenantId, callerId, provider, externalAccountId, displayName)`（原 `registerMockAccount` 委托它，保持既有测试与调用方不变）。 | 沿用 S2 的办法：只新增迁移、重建同名 CHECK。`MOCK` 既有行为与所有测试原样保留。注册时校验 provider 在集合内，非法值由参数校验返回 400（现有 `INVALID_CLOUD_ACCOUNT_INPUT`）。 |
| 适配器路由 | 新增 `CloudInstanceReaderRouter`（`@Primary` 的 `CloudInstanceReader`）：`MOCK → MockCloudInstanceReader`、`HTTP → HttpCloudInstanceReader`，其他 provider 抛 `CloudInstanceReadException(UNSUPPORTED_PROVIDER)`。`MockCloudInstanceReader` 仍为 `@Component` 且实现 `CloudInstanceReader`。 | 保持 `CloudResourceImportService` 与 `SyncJobRunner` 零改动（仍注入单一 `CloudInstanceReader`）。现有集成测试用 `@MockitoSpyBean MockCloudInstanceReader` 拦截 MOCK 路径，路由后仍生效（spy 传给路由）。选择 `@Primary` 而不是 `@Qualifier`，避免改动已存在的构造器调用链。 |
| HTTP 适配器契约 | 外部端点 `GET {baseUrl}/accounts/{externalAccountId}/instances`，返回 JSON 数组：`[{"id":"vm-001","name":"甲-网关","region":"mock-cn-north","status":"RUNNING","observedAt":"..."}]`；`status` 仅 `RUNNING`/`STOPPED`/`UNKNOWN`，缺失/未知字段视为非法响应。配置项：`cloudops.cloud.http.base-url`（默认空串，未配置时报 `UNSUPPORTED_PROVIDER` 之外的 `HTTP_NOT_CONFIGURED` 语义→归入 `HTTP_READ_FAILED`）、`connect-timeout`、`read-timeout`、`max-attempts`、`failure-rate-threshold` 等。响应大小上限、字段长度与字符集校验复用既有约束（region 正则、external id 字符集、displayName 非空）。 | 端点形状是“假想最小云协议”，不是真实厂商；`HttpCloudInstanceReader` 只做读取，不做鉴权令牌（凭据/引用留 S6）。超时的 HTTP 客户端使用 Spring `RestClient` + `JdkClientHttpRequestFactory`（随 spring-web 7）；不引 WebFlux。解析用手写 `JsonNode` 遍历（与项目一贯的 DTO `fromJson(JsonNode)` 模式一致），失败抛 `CloudInstanceReadException(INVALID_RESPONSE)`。 |
| 弹性（Resilience4j） | 新增 `io.github.resilience4j:resilience4j-retry` 与 `resilience4j-circuitbreaker`（2.4.0，编程式 API，不引 Spring Boot starter，避免 Boot 4 兼容风险）：只对 `IOException`/5xx 重试（指数退避 + 抖动，默认 3 次），4xx 不重试；熔断按调用名 `cloud-http-read` 统计失败率；重试耗尽/熔断打开/超时统一映射为 `CloudInstanceReadException(Reason.HTTP_READ_FAILED)`。新增 `Reason.HTTP_READ_FAILED`、`Reason.INVALID_RESPONSE`（`CLOUD_READ_FAILED` 的同步失败码仍由 `SyncJobRunner.failureCode` 统一映射，无需改审计枚举）。 | 重试只包住“瞬时失败”，业务失败（4xx/校验失败）不重试避免放大噪声。熔断是进程内、按适配器名的（不是按租户），在 ADR 中明示该局限；后续可换每租户 bucket。验证：WireMock 场景测试——200 成功、500→200 重试成功（断言恰好 2 次请求）、500 连续→重试耗尽 `HTTP_READ_FAILED`、404→不重试且失败、坏 JSON→`INVALID_RESPONSE`、超时→`HTTP_READ_FAILED`、熔断打开拒绝。 |
| 测试与范围 | 新增 `HttpCloudInstanceReaderTest`（WireMock 动态端口 + 可注入 `Clock`；不依赖 Spring 上下文）、`CloudInstanceReaderRouterTest`（路由/不支持 provider）、`CloudAccountService` provider 校验测试；WireMock 用 `org.wiremock:wiremock-standalone:3.13.3` 测试依赖。真 MySQL 集成测试无需新增（导入路径既有）。 | 与项目一贯“故障注入测失败路径”的做法一致。本机无 Node/pnpm，前端无需改动（provider 展示沿用 `CloudAccountResponse.provider` 字符串）；本机运行 WireMock 是纯 JVM 测试，可验证。 |

**未纳入本切片**：真实厂商鉴权/凭据引用（S6）、按租户的熔断/限流、分页式资源列表读取（一次返回全部）、HTTP 适配器的浏览器端到端验证、可观测性（S7）、Spring Session 多实例（S8）、Playwright（S9）、k6（S10）。

## S6 · 凭据加密与密钥轮换（2026-12-18）

`PROJECT_CONTEXT.md` 从 Day 11 起就要求“云账号禁止明文存储凭据、优先保存密钥服务引用；确需存储时加密、密钥分离并支持轮换”。S6 交付首版本地凭据存储：`cloud_account_credential` 表、AES-256-GCM 加密、密钥版本与轮换接口；不引入外部 KMS。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 数据模型 V13 | 新增 `cloud_account_credential`：`cloud_account_id BIGINT` 主键兼外键 → `cloud_account(id)` `ON DELETE RESTRICT`；`key_version INT NOT NULL`；`ciphertext VARBINARY(2048) NOT NULL`（AES-GCM 密文+12 字节 IV+16 字节 tag 合一）；`created_at`、`updated_at DATETIME(6)`。另 `tenant_id BIGINT NOT NULL` 引用 `tenant(id)`（租户归属显式化，便于按租户列/删）。每账号至多一条凭据。 | 与 `platform_user_credential` 的“主键兼外键”模式一致，`RESTRICT` 阻止删除有凭据的账号。密文列 `VARBINARY` 便于直接存二进制；`key_version` 让轮换可识别旧密文。不存明文、不存哈希（凭据需要可逆解密给适配器用）。 |
| 加密与密钥来源 | `CredentialCipher`（纯 Java，`javax.crypto`）使用 AES-256-GCM，随机 96-bit IV 每次加密重新生成，密文布局 `[iv:12][ciphertext+tag]`。密钥环通过 `cloudops.credentials.keys.<版本>=<32 字节密钥的 Base64>` 注入，`cloudops.credentials.active-key-version` 标记当前版本；密钥不入库不入仓库，本机/CI 由环境变量注入。`LocalCredentialStore` 实现 `CredentialStore` 接口（`store`、`read`、`rotate`、`delete`），解密失败/密钥缺失抛 `CredentialAccessException`。 | 不引入外部 KMS 依赖（真实厂商接入另议），但用接口隔离便于替换。**未配置密钥时不阻塞应用启动**（演示环境不需要凭据）：仅在调用凭据存储时抛带明确信息的 `CredentialAccessException`；配置了非法密钥（非 Base64 或长度不是 32 字节）则在 bean 构造时失败。轮换 `rotate` 用当前 active 版本重新加密同一明文并更新 `key_version`；旧版本密文仍可按其 `key_version` 从密钥环解密。验证：单元测试覆盖“加密后密文不含明文、同一明文两次加密结果不同（随机 IV）、错误密钥无法解密、版本切换后旧版本仍可解密、旋转后 key_version 更新且解密得到同一明文”。 |
| 凭据不泄漏 | 凭据只经 `CredentialStore` 存取；HTTP 适配器（S5）不读凭据——本切片不把凭据传入 `CloudInstanceReader`（保持 S5 契约不变）；`CloudAccountResponse`、审计事件、日志、错误消息不包含任何凭据字段。测试用“抓取所有响应 JSON/审计行/异常消息均不包含明文”的断言。 | 不做“顺手加个 Authorization header”——需要时在 S7/S8 以上单独设计。只要明文存在于内存（`secret` 参数）不落到响应/日志即可。 |
| 管理接口 | 不新增 HTTP 接口（首版没有“登记带凭据的账号”的 UI/契约）。`CredentialStore` 仅被测试与后续切片（真实厂商接入）调用；`rotate` 提供为 service 方法，供运维/脚本与测试使用。 | 避免把“凭据输入”带入 HTTP 攻击面（需额外的加密传输/权限/审计设计）。`PROJECT_CONTEXT.md` 写明该范围。 |
| 测试与证据 | 新增 `CredentialCipherTest`（纯单测，无 Spring）、`LocalCredentialStoreTest`（真 MySQL，`@ActiveProfiles("mysql-it")`，按开关跳过——验证 V13 迁移、插入/读取/轮换/删除、跨租户隔离、密钥版本）；`CloudopsHubApplicationTests` 需 mock 新增的 mapper（若引入 Spring bean）。 | 与项目一贯“故障注入 + 真库”做法一致；纯加密测试本机可直接跑。本机无 Docker/MySQL 时真库用例按开关跳过，如实记录。 |

**未纳入本切片**：真实 KMS/密钥服务引用、凭据输入 HTTP 接口与审计事件、HTTP 适配器带凭据/鉴权头、按租户的熔断限流、可观测性、Spring Session 多实例、Playwright、k6。

## S7 · 可观测性：指标与调度线程的关联标识（2026-12-18）

项目已有 Actuator 依赖，但部署只暴露 `/health`，后台任务没有指标、日志里只有零散的 `tenantId/jobId` 文本。S7 增加最小但可解释的可观测性：Micrometer 业务指标 + 后台调度线程的 `traceId` MDC 传播 + Prometheus 端点；不引入 Grafana 服务、不引 Tracing 后端。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 业务指标（Micrometer Core） | 用 Spring Boot 自动配置的 `MeterRegistry`（`micrometer-core` 已随 actuator 在类路径），新增 `SyncMetrics` 组件集中定义并埋点：`cloudops.sync.jobs.executed`（counter，tag `outcome=SUCCEEDED|FAILED|DISCARDED`）、`cloudops.sync.jobs.claimed`（counter）、`cloudops.sync.execution.duration`（timer，按 outcome）、`cloudops.sync.retries.queued`（counter）、`cloudops.sync.expired.recovered`（counter）、`cloudops.audit.query.duration`（timer）、`cloudops.cloud.http.read.duration`（timer，tag `outcome=ok|failed`）。埋点放在 `SyncJobRunner`（run 成功/失败/丢弃、recoverExpired）、`SyncJobService.retry`、`AuditLogQueryService.list`、`HttpCloudInstanceReader.readVmInstances`。 | 指标名与 tag 稳定、低基数（不把 tenantId/jobId 放进 tag，避免基数爆炸）；用 `@Timer` 手工计时而不是 AOP，减少新依赖与代理风险。无 Spring 上下文时可传 `SimpleMeterRegistry` 单测验证注册。 |
| 调度线程的 traceId | 新增 `TraceContext` 工具（`openScope()` 返回 AutoCloseable，设置 MDC `traceId` 并在线程本地生成 16 位十六进制随机 id），在 `SyncJobScheduler` 的 `runPendingJobs` 每轮任务外层与 `recoverExpiredJobs` 外层建立 scope，确保后台线程日志也带同一条 `traceId`；`SyncJobRunner` 的日志行加 `traceId={}` 字段由 `TraceContext.currentTraceId()` 读取。 | 调度线程是独立线程池，MDC 不会自动继承请求线程的值；显式 `openScope` 并在 finally 清理由测试断言“进入 scope 有 traceId、退出后清理、并行两个 scope 互不干扰”。不引入 `micrometer-tracing`（需额外 bridge/后端与 OTel 依赖，本机离线缓存没有 `micrometer-tracing-bridge`），避免为了一个字段引入完整 tracing 栈。 |
| Actuator 暴露范围 | `application.properties` 增加 `management.endpoints.web.exposure.include=health,info,prometheus` 与 `management.endpoint.prometheus.enabled=true`；`pom.xml` 新增 `micrometer-registry-prometheus`（compile，版本由 Boot BOM 管理）。现有 `/api/**` security 链不匹配 `/actuator/**`，默认对其他请求不做拦截；演示仍只暴露回环端口，部署建议由运维限制 `/actuator/**` 访问。 | 不新增自定义 security 链（避免改动已验证的 `/api/**` 行为），把访问控制在 ADR 与部署文档里写明；`prometheus` 端点由 `micrometer-registry-prometheus` 自动配置。验证：`SimpleMeterRegistry` 单测 + 无数据库回归中 `CloudopsHubApplicationTests` 上下文仍可加载。 |
| 文档与范围 | `PROJECT_CONTEXT.md` 增加“可观测性”小节（指标清单、traceId 说明、Actuator 暴露）；`PROGRESS.md` 记录 S7。不做 Prometheus/Grafana docker-compose、不做 OTel 后端与告警规则。 | 与 ADR 一致：先有指标和稳定标识，接入外部监控留待有真实部署环境时再评估，避免交付无法在本机验证的编排文件。 |

**未纳入本切片**：Prometheus/Grafana 编排与告警、OpenTelemetry/Tracing 后端、按租户的指标标签、HTTP 适配器的重试/熔断事件指标（已有 duration/outcome，更细的 retry 计数留后续）、Spring Session 多实例、Playwright、k6。

## S8 · Spring Session JDBC 多实例会话（2026-12-18）

当前会话是 `HttpSession`（内存），多实例部署时同一 Cookie 落到不同实例会失效，CSRF Token 也会不一致。`DECISIONS.md` 早先记录“Redis 留待后续评估”；S8 选择 Spring Session JDBC：复用同一个 MySQL，零新基础设施，换实例仍能读同一会话。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| Spring Session JDBC 而非 Redis | 引入 `spring-boot-starter-session-jdbc`（Boot 4.0.10 管理，内部 `spring-session-jdbc` 4.0.6）。会话、CSRF Token（已存 HttpSession）随会话一起落到 `SPRING_SESSION`/`SPRING_SESSION_ATTRIBUTES`；Cookie 仍 `HttpOnly`/`SameSite=Lax`/`Path=/`、30 分钟空闲超时不变，但 Spring Session 默认 Cookie 名为 `SESSION`（不是 `JSESSIONID`）。 | 项目 `DECISIONS.md` 明确“优先验证 MySQL 上的正确性，Redis 待明确缓存需求”；JDBC 不新增运维组件、可用 MySQL 事务与隔离。代价是会话语义导入 JDBC 会话，认证请求多一次 DB 读写（可接受）。验证：真库集成测试断言登录后会话行存在、带同一 Cookie 的 `/auth/me` 仍 200、退出后会话行删除。 |
| 表结构与迁移 | 新增 `V14__create_spring_session_tables.sql`，照抄 Spring Session 4.x 的 `schema-mysql.sql`（`SPRING_SESSION`：`PRIMARY_ID CHAR(36)`、`SESSION_ID CHAR(36)`、`CREATION_TIME`/`LAST_ACCESS_TIME`/`EXPIRY_TIME BIGINT`、`MAX_INACTIVE_INTERVAL INT`、`PRINCIPAL_NAME VARCHAR(100)`，唯一索引 `SPRING_SESSION_IX1(SESSION_ID)`、索引 `IX2(EXPIRY_TIME)`、`IX3(PRINCIPAL_NAME)`；`SPRING_SESSION_ATTRIBUTES`：`SESSION_PRIMARY_ID`、`ATTRIBUTE_NAME VARCHAR(200)`、`ATTRIBUTE_BYTES BLOB`，外键 `ON DELETE CASCADE`）。`spring.session.jdbc.initialize-schema=never`，由 Flyway 负责建表。 | 不在运行时用 Spring Session 的 schema 脚本初始化（与“表结构变更只通过 Flyway 迁移”的规范一致）。表名/列名必须大写，Spring Session 的 MySQL 查询按字面引用它们。验证：V14 在真库执行、`SPRING_SESSION` 行在登录后出现。 |
| 配置与安全链兼容 | Boot 4 已无 `spring.session.store-type`（实测 jar 的配置元数据只有 `spring.session.jdbc.*` 与 `spring.session.timeout`）；只要 `spring-boot-starter-session-jdbc` 在类路径且有 `DataSource`，`JdbcSessionAutoConfiguration` 自动生效。`application.properties` 仅设 `spring.session.jdbc.initialize-schema=never`；`ApiSecurityConfiguration` 不改：`HttpSessionCsrfTokenRepository`、`changeSessionId()` 固定攻击防护、登录/退出流程都作用于共享会话。 | 不改安全链能最大限度保留已验证的 401/403/CSRF 契约；Spring Session 的 `SessionRepositoryFilter` 自动包装 `HttpServletRequest.getSession()`。Spring Session 的 Cookie 名是 `SESSION` 而非 `JSESSIONID`（`DefaultCookieSerializer`），Cookie 属性 `HttpOnly`/`SameSite=Lax`/`Path=/` 与超时仍由 `server.servlet.session.*` / `spring.session.timeout` 映射。 |
| 既有 MockMvc 集成测试兼容 | `@AutoConfigureMockMvc` 默认把 `FilterRegistrationBean`（含 `springSessionRepositoryFilter`）加入 MockMvc 链，Spring Session 的 `getSession()` 返回 `HttpSessionWrapper` 而不是 `MockHttpSession`，会使既有 6 个 `@SpringBootTest + @AutoConfigureMockMvc` 集成测试里的 `(MockHttpSession)` 强转失败。因此在 `src/test/resources/application-mysql-it.properties` 设置 `spring.autoconfigure.exclude=org.springframework.boot.session.jdbc.autoconfigure.JdbcSessionAutoConfiguration`，让既有集成测试保持内存 `MockHttpSession` 语义；新增 `SpringSessionJdbcIntegrationTest` 用 `@SpringBootTest(properties = "spring.autoconfigure.exclude=")` 重新启用 Spring Session JDBC，并以 `SESSION` Cookie（而非 `MockHttpSession`）驱动登录/CSRF/退出。 | 这是 S8 对测试基础设施的必要调整，属于 ADR 明确的事故风险规避；真实多实例与 Cookie 流程由该测试在 CI 的 MySQL 上验证。 |
| 多实例说明与测试 | 本机无法真正跑两个实例；`SpringSessionJdbcIntegrationTest` 在启用 Spring Session JDBC 的 Spring 上下文中验证：登录后 `SPRING_SESSION` 行存在且 `PRINCIPAL_NAME` 为用户名、`SPRING_SESSION_ATTRIBUTES` 有属性、带同一 `SESSION` Cookie 的 `/auth/me` 仍返回 200、退出后该会话行被删除。真正多实例（负载均衡下同一 Cookie 落到不同 JVM）在 CI/部署环境验证。 | ADR 诚实记录：本地只验证会话由内存迁到 JDBC 行并可经 Cookie 读取，多实例网关与 Redis 替代方案未验证。测试 `@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")`，本机无 MySQL 时跳过。 |

**未纳入本切片**：Redis 会话/缓存、多实例负载均衡与网关配置、`/actuator/**` 安全限制、Playwright、k6。

## S9 · Playwright 端到端测试进入 CI（2026-12-18）

现有浏览器验收是 Windows 专用的“PowerShell + Edge CDP + 本机 MySQL”脚本（`tools/acceptance`），只能本机手动跑，不进入 CI；S8 的 Spring Session 与前端构建也还没有自动化端到端证据。S9 增加一套跨平台的 Playwright E2E，作为 GitHub Actions 的独立 `e2e` job 运行。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 测试栈与位置 | 新增 `e2e/` 目录：`package.json`（devDependency `@playwright/test` 1.66.1，`type: module`）、`playwright.config.ts`（`webServer` 不启用，由 CI 先起应用；`use.baseURL` 来自 `E2E_BASE_URL` 默认 `http://127.0.0.1:18080`）、`tests/`（spec 文件）与 `seed/SeedE2E.java`（复用 `tools/acceptance/SeedSmokeFixtures` 的 `seed` 模式造夹具）。`e2e/README.md` 说明本地运行方式（需本机 Node + MySQL + 后端）。 | Playwright 跨平台且 GitHub Actions 官方支持；不引入 Selenium/自研 CDP。`e2e/` 不加入 `frontend` 的 pnpm workspace（独立 `npm install --no-save @playwright/test`），避免改动前端锁文件（本机无 Node 无法重新生成 `pnpm-lock.yaml`，改锁文件风险大）。 |
| CI e2e job 编排 | `.github/workflows/ci.yml` 新增 `e2e` job（依赖 `backend` 与 `frontend` 成功后运行）：① `mysql:8.0.42` 服务容器（healthcheck）；② `mvnw package -DskipTests` 打 JAR；③ 在 `frontend/` 装依赖并 `pnpm run build` 得 `dist`；④ 用 `SeedSmokeFixtures seed` 在 CI MySQL 上初始化（设置 `CLOUDOPS_SMOKE_DB_URL=jdbc:mysql://127.0.0.1:3306/cloudops_e2e`、运行/迁移账号、夹具密码等最小环境变量，`CLOUDOPS_SMOKE_DB_SERVER_UUID/DATADIR` 从 CI MySQL 读取）；⑤ `SeedSmokeFixtures serve` 启动应用（同源提供 `dist` 与 `/api/v1`、启用同步调度），等待 `SMOKE_SERVER_READY`；⑥ `npx playwright install --with-deps chromium`；⑦ `npx playwright test` 走 A01–A10 精简版；⑧ 上传 `e2e/playwright-report`。 | 复用已验收的 Java 夹具与 `serve` 入口，避免在 Node 里重写造数。`SeedSmokeFixtures` 的 `TARGET` 正则与版本列表（VERSIONS 1..9）来自 Day 21，S9 时点已新增 V10–V14，需要把正则放宽到 `cloudops_e2e` 并把版本列表改为与最新迁移一致（1..14），这是对 `tools/acceptance/SeedSmokeFixtures.java` 的实质性更新，已记录在 `PROGRESS.md`。CI 里 `CLOUDOPS_SMOKE_*` 的 UUID/datadir 通过 `docker exec`/`docker inspect` 或 MySQL 查询取得，不新增第三方动作。 |
| 用例范围 | Playwright spec 覆盖与 `docs/ACCEPTANCE.md` A01–A10 等价的精简关键路径：A01 登录并刷新恢复；A02 双企业切换与角色徽标；A03 普通成员隐藏管理入口且服务端拒绝（403 `TENANT_ADMIN_REQUIRED`）；A04 登记模拟云账号；A05 双企业同步至 SUCCEEDED + 页面渲染；A06 同名 `vm-001` 隔离；A07 20+1 分页与筛选；A08 失败任务重试；A09 审计责任主体（操作者/原发起人）；A10 退出后受保护接口 401。 | 复用 `tools/acceptance` 的测试数据/断言思路，不复制其 CDP 实现；`tools/acceptance` 保留为历史证据与 Windows 本机验收路径，不删除。 |
| 本机验证边界 | 本机无 Node/pnpm，**Playwright 用例与 CI 编排无法在本机执行**；本轮只做静态检查（TS 语法、配置、与真实 UI 选择器的人工核对）并把运行交给 CI。 | 与前面切片一致：PROGRESS 如实记录“本机未运行，留待 CI”；若首次 CI 暴露选择器/环境问题，按 CI 输出修复（同一闭环）。 |

**未纳入本切片**：Playwright 截图对比/视觉回归、跨浏览器矩阵（仅 Chromium）、k6 基准、把 `tools/acceptance` CDP 脚本删掉、`frontend` 自身单测框架（Vitest）。

## S10 · k6 负载基准（2026-12-18）

S9 给了功能正确性的端到端证据，还没有性能基线。S10 增加一个可重复的 k6 读路径基准：登录一次后循环调用成员角色、资源、同步任务、审计四类接口，输出阈值与 JSON 摘要；不进入每次提交的主 CI，而是 `workflow_dispatch` 手动作业。

| 决策 | 背景与采用方案 | 取舍及验证依据 |
| --- | --- | --- |
| 场景与指标 | `bench/k6.js`：每个 VU 首次迭代执行 CSRF → 登录 → `/auth/me`（一次，避免 Argon2id 登录成为主导成本），之后循环请求 `members/me`、`resources?limit=20`、`sync-jobs?limit=20`、`audit-logs?limit=20`，`THINK_SECONDS` 默认 0.5；自定义 Trend `cloudops_auth_duration`、`cloudops_resources_duration`、`cloudops_sync_jobs_duration`、`cloudops_audit_duration`，阈值 p95：登录 2000ms、读接口 500ms，`http_req_failed < 1%`、`checks > 99%`。`VUS`、`DURATION`、`BASE_URL`、`USERNAME`、`PASSWORD`、`TENANT_ID`、`THINK_SECONDS` 由环境变量传入。 | 基准测的是“已登录用户的读路径”，不包含写路径与并发同步（写路径已有并发集成测试覆盖）。登录一次而非每次迭代：Argon2id 是刻意慢的，测它会把数据库/接口延迟完全淹没。阈值是 CI 的**参考值**（ubuntu 2-core runner 上会慢于本机），首次运行后按实测调整，不写死为“验收通过”。 |
| 运行方式 | 新增 `.github/workflows/bench.yml`（仅 `workflow_dispatch`，输入 `vus`/`duration`）：复用 e2e job 的编排（host 网络 MySQL 8.0.42 → `cloudops_bench_<hex>` 库与最小权限账号 → 构建 JAR/dist → `SeedSmokeFixtures seed`/`serve` → 同源网关）→ `docker run --rm --network host -v $PWD/bench:/bench -w /bench ... grafana/k6 run k6.js` → 上传 `bench/k6-summary.json`。`handleSummary` 写出 JSON 摘要（含阈值结果）到 `k6-summary.json`。 | 不进主 CI：负载基准耗时且与随机 runner 性能相关，不适合作为每次 push 的门禁。用 `docker run grafana/k6` 避免在 runner 上装二进制；镜像 tag 用 `grafana/k6` 最新稳定（手动作业，首次运行时可固定）。fixture 的 `alpha` 租户与用户 A（ADMIN）从 `fixture.json` 读取后经 `GITHUB_ENV` 传入 k6。 |
| 本机验证边界 | 本机无 Node/k6/Docker，**k6 脚本与 bench workflow 未在本机执行**；只做了静态检查（k6 API 用法、与真实路由的对照）。首次手动触发后在 Actions 里看 `k6-summary.json`，按输出调整阈值或修复。 | 与 S5–S9 一致，如实记录在 PROGRESS；不声称有性能数据。 |

**未纳入本切片**：写路径（登记账号/创建任务/重试）的负载与并发基准、数据库慢查询/索引基准（S4 已记录 EXPLAIN 留待有 MySQL 环境时补）、Prometheus/Grafana 面板、k6 的分布式执行。

变更已采纳的技术路线时，记录日期、背景、考虑过的选项、取舍、落地状态和相关提交。保留原决策与新决策的关系，便于追溯已有实现。
