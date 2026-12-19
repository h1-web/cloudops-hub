# CloudOps Hub 开发进度

基线核对日期为 2026-12-06，核对时分支为 `main`，HEAD 为 `22d9217`。阶段目标见 [ROADMAP.md](ROADMAP.md)。

当前已完成 **25/25 个开发日（100%）**。第五周质量回归、修复、正式同源启动、干净复现和最终演示均通过。 [Day 25 最终交付](#day-25--最终演示与交付) · [部署手册](DEPLOYMENT.md) · [路线图](ROADMAP.md)

> **口径说明（2026-12-18 补充）：** 本项目的交付由项目负责人与 AI 协作完成，没有手工逐行编写代码。文档中的“Day N”是开发日计划与学习节奏，不是自然日历天数；仓库实际 `git log` 首次提交为 2026-12-05、最终交付提交为 2026-12-13（9 个日历日、33 个提交）。保留原 Day 验收记录与证据边界，仅补充此口径，避免把计划口径当作日历事实。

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
- Day 4 使用受控身份验收，真实登录及基于已认证身份的 200 和 403 已在 Day 7 补验。 [Day 7 后端会话认证](#day-7--后端会话认证)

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
3. Day 4 成功用例通过 MockMvc 在请求中注入 Principal。29 项历史测试覆盖当时的功能范围，当时尚未接入真实凭据验证与登录态。

Day 5 确定下一轮先确认登录方式和账号来源。该项已在 Day 6 确认，可信身份映射及真实登录下的租户授权验收留到 Day 7。成员管理流程以及订单、计费和 AI 助手的范围仍待项目负责人确认。 [阶段入口](ROADMAP.md#阶段与下一轮入口)

## Day 6 · 前端登录布局与工作台预览

- 在 `frontend/` 建立 React、TypeScript、Vite 工程，保留 pnpm 锁文件。运行环境为 Node `24.22.3` 和 pnpm `11.25.0`。
- 登录布局的输入和提交控件尚未启用。工作台预览提供甲、乙两家示例企业，角色分别显示为 `ADMIN` 和 `MEMBER`，资源清单显示空状态。切换和返回仅在浏览器中完成。
- 在 `frontend/` 运行 `pnpm install --frozen-lockfile` 安装依赖，`pnpm dev` 启动开发服务器，打开 `http://127.0.0.1:5173/`。`pnpm build` 执行 TypeScript 检查并将构建结果输出到 `frontend/dist/`。
- [Vite 开发配置](../frontend/vite.config.ts) 将相对路径 `/api` 转发到 `http://127.0.0.1:8080`，保留原请求路径，供 Day 7 接入同源会话登录。Day 7 计划实现 Spring Security、30 分钟空闲超时、CSRF 和 V3 独立凭据表。Day 8 接入所属企业列表。
- `pnpm build` 通过。已在本机浏览器核对登录布局、打开预览、切换企业、角色更新、资源空状态和返回登录。
- Day 6 的预览使用示例企业、角色和资源空状态。预览切换不创建会话，Day 6 的登录页输入控件处于禁用状态。已确认独立演示账号、Argon2id 凭据表和可信平台用户 ID 映射，见 [决策记录](DECISIONS.md) 和 [Day 7 登录接口契约](PROJECT_CONTEXT.md#登录接口契约)。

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

## Day 7 · 后端会话认证

- 已接入 Spring Boot 管理的 Spring Security 和 Argon2id 密码校验。V3 新增 `platform_user_credential`，通过 `user_id` 引用现有平台用户。V3 只创建表，已有用户数据和 V1/V2 沿用。
- 已实现获取 CSRF Token、表单登录、登录状态检查和退出。登录更新会话 ID，空闲超时为 30 分钟，退出使会话失效。会话里的认证对象已擦除密码和哈希。`/members/me` 使用可信认证对象中的平台用户 ID，仍按用户和租户双条件查询。
- 执行 `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`，18 项通过、0 失败、0 错误、13 项按开关跳过。
- 2026-12-08 09:03 的 Surefire 报告确认 `cloudops.mysql.integration=true`。Flyway 将 `cloudops_hub_test` 从 V2 升到 V3，随后报告当前版本为 3 且无待执行迁移。35 项中 34 项通过、0 失败、0 错误，唯一跳过的是演示账号初始化。真实 MySQL 测试验证了无凭据用户无法登录，以及同一次密码登录后的甲 `ADMIN`、乙 `MEMBER`、丙 403。

### 本机 MySQL 回归与演示账号初始化

首次应用 V3 前，用测试账号执行 `SHOW GRANTS;`，确认在 `cloudops_hub_test` 上具有 `REFERENCES`，以便创建指向 `platform_user` 的外键。以下脚本在项目根目录运行。默认开启真实 MySQL 回归，演示账号初始化只有将 `$initializeDemo` 设为 `$true` 才会执行。

```powershell
$initializeDemo = $false
try {
    $env:CLOUDOPS_MYSQL_IT_URL = 'jdbc:mysql://127.0.0.1:3306/cloudops_hub_test'
    $env:CLOUDOPS_MYSQL_IT_USERNAME = 'cloudops_hub_test_app'
    $env:CLOUDOPS_MYSQL_IT_PASSWORD = [System.Net.NetworkCredential]::new(
        '', (Read-Host '请输入 MySQL 测试账号密码' -AsSecureString)
    ).Password

    if ($initializeDemo) {
        $env:CLOUDOPS_DEMO_PASSWORD = [System.Net.NetworkCredential]::new(
            '', (Read-Host '请设置 cloudops-demo 的演示密码' -AsSecureString)
        ).Password
        .\mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=true' '-Dcloudops.demo.init=true' '-Dtest=LocalDemoAccountInitializationTest' test
    } else {
        .\mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=true' '-Dcloudops.demo.init=false' test
    }
    if ($LASTEXITCODE -ne 0) { throw ('Maven 退出码 {0}' -f $LASTEXITCODE) }
} finally {
    Remove-Item -LiteralPath 'Env:CLOUDOPS_MYSQL_IT_URL','Env:CLOUDOPS_MYSQL_IT_USERNAME','Env:CLOUDOPS_MYSQL_IT_PASSWORD','Env:CLOUDOPS_DEMO_PASSWORD' -ErrorAction SilentlyContinue
}
```

演示入口仅接受上面的回环测试库地址和专用数据库账号。它在一个事务中创建 `cloudops-demo`、哈希凭据及演示甲、乙、丙公司，在甲、乙分别设置 `ADMIN` 和 `MEMBER`。同名账号或演示租户冲突时回滚本次写入，已有记录保留。项目负责人已在隔离环境手动创建 `cloudops-demo`，该操作独立于上述 Surefire 回归。

### Day 7 前端会话联调

- React 登录通过 Vite `/api` 代理先获取 CSRF Token，再提交 URL 编码的表单。凭据错误留在登录页并显示提示，连接异常提供重试。刷新调用 `/api/v1/auth/me`，退出重新获取 CSRF Token 并返回登录页。
- 已登录工作台显示后端返回的用户名。企业切换和角色示例仍在明确标注的「工作台预览」中。真实企业列表和按企业显示真实角色留到 Day 8。
- `pnpm build` 通过。2026-12-08，项目负责人使用隔离演示账号 `cloudops-demo` 完成本机浏览器手工验收。错误密码留在登录页并显示提示，正确密码进入工作台，刷新后保持登录，退出后再刷新仍处于未登录状态。此结果为手工验收，V3 迁移和 34 项回归通过仍以 Surefire 报告为依据。

#### 浏览器验收步骤

1. 在上面的 PowerShell 脚本中将 `$initializeDemo` 设为 `$true`，为 `cloudops-demo` 初始化一次凭据。若已初始化，直接使用原有账号。
2. 在项目根目录的一个 IDEA PowerShell 窗口启动后端。使用 `local` profile，以便回环 HTTP 正常携带会话 Cookie。

   ```powershell
   try {
       $env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:3306/cloudops_hub_test'
       $env:SPRING_DATASOURCE_USERNAME = 'cloudops_hub_test_app'
       $env:SPRING_DATASOURCE_PASSWORD = [System.Net.NetworkCredential]::new(
           '', (Read-Host '请输入 MySQL 测试账号密码' -AsSecureString)
       ).Password
       .\mvnw.cmd '-Dspring-boot.run.profiles=local' spring-boot:run
   } finally {
       Remove-Item -LiteralPath 'Env:SPRING_DATASOURCE_URL','Env:SPRING_DATASOURCE_USERNAME','Env:SPRING_DATASOURCE_PASSWORD' -ErrorAction SilentlyContinue
   }
   ```

3. 确认前端开发服务器正在监听 `127.0.0.1:5173`。如未启动，在另一个 IDEA Terminal 执行 `cd frontend` 和 `pnpm dev`。浏览器从 `http://127.0.0.1:5173/` 进入，Vite 将相对路径 `/api` 转发到后端 `127.0.0.1:8080`。
4. 先用错误密码，确认留在登录页且显示凭据错误；再用正确密码，确认工作台显示 `cloudops-demo`。刷新页面应保持登录，点击「退出登录」应回到登录页，再刷新仍应处于未登录状态。

## Day 8 · 企业 ID 契约

2026-12-08 已核对角色 Controller 和 DTO、认证响应 DTO、前端认证类型，以及 V1/V2 的 `BIGINT` 定义。[所属企业列表契约](PROJECT_CONTEXT.md#所属企业列表契约)确认新接口输出字符串 `tenantId`，前端以该值选择企业和构造角色查询路径。现有角色响应和登录状态响应的数字型 ID 保持原契约。

使用 Node.js `v24.22.3` 执行 `node --input-type=module -`，用样例列表验证 JSON 序列化和解析后得到两个不同的选择器值，并精确生成以下两条路径。断言同时确认两个 ID 相差 `1`，转换为 JavaScript `Number` 后却得到相同的值。

- `/api/v1/tenants/9007199254740992/members/me`
- `/api/v1/tenants/9007199254740993/members/me`

接口、页面和联调的状态见 [Day 8 所属企业列表与角色切换](#day-8--所属企业列表与角色切换)。

## Day 8 · 会话空闲超时验收

2026-12-08 核对了 [应用默认配置](../src/main/resources/application.properties) 中的 `server.servlet.session.timeout=30m`。临时验收实例以 `local` profile 启动真实嵌入式 Tomcat 11.0.27，绑定回环随机端口，启动参数覆盖为 `--server.servlet.session.timeout=1m`。容器创建会话时 `HttpSession.getMaxInactiveInterval()` 为 `60` 秒，项目默认配置保持原值。

- `GET /api/v1/auth/csrf` 获取 Token，`POST /api/v1/auth/login` 表单登录返回 `200` 并更新会话 ID。
- 携带登录后发放的 `JSESSIONID` 访问 `GET /api/v1/auth/me`，返回 `200` 和正确的测试用户名。
- 随后空闲 `65005 ms`，期间无请求。再次携带同一个 `JSESSIONID` 请求同一路径，返回 `401 AUTHENTICATION_REQUIRED`。

`mvnw.cmd --batch-mode --no-transfer-progress "-Dcloudops.mysql.integration=false" test-compile` 通过。临时 Java 验收程序通过真实 HTTP 调用项目的 Spring Security、CSRF 和 Argon2id 认证逻辑，仅以随机生成的内存测试凭据替代数据库查询。验收未连接 MySQL，无需 `cloudops-demo` 密码。浏览器中的实际表现见下方手工验收记录。

## Day 8 · 所属企业列表与角色切换

2026-12-08 实现了 [所属企业列表](PROJECT_CONTEXT.md#所属企业列表契约)。Mapper 使用会话用户 ID 联查成员关系与企业，按企业 ID 升序返回，响应将 ID 转为字符串。前端默认选择第一家企业，切换时清除旧角色并取消旧查询。请求返回 `401` 时清除登录及企业状态并回到登录页。角色请求返回 `403` 时保留登录态。

- `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test` 通过。Surefire 共 37 项，23 项通过、0 失败、0 错误、14 跳过。租户 Web 层 18 项通过，覆盖无成员关系、无可信身份、伪造用户 ID 及两个相邻的大整数 ID。
- `pnpm build` 通过。用 Node 实际调用前端请求模块，替换 HTTP 响应后验证两个大整数 ID 的路径、角色字段读取、空列表及 `401` / `403` 状态传递。
- **真实 MySQL 回归已通过。** 2026-12-08 17:30 的 Surefire 报告确认启用了 `cloudops.mysql.integration=true`，并保留 `cloudops.demo.init=false`。41 项中 40 项通过、0 失败、0 错误，唯一跳过的是 `LocalDemoAccountInitializationTest.createsDemoUserWithTwoMemberships`。Flyway 校验了 3 条迁移，确认 `cloudops_hub_test` 处于 V3，无待执行迁移。MySQL Web 集成测试全部通过，覆盖所属企业列表、无成员时的空列表、伪造用户 ID 无法扩大查询范围，以及租户角色查询。
- **浏览器手工验收已通过。** 2026-12-08，项目负责人使用现有 `cloudops-demo` 登录，确认工作台显示真实所属企业及对应角色，且会话空闲过期后切换企业会回到登录页。

Day 8 已验收。Day 9 将创建租户与首位管理员，并验证两者在同一事务中写入。 [路线图](ROADMAP.md#阶段与下一轮入口)

## Day 9 · 创建企业与首位管理员

2026-12-08 基于 `f9d4843` 实现 [创建企业接口](PROJECT_CONTEXT.md#创建企业接口)。服务端使用已有会话和 CSRF，从可信身份取得创建人，规范化编码后在同一个事务内插入企业及其首位 `ADMIN`。只将 `uk_tenant_code` 的重复键错误映射为 `409 TENANT_CODE_CONFLICT`。现有企业列表和角色查询契约保持原样。

- `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test` 通过。Surefire 共 63 项，47 项通过、0 失败、0 错误、16 跳过。新增的 24 项接口测试覆盖输入规范化与边界、创建人和角色防伪、认证、CSRF、编码冲突，以及其他数据库异常不会误报为编码冲突。
- **真实 MySQL 回归已通过。** 2026-12-08 18:16 的 Surefire 报告确认 `cloudops.mysql.integration=true`。67 项中 66 项通过、0 失败、0 错误，演示账号初始化因 `cloudops.demo.init=false` 按预期跳过。Flyway 校验了 3 条迁移，确认测试库处于 V3，无待执行迁移。
- `TenantCreationIntegrationTest` 两项均通过。成功用例查库确认企业与首位 `ADMIN` 均已提交，重复编码返回 `409`，库中仍只有一条企业记录和一条成员记录。回滚用例让首位管理员的 `tenant_member` 写入因外键失败。应用事务结束后独立查库，确认本次企业记录数为零。用例没有外层测试事务。
- **浏览器手工验收已通过。** 项目负责人使用现有 `cloudops-demo` 创建企业，确认工作台自动选中新企业并显示 `ADMIN`。再次提交相同编码时收到冲突提示，没有重复创建。

Day 9 已验收。下一步是 Day 10，由管理员将已有用户加入目标企业。 [路线图](ROADMAP.md#阶段与下一轮入口)

## Day 10 · 管理员添加已有企业成员

2026-12-09 基于 `fb4e921` 实现 [添加已有企业成员接口](PROJECT_CONTEXT.md#添加已有企业成员接口)。服务端复用会话与 CSRF，在同一事务内先核对调用方在目标企业的 `ADMIN` 角色，再经身份服务按规范化后的完整用户名查找用户，并复用成员写入逻辑固定添加 `MEMBER`。

- `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test` 通过。Surefire 共 75 项，58 项通过、0 失败、0 错误、17 项跳过。成员 Web 层 29 项通过，其中新增 11 项，覆盖管理员添加、普通成员与跨企业拒绝、未知用户、已有成员冲突、参数校验、匿名和 CSRF。
- **真实 MySQL 回归已通过。** 2026-12-09 08:50 的 Surefire 报告确认 `cloudops.mysql.integration=true`。79 项中 78 项通过、0 失败、0 错误，演示账号初始化因 `cloudops.demo.init=false` 按预期跳过。Flyway 校验了 3 条迁移，测试库处于 V3，无待执行迁移。
- 并发用例确认两个事务完成授权和目标用户查询后，使用不同连接到达真实插入前的 10 秒屏障。放行后一次成功、一次成员冲突，事务结束后查库仅有一条新 `MEMBER`。重复添加已有管理员后，其成员 ID 和 `ADMIN` 角色保持原值。本用例未采集 MySQL 写锁等待信息。
- 工作台已接入添加成员表单。只有当前企业的角色查询返回 `ADMIN` 才显示表单，提交使用原始字符串企业 ID 和 CSRF Token。`pnpm build` 通过。隔离浏览器使用模拟响应验证了成功、用户不存在、重复、权限不足、CSRF 错误、会话过期和切换企业后的迟到响应。
- **浏览器手工验收已通过。** 2026-12-09，项目负责人用现有 `cloudops-demo` 在其担任管理员的企业中添加 `day10-member-demo`，页面显示 `MEMBER`。再次添加时提示已是成员，提交不存在的用户名时提示用户不存在。切到演示乙公司后，`cloudops-demo` 的当前角色为 `MEMBER`，添加成员表单隐藏。
- **越权添加补验已通过。** 2026-12-09 09:14 的 Surefire 报告确认真实 MySQL 全量回归 81 项中 80 项通过、0 失败、0 错误，唯一跳过的是演示账号初始化。新增的两个场景分别使用目标企业的普通成员，以及未加入目标企业的其他企业管理员。两者请求添加已有用户均返回 `403 TENANT_ADMIN_REQUIRED`。测试数据事先提交，请求结束后独立查询 MySQL，两个场景中目标企业与目标用户对应的成员记录数均仍为 0。

Day 10 已验收。 [路线图](ROADMAP.md#阶段与下一轮入口)

## Day 11 · 云账号与资源清单设计

2026-12-09 基于 `a37c5ad` 确认 [云账号与资源清单设计](PROJECT_CONTEXT.md#云账号与资源清单设计)。首版使用 `MOCK` 云厂商和 `VM_INSTANCE`，账号唯一性按租户隔离，资源重复导入更新原记录并保留本次缺失的资源。两张表的约束、三条 API 契约、字符串游标、甲乙样例及验收场景已定稿。真实账号所有权验证、凭据引用和资源下线规则留到对应阶段。 [决策记录](DECISIONS.md)

当天只交付设计和文档核对。已对照 V1–V3、租户权限、现有 ID 契约和工作台资源占位，检查文档链接、接口样例及 Git 差异。下一步是 Day 12 实现 [云账号登记与列表](PROJECT_CONTEXT.md#云账号登记与列表接口)。

## Day 12 · 模拟云账号登记与列表

2026-12-10 基于 `fd7b086` 实现 [云账号登记与列表接口](PROJECT_CONTEXT.md#云账号登记与列表接口)。V4 定义 `cloud_account` 的租户外键、企业内业务唯一键和后续资源复合外键所需的 `(tenant_id, id)` 唯一键。外部账号 ID 使用 `ascii_bin`，时间以 UTC 写入并以 ISO 8601 输出。后端复用会话、CSRF 和租户授权。列表按租户与游标取 `limit + 1` 行，末页游标为 `null`。

- `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test` 通过。Surefire 共 108 项，88 通过、0 失败、0 错误、20 跳过。新增云账号 Web 测试 30 项全部通过。另在不连库的情况下核对了 MyBatis 映射生成的首屏和游标分页 SQL 及参数绑定。
- **真实 MySQL 回归已通过。** 2026-12-10 08:29 的 Surefire 报告确认 Flyway 将 `cloudops_hub_test` 从 V3 升到 V4，两项 `CloudAccountIntegrationTest` 全部通过。全量 113 项中 112 项通过、0 失败、0 错误，演示账号初始化因 `cloudops.demo.init=false` 按预期跳过。
- 登记用例验证大小写不同的账号共存、精确重复保留原记录、不同企业可用同一外部 ID，以及 UTC 时间往返。权限和分页用例验证普通成员可读、登记被拒后查库零写入、跨企业权限与列表隔离、分页不重复不遗漏及空页和末页。
- 工作台已接入云账号列表与管理员登记。登记成功从首页刷新，刷新失败只重试列表 GET。翻页透传字符串游标，切换企业取消旧请求并清理列表、游标和表单。`pnpm build` 通过。隔离浏览器使用模拟响应验证了角色可见性、输入错误、`409`、`403`、`401`、登记后的刷新恢复、末页及迟到响应。请求记录确认保留账号 ID 大小写、超出 JavaScript 安全整数范围的企业 ID 和游标。
- **Edge 自动浏览器验收已通过。** 2026-12-10，甲公司 `ADMIN` 登记模拟云账号收到 `201`，工作台随即刷新列表。再次登记相同外部账号 ID 收到 `409`，原记录未变。仅大小写不同的两个 ID 可以共存。切到乙公司后，`MEMBER` 可读取本企业列表，甲公司账号消失，登记表单隐藏。验收后已清理临时登录账号，两条模拟云账号保留在演示甲公司。

Day 12 云账号登记与列表已验收。 [路线图](ROADMAP.md#阶段与下一轮入口)

## Day 13 · 模拟云厂商适配器

2026-12-10 基于 `5e491f3` 实现 `cloudaccount` 领域的内部读取入口 `CloudInstanceReader.readVmInstances(AccountReference)`。调用方先按租户范围查到账号，再传入已登记的 `provider` 和 `externalAccountId`。适配器按外部账号 ID 精确匹配，保留账号和资源 ID 的大小写。同一外部账号 ID 对应同一份模拟模板，实际数据归属由调用方查得的租户和账号决定。 [接口源码](../src/main/java/com/cloudopshub/cloudaccount/adapter/CloudInstanceReader.java)

- `mock-acct-a` 返回甲-网关 `vm-001` 和甲-批处理 `vm-002`，`mock-acct-b` 返回乙-应用 `vm-001` 和乙-归档 `vm-003`。`mock-acct-case` 返回 `vm-Case-A`，用于验证大小写保留。每条 `VM_INSTANCE` 快照包含外部资源 ID、显示名、`region`、`status` 和 UTC `observedAt`。同一批次共享一个 `Instant`，运行时取当前时间，固定时钟下重复读取的完整快照一致。
- `mock-acct-fail` 每次抛出 `CloudInstanceReadException`，原因为 `MOCK_FAILURE`。`mock-acct-empty` 和其他未配置模拟资源的 `MOCK` 账号成功返回空列表。不支持的厂商以 `UNSUPPORTED_PROVIDER` 失败。所有场景使用内置模拟数据。
- `./mvnw.cmd --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test` 构建成功。Surefire 共 116 项，96 通过、0 失败、0 错误、20 项按开关跳过。新增 8 项适配器单元测试全部通过。此次未连接 MySQL，资源持久化和工作台仍待 Day 14 接入。

Day 14 按顺序接入资源清单。 [云账号与资源清单设计](PROJECT_CONTEXT.md#云账号与资源清单设计)

1. 完成租户授权，通过 `cloudaccount` 的公开 Service 按 `(tenantId, cloudAccountId)` 查找账号，再构造 `AccountReference`。
2. 在数据库写入事务外读取快照。读取失败时终止导入，成功空读或本批次缺失的资源继续保留已有记录。
3. 通过 Flyway 建立资源表，以租户与账号的复合外键校验归属，按 `(tenant_id, cloud_account_id, resource_type, region, external_resource_id)` 去重入库。随后接入资源查询 API 和工作台清单，验收重复导入和跨租户隔离。

## Day 14 · 云资源入库与清单查询

### 第一步 · 资源入库已验收

2026-12-10 基于 `d084e54` 实现 V5 和内部资源导入。操作者需是目标企业的 `ADMIN`，账号按企业和账号 ID 查找。适配器读取在写事务外，整批写入在独立事务中提交。数据库以复合外键保证同企业归属，以完整业务键去重。重复导入保留主键，旧观测与同一微秒的重放保留已有值，本批次缺失的资源继续保留。

- **真实 MySQL 验收已通过。** 2026-12-10 10:05 的 Surefire 报告记录 Flyway 将 `cloudops_hub_test` 从 V4 升到 V5。全量 132 项中 131 项通过、0 失败、0 错误，演示账号初始化按开关跳过。
- `CloudResourceImportIntegrationTest` 的 6 项全部通过，覆盖甲乙同名实例独立入库、重复导入保留主键、大小写保留、新旧观测顺序、读取失败和空读、跨租户外键拒绝、批次回滚和并发去重。测试也验证了外层事务回滚时，独立写事务已提交的资源仍可查到。

### 第二步 · 资源查询 API 已验收

`GET /api/v1/tenants/{tenantId}/resources` 使用登录会话和目标企业成员授权，允许 `ADMIN` 与 `MEMBER` 查询。账号筛选先按租户与账号 ID 校验归属，其他企业的账号与不存在的账号均返回 `404 CLOUD_ACCOUNT_NOT_FOUND`。SQL 按租户查询并用租户与账号 ID 联表，账号、地区、状态条件按 AND 组合。按资源 ID 降序读取 `limit + 1` 行，ID 与游标使用十进制字符串，最近发现时间以 UTC 输出。 [资源查询契约](PROJECT_CONTEXT.md#资源查询接口)

- 2026-12-10 10:13，在独立临时 MySQL 8.0.42 实例上从空库应用 V1–V5 后，全量回归 **162 项中 161 项通过、0 失败、0 错误**，唯一跳过的是演示账号初始化。资源查询的 27 项 Web 测试和 3 项 MySQL Web 集成测试全部通过。MySQL 用例使用真实登录会话，验证了权限、租户隔离、相同的 `404`、组合筛选、降序、恰好满页的末页和空列表。

### 第三步 · 工作台资源清单已验收

已登录工作台按企业请求资源清单，显示主机名、实例标识、归属账号、地区、状态和 UTC 最近发现时间。ID 使用原始字符串。切换企业会立即清空旧清单、取消旧请求并忽略迟到结果。页面提供加载提示、失败重试和空状态。资源区为只读，筛选和加载更多留到 Day 15。

- 2026-12-10，`pnpm build` 通过。浏览器通过 `http://127.0.0.1:5184/` 接入真实后端和独立的 MySQL 演示库。使用内部导入服务为 `mock-acct-a` 和 `mock-acct-b` 各导入两条资源，乙公司由该企业的管理员导入。临时 `cloudops-demo` 在甲公司为 `ADMIN`，在乙公司为 `MEMBER`。甲显示甲-网关 `vm-001` 和甲-批处理 `vm-002`，乙显示乙-应用 `vm-001` 和乙-归档 `vm-003`，切到丙公司显示“当前企业暂无云资源”。
- 通过独立的验收代理模拟资源请求 `503`、请求延迟和 `401`。浏览器验证失败后重试可恢复，在延迟请求期间切换企业会清空旧表格，代理观察到旧请求被取消，`401` 后返回登录页并移除资源区。

下一步接入筛选和游标分页界面。

## Day 15 · 资源筛选与游标分页

2026-12-11 基于 `18420d9` 完成第三周收尾。工作台以「应用筛选」「清空筛选」显式提交账号、地区和状态条件，每次从首页读取。账号选项逐页读取当前企业的账号列表，登记成功后刷新选项。资源列表沿用 API 的默认页大小 `20`，使用原字符串游标加载更多。续页失败保留表格和游标以便重试。切换企业重置账号选项、筛选、游标和旧结果，应用新条件时取消旧资源查询。`401` 使用已有会话处理。

- `pnpm build` 通过。浏览器通过 `http://127.0.0.1:5186/` 连接隔离 MySQL 8.0.42 演示库和真实 Spring Boot API。甲初始有 23 个账号和 25 条资源，首页显示 20 条，续页追加 5 条，末页隐藏「加载更多」。账号第二页的 `mock-acct-a` 可与 `mock-cn-north`、`RUNNING` 一起筛出 12 条。错误地区被表单拒绝，空交集显示筛选无结果，清空恢复首页。切乙只显示乙的两条资源及本企业账号，丙显示企业暂无资源。另验证了登记后新账号进入筛选选项。
- 受控代理验证双击只触发一次续页请求，`503` 后保留 20 条，重试沿用相同游标并追加 5 条。应用新筛选时代理观察到旧 `503` 被取消，切换企业时观察到旧 `200` 被取消，两者释放后均保持新结果。资源请求 `401` 回到登录页。对照真实 API 响应与代理记录，租户 ID `9007199254740993`、账号 ID `9007199254740992` 和游标 `9007199254740999` 在请求中保留原字符串。
- 对实际 Mapper 生成的 SQL 执行 `EXPLAIN` 和 `EXPLAIN ANALYZE`，此前用 `ANALYZE TABLE cloud_resource, cloud_account` 更新统计信息。样本共 9,627 条资源，目标租户 1,200 条。三种查询均按资源 ID 倒序扫描，均无文件排序。

| 查询 | 资源表索引 | 实际读入资源行 | 返回行 |
| --- | --- | ---: | ---: |
| 租户首页 | `ix_cloud_resource_tenant_id` | 21 | 21 |
| 租户、账号加游标 | `ix_cloud_resource_tenant_account_id` 范围扫描 | 21 | 21 |
| 租户、地区加状态 | `ix_cloud_resource_tenant_id`，读取后再过滤 | 408 | 21 |

现有索引支持本轮分页查询。地区与状态组合在本次数据分布下读取约 408 行后达到 `LIMIT 21`，单次执行约 1.16 ms。保留现有索引，组合查询规模扩大或命中率变化后按实际负载复测。Day 15 已验收，下一步是 Day 16 同步任务与权限检查。

## Day 16 · 同步任务创建

2026-12-11 基于 `b7ba99a` 进入第四周「同步与审计」。V6 增加 `sync_job`，复合外键保护账号与企业归属，任务发起人引用平台用户。创建接口先验证管理员权限，再校验账号归属。首次提交返回 `201 PENDING`，同键重放返回 `200` 和原任务 ID。数据库唯一约束裁决并发，冲突时锁定读取原记录。 [接口契约](PROJECT_CONTEXT.md#创建同步任务接口) · [V6 迁移](../src/main/resources/db/migration/V6__create_sync_job.sql)

- 关闭 MySQL 的 Maven Wrapper 回归共 179 项，145 项通过、0 失败、0 错误、34 项按开关跳过。新增 `SyncJobControllerTest` 的 17 项全部通过。
- MySQL 8.0.42 隔离测试库从 V5 升至 V6。启用 `cloudops.mysql.integration=true`、保留 `cloudops.demo.init=false` 的全量回归共 184 项，183 项通过、0 失败、0 错误，仅跳过演示账号初始化。新增 `SyncJobIntegrationTest` 的 5 项全部通过，覆盖会话与 CSRF、管理员权限、相同 404、拒绝路径零写入、复合外键、幂等键范围、资源清单不变。并发用例在两个请求都完成鉴权后、执行 `INSERT` 前会合，结果为一次 `201`、一次 `200`，同一任务 ID，查库仅一条 `PENDING`。
- `pnpm build` 通过。浏览器经 `http://127.0.0.1:5187/` 连接已升到 V6 的隔离演示库。甲公司管理员提交期间按钮禁用，成功显示「同步任务已提交，等待执行」。代理在第二次操作已获后端 `201` 后返回 `503`，浏览器以原键重试，后端返回 `200` 和同一任务 ID。第三次操作的已提交响应被延迟，切换到乙公司后取消旧请求、清除旧反馈。乙公司 `MEMBER` 可见本企业账号，账号行隐藏提交按钮。验收后查库共三条 `PENDING`，甲乙原有 27 条资源逐行一致。

- 补验了后端已创建任务、浏览器未收到响应的场景。隔离代理收到后端 `201` 后挂起连接，未发送响应头或响应体。旧版在约 10.4 秒后仍显示「提交中」。加上 10 秒等待上限后，浏览器约 10.1 秒结束等待并显示「重试提交」。重试传入相同 `Idempotency-Key`，后端返回 `200` 和原任务 ID `6`。按企业、云账号、发起人及幂等键查隔离 MySQL，只有一条 `PENDING` 记录，ID 仍为 `6`。另一次挂起期间切换企业，代理观察到旧请求取消，页面清除了旧反馈。补验后 `pnpm build` 通过。

Day 16 已验收。Day 17 接入任务执行与资源更新，Day 18 接入执行失败重试。 [路线图](ROADMAP.md#25-个工作日的全栈演示计划)

## Day 17 · 同步执行与结果查询

2026-12-11 基于 `86c718c` 完成 V7、可开关的定时执行器、近期结果查询和工作台手动刷新。创建保持 `201 PENDING`，重放返回 `200`、原任务 ID 和当前状态。 [任务契约](PROJECT_CONTEXT.md#执行同步任务与查询结果)

- 使用 Maven Wrapper 关闭 MySQL 开关运行回归。186 项中 147 通过、0 失败、0 错误、39 项按开关跳过。同步任务 Web 层 19 项全部通过。
- 使用独立 MySQL 8.0.42 回归，Flyway 确认测试库和演示库均从 V6 升到 V7。开启 `cloudops.mysql.integration=true`、关闭执行器和演示账号初始化的全量回归共 191 项，190 通过、0 失败、0 错误，仅跳过演示账号初始化。同步任务 MySQL 集成测试 10 项全通过。
- 并发用例在首个执行者进入适配器时独立查到已提交的 `RUNNING`，第二个执行者同时尝试领取，适配器仅调用一次。重复同步保持资源主键与条数。空读成功计数为 0 并保留资源，受控读取失败及发起人权限撤销均无资源写入。在成功更新前用同一事务连接查到两条新资源，再让 MySQL 因不合法的无符号计数拒绝实际状态更新。事务结束后资源恢复至执行前，任务由独立事务记为 `FAILED`。
- `pnpm build` 通过。浏览器经隔离代理 `http://127.0.0.1:5189/` 访问真实 Spring Boot 和演示库。甲公司 `ADMIN` 提交收到 `201`，手动刷新显示任务成功和甲-网关、甲-批处理，重载仍可读。应用地区筛选后，刷新继续保留筛选条件。V6 创建在乙公司的任务 ID `1` 升级后由定时执行器完成，乙公司 `MEMBER` 只看到本企业任务和两条资源，提交按钮隐藏。代理挂起甲公司的任务响应后切乙，记录甲请求被取消且延迟释放，乙的列表保持单份结果。

今日的调度只领取 `PENDING`。进程在领取提交后、终态提交前中断时，任务可能留在 `RUNNING`。Day 18 接入失败重试和中断恢复。 [路线图](ROADMAP.md#25-个工作日的全栈演示计划)

## Day 18 · 失败重试与中断恢复

2026-12-11 基于 `9ab26da` 完成 V8、管理员手动重试和过期扫描。领取时由 MySQL 递增执行编号并设置 UTC 有效期，默认 120 秒。终态按租户、任务、编号、状态和有效期核对。最多执行三次。重试保留原任务 ID、创建时间和幂等键。 [执行与结果契约](PROJECT_CONTEXT.md#执行同步任务与查询结果) · [重试接口](PROJECT_CONTEXT.md#重试失败任务)

- **回归。** Maven Wrapper 关闭 MySQL 时 198 项中 154 项通过、0 失败、0 错误、44 项跳过。隔离 MySQL 8.0.42 真实回归启动时从 V7 升 V8，205 项中 204 项通过、0 失败、0 错误，仅跳过演示账号初始化。同步任务 Web 26 项与 MySQL 集成 17 项全部通过。 `pnpm build` 通过。
- **受控并发与事务。** 测试替身让 `mock-acct-a` 首次读取失败、第二次恢复真实模拟读取，同一任务成功写入资源。`mock-acct-fail` 持续失败，覆盖两次重排后的次数上限。两条并发请求在实际重排 SQL 前会合，结果为一次 `200` 和一次 `409`。越权和陈旧请求前后的任务记录逐字段相同。测试以数据库时间推动有效期，分别验证扫描前已过期的同编号执行、重排后迟到的旧编号执行。旧结果回滚，旧读失败也无法改写新的 `RUNNING`。
- **独立进程重启。** 在隔离演示库用 V7 创建遗留 `RUNNING`，V8 扫描将其标为 `FAILED / SYNC_EXECUTION_INTERRUPTED`。另用测试替身阻塞新领取任务的适配器读取，以 22 秒有效期运行，确认任务已提交为 `RUNNING` 后强制终止进程。终止后查库仍有约 21 秒有效期。启动新的 JVM 连接同一 MySQL，等待数据库有效期届满后，调度器将原任务标为 `FAILED / SYNC_EXECUTION_INTERRUPTED`。该流程未手工修改新任务有效期。
- **浏览器。** 通过本机隔离代理 `http://127.0.0.1:5190/` 连接真实后端。甲公司 `ADMIN` 看到中断原因与执行次数，请求携带编号 1 并获 `200`。刷新后同一任务 ID 显示第 2 次执行成功并读到两条资源。乙公司 `MEMBER` 只看到自己的失败任务，页面没有重试入口。代理收到另一条重试的后端 `200` 后挂起响应，切到乙时观察到旧请求取消，乙的单份结果和反馈均保持正常。

Day 18 已验收，2026-12-12 独立提交为 `d262c5e`，提交信息为 `feat: add sync job retries and execution lease recovery`。Day 19 接入操作审计。 [路线图](ROADMAP.md#25-个工作日的全栈演示计划)

## Day 19 · 操作审计

2026-12-12 基于 Day 18 提交 `d262c5e` 完成操作审计，属于第四周第 4 个开发日。**功能与技术验收通过。** 独立提交为 `d184dfb`，提交信息为 `feat: add tenant-scoped operation auditing and audit log viewer`。随后进入 [Day 20 双企业联调](#day-20--双企业联调与第四周验收)。

### 设计与实现

| 步骤 | 已完成 |
| --- | --- |
| Step 1 · 方案 | 审查同步、云账号和租户调用链。确定独立 `audit` 领域、六类首版事件、业务与审计同事务、租户管理员分页查询，以及工作台状态设计。 [决策记录](DECISIONS.md#day-19-操作审计决策) |
| Step 2 · 写入 | 新增 V9 `audit_log`、类型化事件和事务内写入。接入账号登记、任务创建、重试、执行成功、执行失败和中断恢复。补充审计回滚、并发和迟到执行测试。 [写入链路与事务](PROJECT_CONTEXT.md#写入链路与事务) |
| Step 3 · 查询与展示 | 实现管理员查询 API、字符串游标、UTC 时间映射和 React 审计面板。新增 Web、SQL 绑定与真实 MySQL 查询测试。 [审计查询接口](PROJECT_CONTEXT.md#审计查询接口) |
| Step 4 · 集成验收 | 在 MySQL 8.0.42 隔离副本和新建空库验证迁移，执行真实数据库全量回归和浏览器联调。审计首屏挂起与管理员降权两个专项最初失败。 |
| Step 4.1 · 缺陷修复 | 仅修改前端。审计请求增加 10 秒等待上限，权限拒绝触发受限角色复核。重新构建并用同一隔离演示库复验，两个专项均通过并关闭。 |

### 验证命令与结果

使用 JDK 17 和 Maven Wrapper。Step 2、Step 3 在关闭 MySQL、演示账号初始化、Flyway 和数据源自动配置的条件下运行以下命令。

```powershell
.\mvnw.cmd --offline --batch-mode --no-transfer-progress `
  '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' `
  '-Dspring.flyway.enabled=false' `
  '-Dspring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration' test
```

Step 4 使用已配置的隔离 `mysql-it` 数据源执行全量回归，启用 MySQL 集成测试，关闭演示账号初始化及同步调度器。

```powershell
.\mvnw.cmd --offline --batch-mode --no-transfer-progress `
  '-Dcloudops.mysql.integration=true' '-Dcloudops.demo.init=false' `
  '-Dcloudops.sync.execution.enabled=false' test
```

| 步骤 | 总数 | 通过 | 跳过 | 失败 | 错误 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Step 2 · 无数据库回归 | 221 | 172 | 49 | 0 | 0 |
| Step 3 · 无数据库回归 | 243 | 192 | 51 | 0 | 0 |
| Step 4 · 真实 MySQL 全量回归 | 252 | 251 | 1 | 0 | 0 |

Step 4 的 Surefire 报告于 2026-12-12 10:37 生成，唯一跳过的是 `LocalDemoAccountInitializationTest`。审计写入、查询 Web 和真实库集成、同步、云账号、资源导入及上下文冒烟测试均通过。Step 3、Step 4 和 Step 4.1 在 `frontend` 目录执行 `pnpm build`，TypeScript 检查与 Vite 生产构建均通过。Step 4.1 未重跑后端数据库全量回归，后端验收沿用 Step 4 的结果。

### MySQL 与事务验收

- 既有隔离测试库及演示库的副本均从 V8 升到 V9，独立空库按顺序应用 V1–V9。后续启动确认处于 V9，无待执行迁移。原有数据库服务未在本轮直接升级，演示环境实际版本须在部署前确认。
- 用 `CHECKSUM TABLE` 对照演示副本迁移前后七张既有业务表，校验值一致，迁移后 `audit_log` 为 0 行，无历史回填。V8 预置的 `PENDING` 任务升级后正常执行成功，已过期的 `RUNNING` 任务恢复为 `FAILED / SYNC_EXECUTION_INTERRUPTED`。
- 核对 `audit_log` 的 InnoDB 表、`DATETIME(6)`、主键、租户外键、事件联合唯一键、分页索引和 actor、target、action、outcome 四项启用的 `CHECK`。真实查询验证了超出 JavaScript 安全整数范围的字符串 ID、微秒 UTC 时间和 `Cache-Control: no-store`。
- 真实 MySQL 验证六类动作及对应业务状态。重复登记、同键并发提交、重试竞争和并发过期扫描没有重复审计。人工重试保留任务 ID 和失败编号，真实操作者与原发起人独立记录。受控审计插入故障验证账号登记、任务创建、手动重排和三类同步终态回滚。单条过期候选失败时同批其他候选继续，解除故障后重新扫描可恢复。迟到结果和迟到异常均未改写新执行或产生错误审计。
- 对事务提交结果不确定的情况，以单元测试在提交调用注入 `TransactionSystemException`，确认不会追加普通失败更新或失败审计。真实提交瞬间断连未实测。
- 对首页及带游标续页的 Mapper 查询执行 `EXPLAIN`。样本 37 条审计、4 个有记录的租户，甲企业占 33 条。两种查询均选用 `PRIMARY` 逆序扫描并过滤租户，首页估算扫描 23 行，续页范围扫描估算 14 行。这组样本未用于推断大规模查询性能。

[写入事件验收](../src/test/java/com/cloudopshub/sync/controller/SyncJobIntegrationTest.java) · [查询集成测试](../src/test/java/com/cloudopshub/audit/controller/AuditLogQueryIntegrationTest.java) · [提交异常单测](../src/test/java/com/cloudopshub/sync/service/SyncJobRunnerTest.java)

### 浏览器联调与专项复验

使用真实 Spring Boot API、Vite 的生产构建预览和已应用 V9 的隔离演示副本，通过本机代理控制故障与延迟。登录、会话刷新、管理员与普通成员切换、六类事件与操作者展示、首屏 20 条、加载更多、末页和空状态通过。管理员之间切换未保留上一企业数据，普通成员没有主动发起审计请求。实际后端返回会话失效 `401` 和权限拒绝 `403`。代理模拟首屏及续页 `503` 后，验证了重试、原游标透传、保留旧记录和刷新取消在途续页。另核对大整数 ID 和 UTC 微秒值在浏览器中保持原值。

| 专项 | Step 4 首次结果 | Step 4.1 修复与复验 |
| --- | --- | --- |
| P1 · 审计首屏挂起 | **实际失败。** 请求挂起 15.252 秒后仍在加载，刷新禁用，原企业内无法恢复。 | **实际通过。** 加入 10 秒等待上限，首屏、手动刷新和续页分别约 10.043、10.044、10.059 秒退出等待并取消请求。原企业可直接重试。续页保留 20 条和原游标，双击重试仅发起一次有效请求，追加至 33 条且无重复。切换后等待越过原超时点并释放迟到响应，新企业数据与提示均保持正确。 |
| P2 · 管理员降权后角色未同步 | **实际失败。** 真实后端返回审计 `403` 后列表清空，顶部仍显示 `ADMIN`，部分管理员入口仍可见。 | **实际通过。** 真实审计 `403` 触发角色复核，真实角色接口确认 `MEMBER`。顶部更新，审计及添加成员、登记账号、发起同步、重试任务四项入口隐藏。保留 2 条资源和 3 条同步任务可读，直接越权登记返回真实 `403`，查库新增 0 条。 |

持续代理审计 `403` 场景共收到两次拒绝，服务端角色仍返回 `ADMIN`。页面只自动复核一次，随后等待人工重试。角色复核请求在企业切换时被取消，迟到角色未覆盖新企业。角色复核的 `401`、`403` 和 `503` 分支通过代理验证，会话退出、受保护内容清理和人工恢复均符合预期。清除浏览器会话后，真实审计 `401` 另经复验。

Step 4 回归数据已清理，测试库业务表校验值与基线一致，演示副本保留复盘数据。Step 4.1 复验结束后独立确认专用测试用户恢复为 `ADMIN`，再清理本次新增用户、成员关系、临时数据库账号及凭据。原演示管理员角色保持 `ADMIN`。两轮均停止本次启动的 Spring Boot、Vite、浏览器及临时 MySQL，原有服务继续运行。

### 后续事项

- 尚未专项验证大规模审计查询性能和多批次持续失败任务的扫描公平性。真实提交瞬间断连仍待验证。
- 同步任务重试请求及角色查询长期挂起时的恢复待查。同企业角色重查重新挂载资源面板的筛选表现见 Day 20 的 E08 记录。
- 原演示环境的实际迁移版本在部署前确认。企业创建及添加成员审计属于后续扩展。建议 Day 21 整理可复现的浏览器验收流程。
- 上述待办按其对演示和发布的影响评估。 [Day 20 验收](#day-20--双企业联调与第四周验收)

## Day 20 · 双企业联调与第四周验收

2026-12-12 基于 Day 19 提交 `d184dfb` 完成双企业联调和首次完整业务演示。**第四周业务与技术验收通过。** 联调使用现有业务代码、测试、配置和迁移，验收工具与夹具保存在仓库外。准备阶段的 Maven Wrapper 离线 `compile` 和前端 `pnpm build` 均通过。Day 20 未修改正式业务代码，未重新执行完整后端回归。Day 20 文档交接已提交为 `50e833e`（`docs: record Day 20 acceptance and week four handoff`）。

### 演示角色与数据基线

在真实 Spring Boot、MySQL 8.0.42 和浏览器中验收。原专项验收库与新中文演示库各自从空库应用 Flyway V1–V9，再次启动均无待执行迁移。新库使用独立数据库、后端和代理，复验后原库业务快照一致，原验收证据保留。两个环境均使用 `MOCK` 数据。

| 演示身份 | 甲企业 | 乙企业 | 用途 |
| --- | --- | --- | --- |
| A | `ADMIN` | `MEMBER` | 同一用户跨企业角色差异、甲的登记与同步 |
| B | `ADMIN` | `ADMIN` | 乙的登记与同步、重试 A 的任务、跨企业审计查看 |
| C | 无成员关系 | 无成员关系 | 空企业列表及服务端权限拒绝 |
| D | `MEMBER` | 无成员关系 | 初始为未加入企业的平台用户，由 A 通过页面添加到甲 |

| 最终基线 | 企业 | 成员 | 账号 | 资源 | 任务 | 审计 |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| 原专项验收库 | 甲 | 3 | 22 | 21 | 5 | 36 |
| 原专项验收库 | 乙 | 2 | 1 | 2 | 1 | 3 |
| 新中文演示库 | 甲 | 3 | 22 | 21 | 3 | 30 |
| 新中文演示库 | 乙 | 2 | 1 | 2 | 1 | 3 |

原专项验收库的甲失败任务已执行第 3 轮并达到重试上限。新中文演示库的对应任务停在第 2 轮，仍可演示一次人工重试，`mock-acct-fail` 继续返回 `CLOUD_READ_FAILED`。新库甲资源分页为 20+1、审计分页为 20+10，乙各有 2 条资源和 3 条审计。演示按登录与切换企业、成员管理、资源筛选、同步与重试、审计归属的顺序回放。 [资源与模拟场景](PROJECT_CONTEXT.md#工作台与验收样例) · [审计契约](PROJECT_CONTEXT.md#操作审计)

### 实测结果与证据边界

| 步骤 | 结果与证据 |
| --- | --- |
| Step 1 · 方案 | 确定双企业角色与业务链路，建立 44 项验收矩阵，覆盖登录与企业管理、云账号与资源、同步、审计和异常体验。 |
| Step 2 · 环境 | 在 MySQL 8.0.42 空库核验 Flyway V1–V9，初始化四个身份、20 个预置账号、19 条分页资源和短租约任务。准备阶段关闭调度器，乙企业账号、资源、任务和审计均为空。 |
| Step 3 · 业务链路 | 真实浏览器与 API 核对登录和会话恢复、企业切换、添加 D 与重复 `409`、模拟账号登记、同步终态、资源组合筛选与分页。甲的「甲-网关」和乙的「乙-应用」同为 `vm-001`，内部 ID 与归属不同，甲再次同步时乙的记录及最近发现时间不变。调度启动后，过期任务变为 `FAILED / SYNC_EXECUTION_INTERRUPTED`，对应审计仅一条。 |
| Step 4 · 专项 | 合法会话直调无权操作返回真实 `403` 且零写入，跨企业对象与不存在对象返回同形 `404`，跨企业审计游标仍只读当前企业。真实降权触发审计 `403` 和角色复核，合法读取保留，随后独立核对恢复 `ADMIN`。任务第 3 轮失败后移除重试入口，陈旧轮次与封顶后请求返回 `409`。独立会话失效后的真实 `401` 清空工作台。代理验证企业切换取消旧资源、任务、审计与角色请求，资源续页 `503` 同游标恢复，审计续页挂起约 10.093 秒后保留记录和游标并能重试。代理角色复核 `503` 后仅自动复核一次，人工恢复成功，原资源筛选被重置。 |
| Step 5 · 夹具与补证 | 默认源文件启动把 UTF-8 Java 源文件按 Windows JDK 17 的 GBK 解码，探针复现字节与旧库一致。临时工具改为 `javac -encoding UTF-8` 编译、`java -Dfile.encoding=UTF-8` 运行，在独立新库核清 2 个企业、20 个预置账号、19 条分页资源的中文名称。R01 与 S02 在新库补齐原始网络证据。 |

- **R01 账号登记。** A 在甲登记 `mock-acct-a` 和 `mock-acct-fail`，B 在乙登记 `mock-acct-b`。三个浏览器原始响应头与真实后端均为 `201`，各有账号、租户、页面成功反馈和一条登记审计。Step 3 漏采的成功响应由 Step 5 独立复验补齐。
- **S02 同页幂等。** Step 4 分段取证缺少同一次连续流程。Step 5 由原页面正常生成键，后端真实 `201 PENDING` 后代理仅对首次响应返回模拟 `503`。原页面、原会话快速双击重试只发出一个同键请求，后端真实 `200` 返回原任务 ID。最终成功读取 2 条，数据库仅有一条对应任务、一条创建审计和一条成功审计。
- **六类审计。** 对照业务对象、轮次和租户，验收账号登记、任务创建、执行成功、执行失败、手动重试和执行中断。手动重试记录 B 为实际操作者、A 为原始发起人。失败、中断和成功终态记录系统操作者。

44 项矩阵最终为 **41 项 Day 20 累计实际完整通过、3 项历史复用、0 项待补证**。S10 复用 Day 18–19 的并发与迟到执行证据，U10 复用 Day 19 的审计回滚、提交结果不确定模拟及字段边界证据，E05 复用 Day 19 Step 4.1 的持续 `403` 受限复核证据。Day 19 真实 MySQL 全量回归的 252 项中 251 项通过、1 项跳过属于历史记录。Day 20 的结果来自浏览器响应、受控代理记录、迁移日志与只读数据库快照。 [Day 18 验收](#day-18--失败重试与中断恢复) · [Day 19 验收](#day-19--操作审计) · [Day 20 验收决策](DECISIONS.md#day-20-联调与验收决策)

### 第五周交接与剩余风险

- Day 21 先做后端回归、前端类型检查及构建，整理可复现的浏览器关键流程和脱敏采证方式，再评估适合自动化的部分。
- E08 的同企业角色复核恢复后筛选重置列为第五周体验优化候选。继续检查同步任务重试请求及角色查询长期挂起后的恢复，按复现影响确定优先级。
- 并发、执行轮次和迟到保护已有历史验证。多批次持续失败时的扫描公平性、真实提交瞬间断连和大规模审计查询性能仍待专项评估。
- 评估临时演示工具的长期维护方式，验证同源部署、干净检出、隔离库迁移及数据初始化，再完成最终演示。共享或正式演示环境的实际 Flyway 版本在部署前单独核对。 [第五周路线图](ROADMAP.md#第五周入口)

## Day 21 · 综合质量验收

2026-12-12 从 Day 20 提交 `50e833e` 导出独立源码副本完成实测，2026-12-13 完成证据复核与文档交接。**Day 21 技术验收通过。** 正式业务代码、既有测试、项目配置、依赖和迁移沿用原基线。 [自动化决策](DECISIONS.md#day-21-自动化验收决策) · [运行手册](ACCEPTANCE.md)

### 后端回归与前端构建

| 项目 | 实测结果与证据 |
| --- | --- |
| Step 2 后端全量回归 | Maven Wrapper 以隔离设置离线执行 `test`，启用 `cloudops.mysql.integration` 与 Flyway，关闭演示初始化和同步调度。退出码 `0`。本轮生成的 Surefire XML 共 23 个测试类、252 项，251 通过、1 跳过、0 失败、0 错误。9 个常规 MySQL 集成测试类共 58 项全部通过。 |
| Step 2 隔离与数据清理 | Spring 上下文冒烟测试继续使用原有无数据库配置。唯一跳过的 `LocalDemoAccountInitializationTest` 由 `cloudops.demo.init=false` 控制。专用 MySQL 8.0.42 回归库 Flyway V1–V9 成功、无失败版本，8 张业务表的测试数据零残留。 |
| Step 3 前端 | `pnpm install --frozen-lockfile --offline`、`pnpm exec tsc --noEmit --project tsconfig.json`、`pnpm run build` 均退出 `0`。严格检查包含前端源码和 `vite.config.ts`。Vite 产物为 HTML、JavaScript 和 CSS 共 3 个文件，合计 284753 字节。安装和构建无警告，静态检查未发现源映射、本机开发地址或敏感配置进入产物。 |
| Step 4B 后端打包 | 首次离线 `package` 因 `maven-jar-plugin:3.4.2` 所需的 6 个 JAR 未缓存而退出 `1`。联网补齐后成功，随后再次离线打包成功，退出码均为 `0`，两次 JAR 的 SHA-256 均为 `4d8a660ae2a6341e4562c62475342e89acdb5b3f4304aa7e7309853a0ddb9767`。打包使用 `-DskipTests`，回归证据来自 Step 2。Step 2 的 Surefire 报告与 Step 3 的 `dist` 哈希在打包前后一致。 |

### 两轮真实浏览器冒烟

Step 4A 将浏览器冒烟工具整理到 `tools/acceptance`。Step 4B 通过同一仓库入口串行完成两轮，两套数据库均从空库迁移到 V9，分别使用本轮专用账号、独立浏览器会话和回环后端及网关。两轮各 **A01–A10 全部通过、退出码 0**，完整执行耗时 67.14 秒和 59.97 秒。清理报告与外部端口复查均确认本轮进程已退出。A03 在有效 CSRF 下收到真实 `403`，A04 三次登记各为真实 `201`，A08 重试为 `200`，A10 退出为 `204`、随后受保护读取为 `401`。

- A07 记录真实请求的账号、地区、状态和游标，验证 `20+1` 分页且无重复、北区 `RUNNING` 命中 `vm-001`、`STOPPED` 无匹配、清空筛选后请求移除原条件且恢复首屏 20 条。
- A09 先按动作、目标及必要轮次核对唯一性，再校验企业、操作者、原发起人、轮次、结果和失败码。失败任务无同轮成功审计，创建与重试无多余记录。失败截图按实际 A/B 会话归属，限同源工作台且无密码输入框。

两轮独立只读数据库快照均得到下列结果。两家企业的 `vm-001` 各自归属正确。故障任务两轮均为 `CLOUD_READ_FAILED`，B 是重试操作者，A 是原发起人。

| 企业 | 成员 | 账号 | 资源 | 任务 | 审计 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 甲，每轮 | 2 | 3 | 21 | 2 | 9 |
| 乙，每轮 | 2 | 1 | 2 | 1 | 3 |

甲的 9 条审计含 3 条登记、2 条创建、1 条成功、2 条失败和 1 条重试。乙的 3 条分别为登记、创建和成功。Day 20 两套演示库及 Step 2 回归库的只读快照前后哈希一致，原演示服务监听进程一致。原始报告包括 Surefire XML、迁移历史、构建产物清单、逐项浏览器结果、运行和清理记录、数据库只读快照，均按验收轮次在仓库外保留。

Day 20 的 44 项历史矩阵保持 41 项累计实际通过、3 项历史复用、0 项待补证。Day 21 的 10 项是关键路径冒烟范围，S02 同页故障重放、真实降权、执行租约中断等仍以各自专项证据为准。验收后端由脚本解压 JAR 并使用专用入口启动，正式 `java -jar` 与部署配置仍待验收。

### 已关闭问题

| 问题 | 修复与复核 |
| --- | --- |
| Maven 离线打包缺少依赖 | 按现有 POM 和插件联网补齐缓存，重复离线打包成功，两次成功产物哈希相同。 |
| JVM 监听 PID 与启动进程不符 | 第一轮首次造数后，Oracle 的 Windows Java 启动器派生了另一个 JVM，运行被归属检查拦下。改为使用 `java.home` 中的实际 JDK 程序。原失败库留存，两轮成功验收均核对到应用 PID 与监听者一致。 |
| PowerShell 变量名冲突 | 替代库首次运行在准备阶段因局部变量名与只读 `$HOME` 冲突退出。改用独立变量名，独立确认替代库仍为零表后完成该轮。两次中断均发生于浏览器启动前，保留结构化记录。 |

### 剩余风险与 Day 22 交接

P1 为优先复现的关键操作阻塞风险，P2 为影响完成体验或在特定故障条件下可能影响恢复的风险，P3 为后续专项验证和维护工作。现有证据未发现阻止已验收流程的缺陷。

| 优先级 | 事项 | 证据、影响与下一步 |
| --- | --- | --- |
| P1 | 同步重试请求长期挂起 | A08 已验证真实重试成功提交及失败终态。源码中重试随组件卸载取消，但当前无独立等待上限，响应悬挂可能让重试按钮持续禁用。Day 22 先复现，再检查超时后刷新任务状态、避免重复提交及迟到响应隔离。 |
| P1 | 角色查询长期挂起 | Day 20 验证了角色复核错误后的人工恢复与企业切换。当前角色查询可在切换时取消，但无独立等待上限，原企业可能持续处于加载态。Day 22 先验证同企业的超时和人工恢复，保持管理员入口按当前服务端角色展示。 |
| P2 | E08 同企业角色恢复后筛选重置 | Day 20 已观察到资源筛选在角色复核恢复后清空。Day 22 评估仅在同企业保留合法筛选的影响，并验证切换企业时隔离状态。 |
| P2 | 键盘操作与前端错误状态 | A01–A10 覆盖主要业务页面及部分错误响应，仍需专项检查 Tab/Enter、焦点可见和错误反馈、禁用状态、会话失效后焦点恢复。 |
| P2 | 多批次任务扫描公平性 | 历史证据覆盖租约、迟到保护和单次故障恢复。过期扫描按时间和 ID 取前 20 条，前批长期回滚时后批能否及时处理仍待专项验证。 |
| P2 | 真实事务提交瞬间断连 | 历史单测注入提交结果不确定异常，真实断连场景待验证。后续在专用隔离环境核对终态、资源及审计一致性。 |
| P3 | 工具平台与维护 | 实测为 Windows、PowerShell、Node.js、Edge CDP。随工具版本变化复核 CDP 行为和界面选择器，跨平台及 CI 接入按需求评估。大规模审计查询性能仍待独立专项。 |
| P3 | 测试库、账号及临时证据清理 | 两轮进程已关闭，回归库、成功及失败冒烟库和证据按复盘要求保留。复盘后按运行登记清单核实归属、保留期限和证据归档，经授权后处理本轮临时库、账号及本机浏览器配置。 |

Day 22 优先复现两个长时间无响应场景，并补查键盘和错误状态。E08 按复现影响评估。部署、干净环境复现与最终演示沿用 Day 23–25 计划。 [第五周路线图](ROADMAP.md#第五周入口)

## Day 22 · 工作台超时修复与回归

2026-12-13 基于 `2a7e60d` 的故障复现修复同步重试、企业角色首查及 `403` 后自动复核。沿用工作台 10 秒等待上限。同步重试结果未确认时自动刷新任务和资源，依据返回的执行编号与可重试状态重新展示操作。任务刷新本身也有等待上限。角色超时后可人工重查，角色确认前保持管理员入口隐藏。取消旧请求保持静默，服务端权限拒绝和真实 `401` 沿用既有处理。

专项在独立 MySQL 8.0.42、回环代理及 Edge 中通过六个场景。同步重试转发前、后端已接受后分别约 9.991 秒、9.942 秒退出等待。转发前快照中观察任务仍为第 1 轮，零重试审计。接受后真实 `200` 被扣住，超时刷新读到第 2 轮，仅一条重试审计，旧编号真实 `409`，无自动重复提交。角色首查覆盖全新登录后自动选择首家企业，约 10.011 秒可人工恢复。代理审计 `403` 后复核约 10.010 秒可恢复，重复拒绝仍只有一轮自动复核。还验证了 Tab/Enter、正常读写、真实成员拒绝，以及在工作台收到真实 `401` 后退回登录。

跨企业切换时，代理持有的旧重试请求或旧角色响应被浏览器取消，乙企业保持 `MEMBER`，无旧提示。角色复核使用代理制造的 `403`，服务端角色查询和权限对照为真实响应。未强制交付已取消连接上的旧响应，未重做真实降权。E08 同企业复核后资源筛选重置留作体验候选。

- 真实 MySQL 后端全量回归保持 23 类、252 项，251 通过、1 项预期跳过、0 失败、0 错误。9 类常规 MySQL 集成测试共 58 项全部通过。唯一跳过为关闭演示初始化开关时的 `LocalDemoAccountInitializationTest`。新库 V1–V9 迁移成功，清理后 8 张业务表零残留。
- 冻结锁文件离线安装、TypeScript 严格检查及 Vite 生产构建通过。仓库中的 A01–A10 在另一独立库 10/10 通过。专项首轮采证过程中 CDP 回车未触发按钮，补齐回车输入事件后在新库重跑，保留首轮证据。

## Day 23 · Spring Boot 同源部署

2026-12-13 在独立源码副本中用 Maven Wrapper 和 pnpm 重新打包，使用独立 MySQL 空库执行 V1–V9、初始化 MOCK 夹具。正式入口的监听进程确认由 JDK 17 的 `java -jar` 启动，在同一回环端口提供 Spring MVC 静态首页、JS/CSS 和 `/api/v1`，并启用同步调度。

首页和生产资源返回 `200`。真实未登录读取返回 `401`，缺少 CSRF 的写请求返回 `403 CSRF_INVALID`。本机 HTTP 会话 Cookie 使用 `HttpOnly`、`SameSite=Lax` 与根路径，演示入口显式关闭 `Secure`。浏览器在此正式入口通过 A01–A10，包括登录、刷新恢复、退出与租户隔离。只读 SQL 核对甲企业 2 成员、3 账号、21 资源、2 任务、9 审计，乙企业 2 成员、1 账号、2 资源、1 任务、3 审计。 [部署与演示手册](DEPLOYMENT.md)

## Day 24 · 干净检出复现

2026-12-13 将超时修复、部署工具和运行说明固定为本地候选 `d11876f86732ce5133f4c805d740e9a10906d1ff`。通过 `git archive` 导出，没有复用生成目录。使用本机依赖下载缓存重新冻结安装、严格类型检查、构建生产 `dist` 并打包可执行 JAR。使用另一专用空库、回环端口和新的 Edge 会话，按手册完成迁移、初始化及正式启动。

浏览器在正式入口的十项检查全部通过，包括刷新会话、双企业角色、正常同步、失败重试、审计和退出。只读 SQL 确认 Flyway V9，甲乙同名 `vm-001` 分别归属各租户，失败任务保持同一 ID 并推进至第 2 轮，唯一重试审计记录 B 为操作者、A 为原发起人。原始产物哈希、HTTP、浏览器及 SQL 证据按轮次保存在仓库外。

## Day 25 · 最终演示与交付

2026-12-13 按哈希复用 Day 24 候选 `d11876f` 的干净构建，在另一个专用空库迁移 V1–V9 并使用正式 `java -jar` 完成模拟云双企业演示。浏览器 A01–A10 全部通过，保留正常同步与失败任务、重试审计、乙普通成员页面的脱敏截图。SQL 独立核对甲乙分别为 2/3/21/2/9 和 2/1/2/1/3，对应成员、账号、资源、任务和审计。两家企业的 `vm-001` 内部 ID 不同，只有一条重试审计且记录实际操作者和原发起人。 [演示步骤与故障排查](DEPLOYMENT.md)

本机演示进程验收后关闭，专用数据库及脱敏证据保留。Day 20 两套演示库、Day 21 回归库和 Day 22 Step 1 复现库的只读快照前后一致。候选之后的交付收尾只更新长期文档，运行文件以 Day 24 验证过的候选为准。

当前演示范围为 `MOCK` 与回环 HTTP。E08 资源筛选重置、大规模审计查询性能、多批次持续失败扫描公平性、真实事务提交瞬间断连和公网 HTTPS 未纳入本轮验收。Day 20 的 44 项矩阵、Day 22 挂起专项和正式入口的 A01–A10 保留各自证据边界。

## 后续更新

每次完成开发任务后记录日期、任务、可核实成果、实际检查、未覆盖项和下一步。先保留原始验证结果，再据此更新状态。有提交时附短哈希，有阻塞时注明解除条件。

## S1 · CI 与工程纪律（2026-12-18）

Day 25 交付后首个含金量优化切片，目标见 [S1 决策](DECISIONS.md#s1--ci-与工程纪律2026-12-18)。无新业务功能、无数据库迁移。

### 实际改动

- 新增 `.github/workflows/ci.yml`：`backend`（Maven 测试，`-Dcloudops.mysql.integration=true -Dcloudops.demo.init=false`）与 `frontend`（`pnpm install --frozen-lockfile` + `pnpm run build`）两个 job。
- `pom.xml` 新增测试依赖：`archunit-junit5:1.4.1`、`testcontainers-mysql`、`testcontainers-jdbc`（Testcontainers 版本由 Spring Boot 4.0.10 BOM 管理为 2.0.5）。
- 新增 `common.web.ApiErrorResponse` 与 `common.web.ApiResponses.error(...)`；删除 6 份重复的私有 `ApiError` record（5 个 Controller + `ApiSecurityConfiguration`）与 `tenant.dto.ApiErrorResponse`，并迁移 `AuditWriteExceptionHandler`、`AuthenticationController`、`TenantController`、`TenantMemberController` 使用共享类型。
- `TenantMemberController` 删除自有 `Pattern "[0-9]+"` + `parseTenantId`，改调 `ApiQueryParameters.parseId`；所有接口统一“无前导零正整数”ID 规则。`docs/PROJECT_CONTEXT.md` 角色查询契约同步注明 `007` 返回 400。
- 新增 `src/test/java/com/cloudopshub/ArchitectureTest.java`（6 项）：Controller 不得依赖 Mapper、Service 不得依赖 Controller、`common` 不得依赖业务领域、领域间不得访问他人 Mapper、`ApiError` 私有副本必须为 0 且 `common.web.ApiErrorResponse` 恰好 1 个、Controller 源码不得自带 ID 正则。
- 新增 `testsupport.MySqlTestContainerExtension`（`META-INF/services` 注册的 JUnit 扩展）：`@ActiveProfiles("mysql-it")` 的测试在未设置 `CLOUDOPS_MYSQL_IT_URL` 时自动启动 `mysql:8.0.42` 容器并经系统属性供 `application-mysql-it.properties` 解析；已有环境变量优先，容器起不来时抛带两个修复选项的 `IllegalStateException`。
- 新增 `testsupport.MySqlTestContainerExtensionTest`：本机无 Docker 时断言诊断消息同时包含 `CLOUDOPS_MYSQL_IT_URL` 与 `Docker daemon`。
- `TenantMemberControllerTest` 的无效 ID 参数化用例补入 `"007"`，锁定无前导零契约。
- `docs/PROGRESS.md` 开头与 `docs/ROADMAP.md`、`docs/PROJECT_CONTEXT.md` 头部补“口径说明”：25 个开发日是计划口径，git 日历跨度为 2026-12-05 至 2026-12-13（9 天、33 提交），项目由 AI 协作生成、无手工逐行代码。

### 实际检查

- 先红：新增 `ArchitectureTest` 首次运行 `errorResponsesUseTheSingleSharedType` 与 `controllersDoNotDeclareTheirOwnIdParsingRule` 失败（6 个 `ApiError` 副本、2 处 Controller 自带 ID 正则）。
- 浏览器与 Docker 不在本机可用环境；未运行 `pnpm run build`（本机无 Node/pnpm）与 MySQL 集成测试（本机无 Docker、未设置 `CLOUDOPS_MYSQL_IT_*`）。

### 验证命令与结果

```powershell
.\mvnw.cmd --offline --batch-mode --no-transfer-progress `
  '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test
```

| 范围 | 总数 | 通过 | 跳过 | 失败 | 错误 |
| --- | ---: | ---: | ---: | ---: | ---: |
| S1 后无数据库全量回归 | 252 | 201 | 51 | 0 | 0 |

25 个测试类（含新增 `ArchitectureTest` 6 项与 `MySqlTestContainerExtensionTest` 1 项）；51 项跳过均为按开关跳过的 MySQL 集成与演示账号初始化测试。`ArchitectureTest` 先红后绿，`TenantMemberControllerTest` 30 项通过（含 `007`）。

### 未覆盖项与下一步

- CI 与 Testcontainers 的**容器路径**尚未由本机验证，需首次推送后看 GitHub Actions 结果；本机仅验证了无 Docker 时的回退诊断分支。
- 前端构建与浏览器冒烟未在本轮重跑（本机无 Node/pnpm）。
- 工作区原有未提交内容（`AGENTS.md` 重写、`.agents/`、一个异常命名的未跟踪文件）未纳入本轮提交。
- 下一步：推送后观察 CI 绿态；随后进入 S2（V10 审计扩展与成员角色变更并发不变量），每项仍按「ADR → 失败测试 → 实现 → PROGRESS」闭环。

## S2 · V10 审计扩展：创建企业与添加成员（2026-12-18）

S1 之后的第二个切片，目标见 [S2 决策](DECISIONS.md#s2--v10-审计扩展创建企业与添加成员2026-12-18)。补齐 Day 19 明确留待后续的创建企业、添加成员审计；角色修改与“最后一名管理员”并发不变量留到 S3。

### 实际改动

- 新增 `V10__extend_audit_log_for_tenant_events.sql`：重建 `ck_audit_log_target`、`ck_audit_log_action`、`ck_audit_log_outcome`，允许 `target_type` 为 `TENANT`/`TENANT_MEMBER`，新增 `TENANT_CREATED`、`TENANT_MEMBER_ADDED` 两个成功动作（`USER` 操作、`execution_number=0`、`requested_by_user_id` 为空、`reason_code` 为空）。
- `AuditEvent`：新增 `Action.TENANT_CREATED`、`Action.TENANT_MEMBER_ADDED`、`TargetType.TENANT`、`TargetType.TENANT_MEMBER` 与工厂 `tenantCreated(tenantId, creatorId)`、`tenantMemberAdded(tenantId, callerId, memberId)`；构造器的既有不变量校验覆盖新动作。
- `TenantService.createTenant` 注入 `AuditLogWriter`，在插入企业与首位 `ADMIN` 后同事务 `audit.append(AuditEvent.tenantCreated(...))`；`TenantMemberService.addExistingUser` 注入 `AuditLogWriter`，在插入成员后同事务 `audit.append(AuditEvent.tenantMemberAdded(...))`。低层 `addMember` 不写审计，供 `createTenant` 与已有测试路径复用。
- 前端 `frontend/src/auth.ts` 的 `isAuditLogItem` 接受 `TENANT`/`TENANT_MEMBER` 的 `targetType`；`AuditLogsPanel` 增加“创建企业”“添加企业成员”动作标签与“企业”“成员关系”对象标签。
- 测试：`AuditLogWriterTest` 增加新工厂字段与非法形状用例；`TenantControllerTest`/`TenantMemberControllerTest` 断言审计追加；`TenantCreationIntegrationTest` 断言 `TENANT_CREATED` 行、清理顺序与“审计写失败回滚企业创建”；`TenantMemberIntegrationTest` 断并发添加只产生一条 `TENANT_MEMBER_ADDED`；`AuditLogQueryIntegrationTest` 把 `TENANT_CREATED` 纳入分页序列显式断言（并保留空列表企业场景）。`AuditLogControllerTest`/`CloudResourceControllerTest` 补 `AuditLogWriter` mock。
- `docs/PROJECT_CONTEXT.md` 审计章节更新为八类事件与新的 `target_type` 集合；`docs/DECISIONS.md` 追加 S2 ADR。

### 实际检查

- 先红：新增 `TenantMemberControllerTest`/`TenantControllerTest` 审计断言与 `AuditLogWriterTest` 新工厂调用在实现前分别因缺少 `tenantCreated`/`tenantMemberAdded`/新枚举而失败（编译或断言失败），实现后通过。
- 无数据库全量回归（本机 JDK 17、Maven Wrapper 3.10.2）：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**255 项，203 通过，52 跳过，0 失败，0 错误**（25 个测试类）。跳过项为按开关跳过的 MySQL 集成与演示账号初始化。
- 未覆盖项：本机无 `CLOUDOPS_MYSQL_IT_*` 环境变量与 Docker，V10 迁移与真 MySQL 集成测试（`TenantCreationIntegrationTest`、`TenantMemberIntegrationTest`、`AuditLogQueryIntegrationTest`）未在本机执行；前端无 Node/pnpm，未跑 `pnpm run build` 与浏览器冒烟。以上留待 CI（ubuntu + Testcontainers）或具备本地 MySQL 会话时复验。

### 下一步

- 推送后在 GitHub Actions 验证 V1–V10、Testcontainers 与新增集成测试；观察 `AuditLogQueryIntegrationTest` 新断言。
- 下一片 S3：成员角色修改/移除 + “最后一名管理员”并发不变量（条件更新裁决），沿用同一闭环。

## S3 · 成员角色修改与移除 + 最后一名管理员不变量（2026-12-18）

S2 之后的切片，目标见 [S3 决策](DECISIONS.md#s3--成员角色修改与移除--最后一名管理员不变量2026-12-18)。补齐成员管理的两个写操作并加入“企业至少保留一名管理员”的并发不变量；审计事件与前端成员管理页面按 ADR 明确不在本切片。

### 实际改动

- 新增异常 `TenantLastAdminRequiredException`（409 `TENANT_LAST_ADMIN_REQUIRED`）与 `TenantMemberNotFoundException`（404 `TENANT_MEMBER_NOT_FOUND`）。
- `TenantMemberMapper` 新增 `selectByTenantAndUserForUpdate`、`lockTenantAdminIds`（`ORDER BY id FOR UPDATE`）、`countOtherAdmins`、`updateRole`、`deleteByTenantAndUser`。
- `TenantMemberService` 新增 `changeRole` 与 `removeMember`：事务内先锁目标企业 `ADMIN` 行集合 → 锁调用者成员行并复核 `ADMIN` → 锁目标成员行（不存在/跨企业→404）→ 若目标为 `ADMIN` 且将变为非 `ADMIN` 或被移除则统计其余 `ADMIN`（0→409，零写入）；否则执行更新/删除并返回结果枚举（`ChangedMember.ROLE_UPDATED/UNCHANGED`、`RemovedMember.REMOVED/NOT_FOUND`）。同角色修改幂等返回 `UNCHANGED`。
- `TenantMemberController` 新增 `PUT /api/v1/tenants/{tenantId}/members/{userId}`（请求体 `{"role":"ADMIN"|"MEMBER"}`，成功 200 `{"tenantId","userId","role"}`）与 `DELETE /api/v1/tenants/{tenantId}/members/{userId}`（成功 204）。统一 ID 校验与错误码：`INVALID_TENANT_MEMBER_ID`、`INVALID_TENANT_MEMBER_INPUT`（`PUT` 时消息为“请提供有效的成员角色”）、`TENANT_MEMBER_NOT_FOUND`、`TENANT_LAST_ADMIN_REQUIRED`。
- 新增 DTO：`ChangeTenantMemberRoleRequest`（`@JsonCreator(DELEGATING)` 解析 JSON，非法角色落成 `@NotNull` 校验失败）、`TenantMemberRoleResponse`。
- 测试：`TenantMemberControllerTest` 新增 14 项（角色修改成功/幂等/最后管理员 409/目标不存在 404/非法角色 400/鉴权与 CSRF/无效 ID 400、移除成功 204/最后管理员 409/不存在 404/非管理员 403）；`TenantMemberIntegrationTest` 新增顺序不变量测试与并发降级测试（两个管理员并发互相降级，断言恰好一个成功、一个被拒、租户仍剩 1 名管理员）。
- `docs/PROJECT_CONTEXT.md` 新增“成员角色修改与移除接口”契约章节；`docs/DECISIONS.md` 追加 S3 ADR。

### 实际检查

- 先红：新增测试在实现前因缺少 `changeRole`/`removeMember`/新异常类/新 Mapper 方法而编译失败（`TenantMemberIntegrationTest` 报 `TenantLastAdminRequiredException` 等找不到）；实现后通过。
- 无数据库全量回归（本机 JDK 17、Maven Wrapper 3.10.2）：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**271 项，217 通过，54 跳过，0 失败，0 错误**（25 个测试类）。`TenantMemberControllerTest` 44 项通过；跳过项为按开关跳过的 MySQL 集成与演示账号初始化（含新增的 2 个真库集成用例）。
- 未覆盖项：本机无 `CLOUDOPS_MYSQL_IT_*` 与 Docker，S3 的真 MySQL 顺序/并发不变量用例（`roleChangeAndRemovalPreserveTheLastAdminInvariant`、`concurrentDemotionsNeverLeaveATenantWithoutAnAdmin`）与 V10 迁移未在本机执行；前端无 Node/pnpm，未跑构建与浏览器冒烟。留待 CI 或具备 MySQL 环境时复验。

### 下一步

- 推送后在 GitHub Actions 验证 S1–S3 全量（含 Testcontainers MySQL、V10 迁移、并发不变量用例）与前端构建。
- 下一片候选（按含金量排序）：S4 审计过滤（action/targetType/时间范围）+ 复合索引 + 大规模基准；S5 真实 HTTP 适配器 + Resilience4j + WireMock；S6 凭据加密与轮换；S7 可观测性。每片仍按「ADR → 失败测试 → 实现 → PROGRESS → 提交」。

## S4 · 审计查询过滤与复合索引（2026-12-18）

S3 之后的切片，目标见 [S4 决策](DECISIONS.md#s4--审计查询过滤与复合索引2026-12-18)。在既有 `id DESC` 游标分页之上增加可选 AND 筛选与对应复合索引；不改写分页契约，不引入新依赖。

### 实际改动

- 新增 `V11__add_audit_log_filter_indexes.sql`：`(tenant_id, action, id)`、`(tenant_id, outcome, id)`、`(tenant_id, target_type, id)`、`(tenant_id, occurred_at, id)` 四个复合索引。
- `AuditLogMapper.selectTenantPage` 改为动态 `<script>` 条件：`tenant_id` 必选，`action`/`outcome`/`targetType`/`occurredFrom`/`occurredTo`/`beforeId` 按非空追加并参数化，`ORDER BY id DESC LIMIT ?` 不变。
- `AuditLogQueryService.list` 增加 `AuditLogFilter`（`action`、`outcome`、`targetType`、`occurredFrom`、`occurredTo`，均可空；`NONE` 常量），`requireTenantAdmin` 仍在最前。
- `AuditLogController` 新增可选查询参数解析：枚举用 `Enum.valueOf`（大小写敏感），时间用 `Instant.parse` 并截断到微秒后转 UTC `LocalDateTime`；空串、非法值、`occurredFrom > occurredTo` 返回 `400 INVALID_QUERY_PARAMETERS`（校验先于成员查询，不产生任何 DB 调用）。
- 前端 `frontend/src/auth.ts` 新增 `AuditLogFilters` 类型并让 `readAuditLogs` 可选转发参数；`AuditLogsPanel` 筛选 UI 不在本切片。
- 测试：`AuditLogQuerySqlTest` 扩为 4 项（无过滤、动作/结果/对象类型、时间范围+游标、省略过滤）；`AuditLogControllerTest` 新增 5 组（过滤透传与分页形状、偏移时间归一 UTC、5 类非法值 400 且无 DB 交互、反向/空值范围 400）；`AuditLogQueryIntegrationTest` 新增 `filtersByActionOutcomeTargetTypeAndOccurredAtRange`（含组合无匹配与非法 action 400，按开关跳过）。
- `docs/PROJECT_CONTEXT.md` 审计查询契约补充 S4 筛选参数、索引与 400 触发条件；`docs/DECISIONS.md` 追加 S4 ADR。

### 实际检查

- 先红：实现前 `AuditLogControllerTest` 与 `AuditLogQuerySqlTest` 因 `selectTenantPage` 签名不匹配编译失败；实现后一组 SQL 断言过严（`occurred_at` 出现在 SELECT 列表）由测试修正为“仅检查 WHERE 子句”，最终通过。
- 无数据库全量回归（本机 JDK 17、Maven Wrapper 3.10.2）：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**283 项，228 通过，55 跳过，0 失败，0 错误**（25 个测试类）；`AuditLogControllerTest` 27 项、`AuditLogQuerySqlTest` 4 项通过。
- 未覆盖项：本机无 MySQL 与 Docker，V11 索引迁移、`AuditLogQueryIntegrationTest` 新过滤用例与 `EXPLAIN` 基准未在本机执行（`EXPLAIN` 基准脚本亦未入库）；本机无 Node/pnpm，未跑 `pnpm run build` 与浏览器冒烟；过滤 UI 未实现。

### 下一步

- 推送后在 GitHub Actions 验证 V11 迁移与过滤集成用例；有 MySQL 环境时补 `EXPLAIN` 四类查询（无过滤首页、按 action、按时间范围、组合）并记录结果。
- 下一片候选：S5 真实 HTTP 适配器 + Resilience4j + WireMock；S6 凭据加密与轮换；S7 可观测性；S8 Spring Session 多实例；S9 Playwright 进 CI；S10 k6 基准。

## S5 · 真实 HTTP 云适配器与弹性（2026-12-18）

S4 之后的切片，目标见 [S5 决策](DECISIONS.md#s5--真实-http-云适配器与弹性2026-12-18)。交付第二家 provider `HTTP`：探到真实网络的适配器，带超时、重试、熔断与失败分类，配 WireMock 故障注入测试。

### 实际改动

- 新增 `V12__allow_http_cloud_provider.sql`：重建 `ck_cloud_account_provider` 为 `provider IN ('MOCK','HTTP')`。
- 新增 `HttpCloudInstanceReader`（`@Component`，`@Autowired` 主构造器接收 `cloudops.cloud.http.base-url` 与超时/重试/熔断配置；包内构造器与 `forTesting` 工厂供测试）：`GET {baseUrl}/accounts/{externalAccountId}/instances`，JSON 数组解析（`JsonNode` 手写校验：id 字符集、name 非空且 ≤128 码点、region 正则、status 仅三值），`java.net.http.HttpClient` + `Retry`/`CircuitBreaker`（resilience4j 2.4.0，编程式）：仅对 5xx 与 IO 失败重试（默认最多 3 次），4xx 不重试，失败映射 `HTTP_READ_FAILED` 或 `INVALID_RESPONSE`。
- 新增 `CloudInstanceReaderRouter`（`@Primary` `CloudInstanceReader`）：`MOCK → MockCloudInstanceReader`、`HTTP → HttpCloudInstanceReader`，其余 provider 抛 `UNSUPPORTED_PROVIDER`。保留 `MockCloudInstanceReader` 为 bean，现有 `@MockitoSpyBean` 集成测试仍能拦截 MOCK 路径。
- `CloudInstanceReadException` 增加 `HTTP_READ_FAILED`、`INVALID_RESPONSE` 两个 `Reason` 与带 cause 的构造器。
- `CloudAccountService` 新增 `PROVIDERS` 集合与 `registerAccount(tenantId, callerId, provider, externalAccountId, displayName)`（`registerMockAccount` 委托它）；`RegisterCloudAccountRequest` 的 `provider` `@Pattern` 改为 `MOCK|HTTP`；`CloudAccountController` 调用 `registerAccount` 并传入 `input.provider()`。
- `pom.xml` 新增 `resilience4j-retry`、`resilience4j-circuitbreaker` 2.4.0（compile）与 `wiremock-standalone` 3.13.3（test）。
- 测试：`HttpCloudInstanceReaderTest`（WireMock 动态端口，7 项：200 成功、503→200 重试成功断言 2 次请求、持续 500 重试耗尽、404 不重试、坏 JSON、非法字段、超时；`verify` 用实例方法 `server.verify` 而非默认 8080 的静态方法）；`CloudInstanceReaderRouterTest`（3 项）；`CloudAccountControllerTest` 新增 `adminRegistersAnHttpProviderAccount`（32 项中通过）。
- `docs/PROJECT_CONTEXT.md` provider 约束与 HTTP 适配器说明；`docs/DECISIONS.md` 追加 S5 ADR。

### 实际检查

- 先红：新增 `HttpCloudInstanceReaderTest`/`CloudInstanceReaderRouterTest`/`CloudAccountControllerTest` HTTP 用例在实现前因 `HttpCloudInstanceReader`、`CloudInstanceReaderRouter`、`Reason.HTTP_READ_FAILED` 等不存在编译失败；实现后逐项转绿（期间修了三处测试自身问题：`server.verify`、router 构造器参数类型、`@Autowired` 解决双构造器 bean 实例化失败）。
- 无数据库全量回归（本机 JDK 17、Maven Wrapper 3.10.2）：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**294 项，239 通过，55 跳过，0 失败，0 错误**（25 个测试类；新增 `HttpCloudInstanceReaderTest` 7 项、`CloudInstanceReaderRouterTest` 3 项在列）。
- 未覆盖项：本机无 MySQL/Docker，V12 迁移与真库集成用例仍跳过（留待 CI）；本机无 Node/pnpm，前端构建与浏览器冒烟未跑；HTTP 适配器的分页读取、凭据/鉴权引用、按租户熔断/限流未实现（按 ADR 明示留待 S6+）。

### 下一步

- 推送后在 GitHub Actions 验证 V12、浏览器/前端构建与 S1–S5 全量。
- 下一片候选：S6 凭据加密与轮换；S7 可观测性（Micrometer/Tracing + Grafana）；S8 Spring Session 多实例；S9 Playwright 进 CI；S10 k6 基准。

### S5 收尾补验（2026-12-18 晚）

S5 首轮提交后复查 ADR，发现三条已承诺但未落地的项，补齐后再次验证：

- **熔断打开**：新增 `eventuallyOpensTheCircuitBreakerAndStopsCallingTheProvider`——连续 5 次 500（每次 2 次尝试，共 10 次请求）后熔断打开，第 6 次调用不再访问 provider（请求数仍为 10），仍映射 `HTTP_READ_FAILED`。
- **base-url 未配置**：新增 `failsFastWhenTheProviderBaseUrlIsNotConfigured`——空 base-url 时立即 `HTTP_READ_FAILED`，不发网络请求。
- **配置项显式化**：`application.properties` 增加 `cloudops.cloud.http.base-url`（空）、`connect-timeout-ms=1000`、`read-timeout-ms=2000`、`max-attempts=3`、`failure-rate-threshold=50`，与 `@Value` 默认一致，便于部署覆盖。

验证：`HttpCloudInstanceReaderTest` 9 项通过；无数据库全量回归 **296 项，241 通过，55 跳过，0 失败，0 错误**（较 S5 首轮 +2 项）。

## S6 · 凭据加密与密钥轮换（2026-12-18）

S5 之后的切片，目标见 [S6 决策](DECISIONS.md#s6--凭据加密与密钥轮换2026-12-18)。首版本地凭据存储：AES-256-GCM 加密、密钥版本与轮换，凭据不进入响应/日志/审计。按新节奏（实现+测试一起跑，未单独跑“先红”一轮）。

### 实际改动

- 新增 `V13__create_cloud_account_credential.sql`：`cloud_account_credential`（`cloud_account_id` 主键兼外键 `RESTRICT`、`tenant_id` 外键、`key_version INT > 0`、`ciphertext VARBINARY(2048)`、`created_at`/`updated_at`）。
- 新增 `cloudaccount.credential` 包：`CredentialCipher`（AES-256-GCM，每次加密随机 96-bit IV，密文 `[iv:12][ciphertext||tag]`，按版本解密）；`CredentialKeyring`（`cloudops.credentials.keys=<ver>:<base64>,...` 与 `active-key-version`，空配置允许、畸形配置构造期失败）；`CredentialStore` 接口与 `LocalCredentialStore`（`store`/`read`/`rotate`/`delete`，事务内 upsert、按租户隔离）；`CloudAccountCredentialMapper`（按 `(tenant_id, cloud_account_id)` 查询/插入/更新/删除）；`CredentialAccessException`。
- `application.properties` 增加 `cloudops.credentials.active-key-version=1` 与空的 `cloudops.credentials.keys=`（演示不配密钥，调用凭据存储时才失败）。
- `CloudopsHubApplicationTests` 补 `@MockitoBean CloudAccountCredentialMapper`。
- 测试：`CredentialCipherTest` 7 项（往返、密文不含明文、随机 IV 两次密文不同、错误密钥/篡改密文失败、旧版本密钥解密、缺失/错长/非 Base64 密钥、畸形密文）；`CredentialKeyringTest` 2 项（版本解析与 active 选择、空密钥环与畸形条目）；`LocalCredentialStoreTest` 4 项真库（密文不含明文+读回、缺失即失败、轮换保持明文、租户隔离；`@EnabledIfSystemProperty` 按开关跳过）。
- `docs/PROJECT_CONTEXT.md` 凭据说明更新为 S6 实现；`docs/DECISIONS.md` 追加 S6 ADR。

### 实际检查

- 按新节奏**未单独跑“先红”**：直接实现 + 写测试一起跑（`CredentialCipherTest`/`CredentialKeyringTest` 9 项通过；全量无数据库回归 **309 项，250 通过，59 跳过，0 失败，0 错误**）。
- 未覆盖项：本机无 MySQL/Docker，`LocalCredentialStoreTest` 4 项真库用例与 V13 迁移按开关跳过（留待 CI）；本机无 Node/pnpm，前端未改未构建；凭据输入 HTTP 接口、HTTP 适配器读取凭据、外部 KMS 引用未实现（按 ADR 明示留后续切片）。

### 下一步

- 推送后在 GitHub Actions 验证 V10–V13 迁移、Testcontainers、并发/过滤/凭据集成用例与前端构建。
- 下一片候选：S7 可观测性（Micrometer/Tracing + Grafana）；S8 Spring Session 多实例；S9 Playwright 进 CI；S10 k6 基准。

## S7 · 可观测性：指标与调度线程的关联标识（2026-12-18）

S6 之后的切片，目标见 [S7 决策](DECISIONS.md#s7--可观测性指标与调度线程的关联标识2026-12-18)。交付 Micrometer 业务指标、调度线程 `traceId` MDC 传播、Actuator `prometheus` 端点；按新节奏实现+测试一起跑。

### 实际改动

- `pom.xml` 新增 `io.micrometer:micrometer-registry-prometheus`（版本由 Boot 4.0.10 BOM 管理，1.16.9）。
- 新增 `common.observability.SyncMetrics`（注入 Boot 自动配置的 `MeterRegistry`）：`jobExecuted(outcome, duration)`、`jobClaimed()`、`retryQueued()`、`expiredRecovered()`、`auditQuery(duration)`、`cloudHttpRead(outcome, duration)`，低基数标签、不含 tenant/job ID。
- 新增 `common.observability.TraceContext`（`openScope()` 返回 AutoCloseable，生成 16 位十六进制 `traceId` 写入 MDC，关闭时恢复/清理；`currentTraceId()`）。
- 埋点：`SyncJobRunner`（claim 成功 `jobClaimed`，成功 `SUCCEEDED`、迟到回滚 `DISCARDED`、异常失败 `FAILED` 的 `jobExecuted` 与计时；`recoverExpired` 每条成功中断 `expiredRecovered`）；`SyncJobService.retry` 成功 `retryQueued`；`AuditLogQueryService.list` 计时 `auditQuery`；`HttpCloudInstanceReader.readVmInstances` 按 `ok/failed` 计时 `cloudHttpRead`。`SyncJobScheduler` 两个 `@Scheduled` 方法外层 `try (var scope = TraceContext.openScope())`，catch 日志附 `traceId`。
- `application.properties`：`management.endpoints.web.exposure.include=health,info,prometheus`、`management.endpoint.prometheus.enabled=true`。
- 测试：`SyncMetricsTest` 2 项、`TraceContextTest` 3 项（scope 设置/清理、嵌套恢复、重复 close 无害）；`SyncJobRunnerTest` 成功用例追加指标断言；`HttpCloudInstanceReaderTest`/`CloudInstanceReaderRouterTest`/`SyncJobRunnerTest` 适配 `SyncMetrics` 构造参数；`AuditLogControllerTest`/`SyncJobControllerTest` 补 `@MockitoBean SyncMetrics`。
- `docs/PROJECT_CONTEXT.md` 新增“可观测性”小节；`docs/DECISIONS.md` 追加 S7 ADR。

### 实际检查

- 按新节奏未单独跑“先红”。无数据库全量回归：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**314 项，255 通过，59 跳过，0 失败，0 错误**（含新增/改动的观测性单测；`SyncJobRunnerTest` 7 项、`SyncMetricsTest` 2 项、`TraceContextTest` 3 项通过）。
- 未覆盖项：本机无 MySQL/Docker，集成用例仍跳过；本机无 Node/pnpm，前端未改未构建；Prometheus/Grafana 编排与告警、OpenTelemetry 后端、按租户指标标签未实现；`/actuator/**` 的访问限制仅文档说明，未在安全链中强制。

### 下一步

- 推送后在 GitHub Actions 验证 S1–S7 全量（含 V10–V13、Testcontainers、前端构建）。
- 下一片候选：S8 Spring Session 多实例；S9 Playwright 进 CI；S10 k6 基准。

## S8 · Spring Session JDBC 多实例会话（2026-12-18）

S7 之后的切片，目标见 [S8 决策](DECISIONS.md#s8--spring-session-jdbc-多实例会话2026-12-18)。把 HTTP 会话从内存迁到 MySQL，使任意实例可读同一会话与 CSRF Token；按新节奏实现+测试一起跑。

### 实际改动

- `pom.xml` 新增 `spring-boot-starter-session-jdbc`（Boot 4.0.10 管理；含 `spring-session-jdbc` 4.0.6）。
- 新增 `V14__create_spring_session_tables.sql`：照抄 Spring Session 4.x `schema-mysql.sql` 建 `SPRING_SESSION`（`PRIMARY_ID CHAR(36)` 主键、`SESSION_ID CHAR(36)` 唯一索引 `SPRING_SESSION_IX1`、`CREATION_TIME`/`LAST_ACCESS_TIME`/`EXPIRY_TIME BIGINT`、`MAX_INACTIVE_INTERVAL INT`、`PRINCIPAL_NAME VARCHAR(100)` + `IX2`/`IX3`）与 `SPRING_SESSION_ATTRIBUTES`（`SESSION_PRIMARY_ID` 外键 `ON DELETE CASCADE`、`ATTRIBUTE_NAME VARCHAR(200)`、`ATTRIBUTE_BYTES BLOB`）。表/列名按 Spring Session 查询要求大写。
- `application.properties` 增加 `spring.session.jdbc.initialize-schema=never`（Boot 4 已无 `spring.session.store-type`，`JdbcSessionAutoConfiguration` 在类路径 + DataSource 时自动生效）。
- **既有 MockMvc 集成测试兼容**：`@AutoConfigureMockMvc` 会把 `springSessionRepositoryFilter` 加入过滤器链，Spring Session 的 `getSession()` 返回 `HttpSessionWrapper` 而非 `MockHttpSession`，会使既有 6 个 `@SpringBootTest + @AutoConfigureMockMvc` 测试的 `(MockHttpSession)` 强转失败。因此在 `src/test/resources/application-mysql-it.properties` 增加 `spring.autoconfigure.exclude=org.springframework.boot.session.jdbc.autoconfigure.JdbcSessionAutoConfiguration`；新增 `SpringSessionJdbcIntegrationTest` 用 `@SpringBootTest(properties = "spring.autoconfigure.exclude=")` 重新启用 Spring Session JDBC，改用 `SESSION` Cookie 驱动登录/CSRF/退出（不再用 `MockHttpSession`），断言 `SPRING_SESSION` 行/`PRINCIPAL_NAME`/属性行存在、同 Cookie 的 `/auth/me` 200、退出后会话行删除。
- `docs/PROJECT_CONTEXT.md` 会话说明更新为 S8；`docs/DECISIONS.md` 追加 S8 ADR。

### 实际检查

- 按新节奏未单独跑“先红”。无数据库全量回归：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**315 项，255 通过，60 跳过，0 失败，0 错误**（新增 `SpringSessionJdbcIntegrationTest` 1 项按开关跳过；其余既有测试在加依赖后仍通过）。
- 未覆盖项：本机无 MySQL/Docker，`SpringSessionJdbcIntegrationTest` 与 V14 迁移未在本机执行（留待 CI）；真实多实例负载均衡下同一 Cookie 落到不同 JVM 未验证；Redis 会话/缓存未做；本机无 Node/pnpm，前端未改未构建。

### 下一步

- 推送后在 GitHub Actions 验证 V10–V14 迁移、Testcontainers 会话测试、S1–S8 全量与前端构建。
- 下一片候选：S9 Playwright 进 CI；S10 k6 基准。

## S9 · Playwright 端到端测试进入 CI（2026-12-18）

S8 之后的切片，目标见 [S9 决策](DECISIONS.md#s9--playwright-端到端测试进入-ci2026-12-18)。把关键 A01–A10 路径做成跨平台 Playwright 用例，作为 GitHub Actions `e2e` job 运行；保留 `tools/acceptance` 的 Edge CDP 脚本作历史证据。按新节奏实现+测试一起跑；本机无 Node/pnpm，Playwright 与 CI 编排无法在本机执行。

### 实际改动

- 新增 `e2e/`：`package.json`（`@playwright/test` 1.66.1，独立 npm，不改前端 `pnpm-lock.yaml`）、`playwright.config.ts`（Chromium、`E2E_BASE_URL` 默认 `http://127.0.0.1:18080`、失败保留 trace/截图、HTML 报告）、`tests/smoke.spec.ts`（8 个 test：A01 登录刷新、A02 双企业角色、A04 登记账号、A05/A06 双企业同步+同名 vm-001 隔离、A03 成员隐藏入口+服务端 403、A07 20+1 资源分页、A08/A09 失败重试+审计操作者/原发起人、A10 退出后 401）、`README.md`。
- 用例从 `E2E_FIXTURE_FILE`（`SeedSmokeFixtures` 写出的 `fixture.json`）和 `CLOUDOPS_SMOKE_LOGIN_A/B` 读身份/密码，不硬编码；顺序与原 `browser-smoke.mjs` 一致（用例共享服务端状态，A05 注册的 `mock-acct-a` 供 A07 期望 21 条资源）。
- `.github/workflows/ci.yml` 新增 `e2e` job（`needs: [backend, frontend]`）：`docker run --network host mysql:8.0.42`（host 网络让 `CURRENT_USER()` 为 `user@127.0.0.1`，满足 `SeedSmokeFixtures` 校验）→ 创建 `cloudops_e2e_<12hex>` 库与最小权限账号（run: SELECT/INSERT/UPDATE；flyway: + CREATE/ALTER/INDEX/REFERENCES）→ 从 MySQL 查 `@@server_uuid`/`@@datadir` → `mvnw package -DskipTests` + `pnpm build` → 解压 JAR 并用 `javac --release 17 -encoding UTF-8` 编译 `SeedSmokeFixtures` 后 `seed` → `serve`（18080）→ `acceptance-gateway.mjs`（18081，同源提供 `dist` 并代理 `/api`）→ `npm install --no-save` + `npx playwright install --with-deps chromium` → `npx playwright test` → 上传 `playwright-report`；`if: always()` 清理容器。
- **`tools/acceptance/SeedSmokeFixtures.java` 同步修正**：`TARGET` 正则新增 `cloudops_e2e_` 前缀、`serve` 的库名前缀校验接受 `cloudops_e2e_`、`VERSIONS` 由 1..9 改为 1..14（S2–S8 新增了 V10–V14，原列表已过时，CI 迁移校验会失败）。
- `.gitignore` 增加 e2e 运行产物（`node_modules/`、报告、`boot/`、`classes/`、`fixture.json`、日志）。
- `docs/PROJECT_CONTEXT.md` 增 E2E 行；`docs/DECISIONS.md` 追加 S9 ADR。

### 实际检查

- 无数据库全量回归（本机 JDK 17、Maven Wrapper 3.10.2）：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**315 项，255 通过，60 跳过，0 失败，0 错误**（S9 未改 Java 测试）。
- 未覆盖项：本机无 Node/pnpm，`e2e` 的 Playwright 用例、`ci.yml` 的 `e2e` job（MySQL/Docker/Playwright 编排）**未在本机执行**，仅做了静态检查（配置、选择器与真实 UI 文本/`id`/`aria-labelledby` 人工核对）；首次推送后由 CI 验证，若有选择器/环境问题按 CI 输出修复。

### 下一步

- 推送后在 GitHub Actions 观察 `backend`/`frontend`/`e2e` 三个 job，按失败输出修复（同一切片闭环）。
- 下一片候选：S10 k6 基准（需要 Node/k6 环境，同样靠 CI 运行）。

## S10 · k6 负载基准（2026-12-18）

S9 之后的最后一片，目标见 [S10 决策](DECISIONS.md#s10--k6-负载基准2026-12-18)。给已登录管理员的读路径一个可重复的负载基线：k6 脚本 + 手动触发的 bench workflow + JSON 摘要。按新节奏实现+测试一起跑；本机无 Node/k6/Docker，脚本与 workflow 未在本机执行。

### 实际改动

- 新增 `bench/k6.js`：每 VU 首次迭代做 CSRF → 登录（之后循环不再登录，避免 Argon2id 主导），循环请求 `members/me`、`resources?limit=20`、`sync-jobs?limit=20`、`audit-logs?limit=20`，`THINK_SECONDS` 默认 0.5；自定义 Trend `cloudops_auth_duration`/`cloudops_role_duration`/`cloudops_resources_duration`/`cloudops_sync_jobs_duration`/`cloudops_audit_duration` 与 `cloudops_checks`；阈值 `http_req_failed<1%`、`checks>99%`、登录 p95<2000ms、读接口 p95<500ms（参考值）；`handleSummary` 写 `k6-summary.json`+stdout 摘要。
- 新增 `.github/workflows/bench.yml`（仅 `workflow_dispatch`，输入 `vus`/`duration`）：构建 JAR + `pnpm build` → host 网络 `mysql:8.0.42` → `cloudops_bench_<12hex>` 库与最小权限账号（bench_run/bench_flyway）→ 查 `@@server_uuid`/`@@datadir` → `SeedSmokeFixtures seed`/`serve`（18080）→ 从 `bench/fixture.json` 读 `alpha` 租户与用户 A → `docker run --network host grafana/k6 run k6.js` → 上传 `bench/k6-summary.json`；`if: always()` 清理容器。
- `tools/acceptance/SeedSmokeFixtures.java`：`TARGET` 正则与 `serve` 前缀校验新增 `cloudops_bench_`（同 S9 对 `cloudops_e2e_` 的处理）。
- 新增 `bench/README.md`（场景、环境变量、本地运行、未覆盖项）；`.gitignore` 增 `bench/` 运行产物；`docs/PROJECT_CONTEXT.md` 增 S10 行；`docs/DECISIONS.md` 追加 S10 ADR。

### 实际检查

- 无数据库全量回归（本机 JDK 17、Maven Wrapper 3.10.2）：
  `.\mvnw.cmd --offline --batch-mode --no-transfer-progress '-Dcloudops.mysql.integration=false' '-Dcloudops.demo.init=false' test`
  结果：**315 项，255 通过，60 跳过，0 失败，0 错误**（S10 未改 Java 测试）。
- 未覆盖项：本机无 Node/k6/Docker，`bench/k6.js` 与 `bench.yml` **未在本机执行**，仅静态检查（k6 API 用法、路由/字段与后端契约对照、`fixture.json` 结构对照）；首次 `workflow_dispatch` 后按 `k6-summary.json` 与日志调整阈值或修复；写路径与并发同步负载、数据库慢查询基准未纳入。

### 下一步

- 推送后在 GitHub Actions 观察 `backend`/`frontend`/`e2e` 三个 job；需要时手动触发 `Benchmark` workflow 取第一份 k6 摘要并校准阈值。
- S1–S10 切片完成；后续候选：写路径基准、Prometheus/Grafana 编排、`/actuator/**` 访问限制、把 `tools/acceptance` CDP 脚本精简或归档。
