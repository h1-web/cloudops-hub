# CloudOps Hub 决策记录

沿用 [AGENTS.md](../AGENTS.md) 和前序架构审查确定的技术路线。已采纳代表技术方向已确认，实际落地状态见 [PROGRESS.md](PROGRESS.md)。

| 决策 | 状态与落地 | 理由与适用条件 |
| --- | --- | --- |
| 模块化单体、单 Maven 模块 | 已采纳。单模块工程已建立，领域划分随业务实现落地。 | 以一个应用进行构建和部署，降低开发和联调成本。用领域包及公开应用接口保持边界，避免跨领域直接访问 Mapper。 |
| JDK 17、Spring Boot 4.0.10、Maven Wrapper | 已采纳。已写入 POM 和构建入口。 | 固定项目编译基线，沿用现有 Spring MVC、校验和依赖管理。通过 Wrapper 统一构建入口。新增组件时核实与该基线的兼容性。 |
| MySQL 8 | 已采纳。已在 MySQL 8.0.42 隔离测试库验证连接。 | 关系模型适合表达租户、成员和资源归属，利用事务、索引和唯一约束保障业务写入与查询。 |
| MyBatis-Plus | 已接入，租户 Mapper 读写已验证。 | 复用常见 Mapper、CRUD 和分页能力，同时保留对复杂 SQL 的控制。接入前核实官方 Spring Boot 4 Starter 与当前版本的兼容性。租户范围仍需在数据访问与测试中落实。 |
| Flyway | 已接入。隔离 MySQL 已验收到 V8，覆盖 V7 → V8 升级和遗留执行的恢复。 [Day 18 迁移验收](PROGRESS.md#day-18--失败重试与中断恢复) | 把表结构演进记录为可审查、可复现的版本化 SQL。先在隔离 MySQL 验证迁移及再次启动，修正已在共享环境执行的迁移时追加新版本。 |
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

变更已采纳的技术路线时，记录日期、背景、考虑过的选项、取舍、落地状态和相关提交。保留原决策与新决策的关系，便于追溯已有实现。
