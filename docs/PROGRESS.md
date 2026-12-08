# CloudOps Hub 开发进度

基线核对日期为 2026-12-06，核对时分支为 `main`，HEAD 为 `22d9217`。阶段目标见 [ROADMAP.md](ROADMAP.md)。

## 已完成

| 里程碑 | 证据 |
| --- | --- |
| Day 1 · 初始化工程与 Git | 2026-12-05 的 `20e89d7`（`chore: initialize CloudOps Hub project`）包含单模块 POM、Maven Wrapper、启动类、应用名和上下文测试。 |
| Day 1 · 本地启动和冒烟验收 | 前序学习聊天记录了启动验收。本地已有 Surefire 报告显示 1 个测试、0 个失败、0 个错误、0 个跳过。该报告是历史产物，建档时未重新运行 Maven、测试或应用。 |
| Day 1 · 架构审查与工程规范 | 前序 Codex 架构审查记录了 Web 基线及持久化、安全和端到端验证的缺口。2026-12-05 的 `22d9217`（`docs: add CloudOps Hub development guidelines`）已提交根目录 [AGENTS.md](../AGENTS.md)。 |
| 模式 B · 项目交接 | 已建立四份长期上下文文档。新聊天入口和任务收尾步骤见 [PROJECT_CONTEXT.md](PROJECT_CONTEXT.md#codex-工作流模式-b)。 |

## Day 2 · 已验收的本地环境

- 本机 Java 和 `javac` 为 17.0.10，Windows Maven Wrapper 实测为 3.10.2。
- 项目负责人已验收本机 MySQL 8.0.42，地址为 `127.0.0.1:3306`。专用账号 `cloudops_hub_test_app` 可以登录，权限限于 `cloudops_hub_test`，验收时库内为空。

## Day 2 · 已完成的代码

- [POM](../pom.xml) 接入 MyBatis-Plus Spring Boot 4 Starter、Spring Boot Flyway Starter 和 Flyway MySQL 模块。保留 Java 17、Spring Boot 4.0.10 和 MySQL Connector/J。
- [V1 迁移](../src/main/resources/db/migration/V1__create_tenant.sql) 建立租户根表 `tenant`。`id` 自增并作为租户标识，`code` 全局唯一且非空，`display_name` 非空。后续租户业务表用 `tenant_id` 引用租户标识。
- 默认测试继续运行上下文冒烟检查，排除数据源自动配置并关闭 Flyway。`TenantMapperIntegrationTest` 仅在 `-Dcloudops.mysql.integration=true` 时启用，自动使用 `mysql-it` profile。测试配置从 `CLOUDOPS_MYSQL_IT_URL`、`CLOUDOPS_MYSQL_IT_USERNAME`、`CLOUDOPS_MYSQL_IT_PASSWORD` 读取连接参数。普通应用运行使用 Spring Boot 外部化配置，例如 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`。
- 集成测试调用 Mapper 插入租户，按生成的主键查回并核对主键、租户编码和显示名。测试事务结束时回滚业务记录，应用启动时执行的 Flyway 迁移保留在测试库。

## Day 2 · 本次构建验证

以下命令均通过 Windows Maven Wrapper 执行，并使用了 `--batch-mode --no-transfer-progress`。

- `./mvnw.cmd dependency:tree` 成功。解析出 MyBatis-Plus `3.5.18`、Flyway 核心与 MySQL 模块 `11.14.1` 和 MySQL Connector/J `26.10.0`。Flyway 社区仓库的元数据请求返回 401 警告，依赖树仍解析成功。
- `./mvnw.cmd compile` 成功，使用 Java 17 编译主代码。
- `./mvnw.cmd '-Dcloudops.mysql.integration=false' test` 成功。跑通 1 个上下文冒烟测试，真实 MySQL 用例按条件跳过，0 个失败、0 个错误。本次未连接 MySQL 或执行迁移。

## Day 2 · 真实 MySQL 集成测试已通过

- 2026-12-06，项目负责人在同一测试库连续两次运行 `.\mvnw.cmd '-Dtest=TenantMapperIntegrationTest' '-Dcloudops.mysql.integration=true' test`。两次 Surefire 报告均为 1 个测试通过，0 个失败、错误或跳过。
- 10:34 的首次报告显示 Flyway 成功应用 `V1 - create tenant`。10:35 的第二次报告显示当前版本为 `1`，校验了 1 个迁移，库已是最新状态。两次 Mapper 插入、按生成主键读取及字段断言均通过。
- 项目负责人使用测试账号复核了 `cloudops_hub_test`：库内有 `tenant` 和 `flyway_schema_history` 两张表；迁移历史仅有一条 V1（`create tenant`，`success = 1`）；两次测试后查询 `tenant_count = 0`。Day 2 数据库基础设施验收完成。

下一阶段为身份与租户，先明确租户、用户与成员关系的业务规则和授权边界。

## Day 3 · 用户与租户成员数据层

- 已确认平台用户可加入多个租户，每个租户内同一用户只有一条成员记录和一个角色。新增 Flyway V2，创建 `platform_user` 和 `tenant_member`。成员表通过联合唯一约束、两个 `RESTRICT` 外键及角色检查保护数据完整性。
- `PlatformUserService.createUser` 在写入前去除首尾空白、按 `Locale.ROOT` 转为小写，并拒绝空白用户名。数据库使用 `utf8mb4_0900_as_ci` 对用户名做全局唯一约束。`TenantMemberService` 按 `tenant_id` 和 `user_id` 查询成员，重复加入抛出 `TenantMemberAlreadyExistsException`，原角色继续有效。
- `TenantMemberIntegrationTest` 沿用 `mysql-it` 和 `cloudops.mysql.integration` 开关。测试覆盖小林的跨租户角色、未加入租户、重复加入、用户名判重、非法角色和外键，测试数据在各用例事务结束后回滚。
- 已通过 `./mvnw.cmd --batch-mode --no-transfer-progress compile` 和 `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' test`。普通测试 1 个通过，Surefire 报告 7 个跳过、0 个失败或错误。本次未连接 MySQL 或执行 V2。
- 2026-12-07 首次真实 MySQL 验收：测试账号已获测试库的 `REFERENCES` 权限，Flyway 已将数据库从 V1 迁移到 V2。两个测试类合计 11 个用例，9 个通过、2 个失败、0 个跳过。两项外键测试均在数据库拒绝违规操作后，因异常文本缺少预期的约束名而失败。
- 已将外键断言改为检查 JDBC SQLState 和具体的 MySQL 外键错误码。修正后的测试代码编译通过，冒烟测试通过。
- 2026-12-07 18:06 在同一测试库复跑，Flyway 确认当前版本为 V2，无待执行迁移。Surefire 记录租户回归测试 1 个、成员集成测试 10 个，合计 11 个全部通过，0 失败、0 错误、0 跳过。Day 3 用户与成员数据层验收完成。下一阶段需验证可信身份上下文和接口授权。

### Day 3 补验 · 并发加入与空角色

2026-12-07 23:03 和 23:05，扩展后的 14 个用例在同一 MySQL V2 测试库连续两轮全部通过，每轮 0 失败、0 错误、0 跳过。新增用例分别验证并发加入只提交一条成员记录、Service 拒绝空角色、数据库拒绝 SQL NULL。两轮 Flyway 均确认无待执行迁移。Day 3 补验完成。

## Day 4 · 查询本人在租户中的角色

- 已实现 `GET /api/v1/tenants/{tenantId}/members/me`。接口先检查服务端 `PlatformUserPrincipal`，再校验租户 ID。Service 复用按租户和用户双条件查询，未加入和租户不存在统一返回 403。定义的成功和错误响应均设置 `Cache-Control: no-store`。
- `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' test` 成功。新增 MockMvc 用例 13 个通过，整套测试 14 个通过、0 个失败、0 个错误、10 个跳过。真实 MySQL 测试按开关跳过。
- 2026-12-07 23:19，开启 `-Dcloudops.mysql.integration=true` 的全量验收通过。该次 Surefire 报告合计 29 个通过、0 个失败、0 个错误、0 个跳过。其中上下文冒烟 1 个、MockMvc Web 层 13 个、真实 MySQL Web 集成 1 个、Day 2–3 数据层回归 14 个。Flyway 校验了两条迁移，确认 `cloudops_hub_test` 已处于 V2，无待执行迁移。
- 真实 MySQL Web 集成通过 MockMvc 在测试请求中注入受控 `PlatformUserPrincipal`，经过真实 Controller、Service 和 Mapper 查询。小林在甲公司和乙公司均得到 200，`tenantId` 与各自租户一致，角色分别为 `ADMIN` 和 `MEMBER`。查询未加入的丙公司返回 `403 TENANT_MEMBERSHIP_REQUIRED`，匿名请求和仅携带伪造 `X-User-Id` 的请求均返回 401。Web 层测试同时确认伪造的请求头或 `userId` 参数无法覆盖已认证调用方，未加入和租户不存在时返回相同的 403。
- 真实用户登录待接入。接入正式认证后，再使用真实登录身份验证接口的 200 和 403。

## 第一周交付验收

2026-12-08（Day 5）第一周文档交付已完成。自本轮起按每周 5 个开发日、2 个休息日推进。当前处于「身份与租户」阶段。项目负责人决定跳过个人口头复盘，个人口述未进行，已提供以下参考答案。

| 交付物 | 位置与验收依据 |
| --- | --- |
| 需求摘要 | [第一版需求](PROJECT_CONTEXT.md#第一版需求)。对照已有实现、[路线图](ROADMAP.md) 和[决策记录](DECISIONS.md) 核对使用者、场景、范围和验收条件。 |
| 架构 | [当前架构](PROJECT_CONTEXT.md#当前架构)。按角色查询的 Controller、Service、Mapper 和 MySQL 集成测试核对调用链及身份边界。 |
| 数据库设计 | [数据库设计](PROJECT_CONTEXT.md#数据库设计)。按 V1/V2 核对 ER 图字段、外键、唯一性、角色约束和限制删除行为。 |
| API 契约 | [角色查询接口](PROJECT_CONTEXT.md#角色查询接口)。对照 Controller、DTO 和 MockMvc 断言核对参数范围、校验顺序、状态、响应字段和缓存头。 |

Day 5 核对了 `target/surefire-reports/` 中 2026-12-07 23:19 的五份 `TEST-*.xml`，MySQL 开关均为 `true`，测试数依次为 1、13、1、1、13，合计 29 项全部通过。该结果属于 Day 4 历史验收。Day 5 只读报告和源文件，未重跑测试或连接数据库。

### Day 5 复盘参考答案

1. `platform_user` 保存全局唯一的平台用户身份。`tenant_member` 对每个租户与用户组合只保存一条成员关系，记录该用户在该租户的 `ADMIN` 或 `MEMBER` 角色。
2. 服务端从受信任的 `PlatformUserPrincipal` 取得调用方 ID，用它和目标 `tenantId` 一起查成员关系。客户端自报的 `userId` 不参与身份认定。
3. Day 4 成功用例通过 MockMvc 在请求中注入 Principal。29 项历史测试验证了既定范围，真实凭据验证与登录态仍待接入。

Day 5 确定下一轮先确认登录方式和账号来源。该项已在 Day 6 确认，可信身份映射及真实登录下的租户授权验收留到 Day 7。成员管理流程以及订单、计费和 AI 助手的范围仍待项目负责人确认。 [阶段入口](ROADMAP.md#阶段与下一轮入口)

## Day 6 · 前端登录布局与工作台预览

- 在 `frontend/` 建立 React、TypeScript、Vite 工程，保留 pnpm 锁文件。运行环境为 Node `24.22.3` 和 pnpm `11.25.0`。
- 登录布局的输入和提交控件尚未启用。工作台预览提供甲、乙两家示例企业，角色分别显示为 `ADMIN` 和 `MEMBER`，资源清单显示空状态。切换和返回仅在浏览器中完成。
- 在 `frontend/` 运行 `pnpm install --frozen-lockfile` 安装依赖，`pnpm dev` 启动开发服务器，打开 `http://127.0.0.1:5173/`。`pnpm build` 执行 TypeScript 检查并将构建结果输出到 `frontend/dist/`。
- [Vite 开发配置](../frontend/vite.config.ts) 将相对路径 `/api` 转发到 `http://127.0.0.1:8080`，保留原请求路径，供 Day 7 接入同源会话登录。Day 7 计划实现 Spring Security、30 分钟空闲超时、CSRF 和 V3 独立凭据表。Day 8 接入所属企业列表。
- `pnpm build` 通过。已在本机浏览器核对登录布局、打开预览、切换企业、角色更新、资源空状态和返回登录。
- 预览中的企业、角色和资源空状态均来自前端示例数据。预览切换不创建会话，登录页也不提交或保存凭据。已确认独立演示账号、Argon2id 凭据表和可信平台用户 ID 映射，见 [决策记录](DECISIONS.md) 和 [Day 7 登录接口草案](PROJECT_CONTEXT.md#登录接口草案)。

### IDEA PowerShell 找不到 pnpm

如果 IDEA 的 PowerShell 5.1 报 `CommandNotFoundException`，先用 `Get-Command node,pnpm` 检查当前终端的 PATH。本机的 Codex 运行时已提供 Node 和 pnpm，可以把其路径临时加到当前 IDEA Terminal。若未安装该运行时，请使用已有的 Node 和 pnpm 安装路径。

```powershell
$runtime = Get-AppxPackage -Name 'OpenAI.CodexPrimaryRuntime*' |
    Sort-Object Version -Descending |
    Select-Object -First 1
if (-not $runtime) { throw '当前用户未安装 Codex 运行时' }
$nodeBin = Join-Path $runtime.InstallLocation 'dependencies\node\bin'
$pnpmBin = Join-Path $runtime.InstallLocation 'dependencies\bin\fallback'
$env:Path = "$nodeBin;$pnpmBin;$env:Path"
node --version
pnpm --version
```

版本命令只检查工具。若 Vite 已运行，可直接打开 `http://127.0.0.1:5173/`。若服务已停止，从项目根目录执行 `cd frontend`，再运行 `pnpm install --frozen-lockfile` 和 `pnpm dev`，然后在浏览器中打开终端显示的 `Local` 地址。PATH 只对当前终端有效，新开终端时需要重新配置。

## 后续更新

每次完成开发任务后记录日期、任务、可核实成果、实际检查、未覆盖项和下一步。先保留原始验证结果，再据此更新状态。有提交时附短哈希，有阻塞时注明解除条件。
