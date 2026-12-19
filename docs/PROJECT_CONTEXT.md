# CloudOps Hub 项目上下文

CloudOps Hub 是一个模拟企业研发环境的多租户云资源管理平台。当前工作台支持企业成员管理、模拟云账号登记、资源清单、资源同步和操作审计。云账号、资源、同步任务和审计记录均有明确的租户归属。

项目已完成 **25/25 个开发日（100%）**。Day 20 双企业联调提交为 `50e833e`。第五周完成质量回归、超时修复、正式同源启动、干净环境复现及最终演示。运行代码和部署工具以已实测的 `d11876f` 为交付基线。 [Day 25 交付记录](PROGRESS.md#day-25--最终演示与交付) · [运行手册](DEPLOYMENT.md)

> **口径说明（2026-12-18）：**“Day N”是开发日计划与学习节奏，不是自然日历天数；项目由 AI 协作生成。仓库实际 `git log` 为 2026-12-05 至 2026-12-13（9 天、33 提交）。详见 [PROGRESS.md 顶部说明](PROGRESS.md)。

学习目标是用真实的业务任务练习需求分析、架构设计、代码阅读、AI 代码审查、调试、测试与交付。每个功能都应能说明调用链、数据归属、失败场景和验收方法。

## 第一版需求

**使用者。** 企业租户内有管理员（`ADMIN`）和普通成员（`MEMBER`）。同一平台用户可以加入多家企业，并分别拥有各自的租户角色。平台开发与验收人员使用隔离的 MySQL 测试库和受控测试身份验证权限边界。

| 产品范围 | 核心场景与验收条件 |
| --- | --- |
| 当前已实现 | 已验收真实登录、会话恢复、退出、所属企业列表和角色切换。Day 9 已验收创建企业时同事务写入首位管理员。Day 10 已验收管理员按用户名添加已有用户、重复冲突和越权零写入。Day 12 已验收 `MOCK` 云账号登记和租户内列表。Day 14–15 已验收 `VM_INSTANCE` 导入、查询 API 和工作台资源筛选分页。Day 16–18 已验收任务创建、后台执行、近期结果查询、失败重试和中断恢复。Day 19 的六类审计写入、管理员分页查询、审计面板、超时恢复和角色复核已通过功能及技术验收。平台用户名全局唯一，同一用户在同一企业最多有一条成员记录。 |
| 第四周验收基线 | Day 20 已在真实 Spring Boot、MySQL 8.0.42 和浏览器中完成双企业联调。两家企业可拥有相同外部实例 ID，资源、任务和审计仍按租户隔离。原专项验收库与新中文演示库分开保留，两者均已核验空库迁移 V1–V9。 [演示角色与数据基线](PROGRESS.md#演示角色与数据基线) |
| 发布准备 | 已完成独立 MySQL 回归、前端类型检查、生产构建和十项浏览器冒烟。正式 JAR 已在本机回环同源入口完成干净环境复现与最终演示。云厂商仅使用 `MOCK`，创建企业和添加成员审计已在 S2 补齐。 [部署手册](DEPLOYMENT.md) · [浏览器验收手册](ACCEPTANCE.md) |
| 尚未确定 | 成员邀请和角色修改流程、真实厂商与账号所有权验证、后端凭据引用及资源下线规则留到相应阶段。订单、计费、AI 助手是否纳入产品以及优先级仍待确认。 |

第一周验收覆盖成员模型、受控身份下的角色查询及设计文档。身份与租户阶段已完成真实登录、企业切换、企业创建和添加已有成员的验收。 [路线图](ROADMAP.md) · [第一周验收](PROGRESS.md#第一周交付验收) · [Day 9 验收](PROGRESS.md#day-9--创建企业与首位管理员) · [Day 10 验收](PROGRESS.md#day-10--管理员添加已有企业成员)

## 技术与实现基线

| 领域 | 当前仓库和技术方向 |
| --- | --- |
| 应用与构建 | [pom.xml](../pom.xml) 声明 Java 17、Spring Boot 4.0.10 和单 Maven 模块。Windows 构建入口为 [mvnw.cmd](../mvnw.cmd)。 |
| Web | 已声明 Spring MVC、Jakarta Bean Validation 对应的 Spring Boot Starter 和 Actuator。主入口是 [CloudopsHubApplication.java](../src/main/java/com/cloudopshub/CloudopsHubApplication.java)。 |
| 持久化 | 使用 MySQL Connector/J、MyBatis-Plus 和 Flyway。MySQL 8.0.42 隔离环境已验收 V8 → V9 和空库 V1–V9；S2 新增 V10 扩展审计事件约束（V10 迁移将在 CI 的 MySQL 8 容器上复验）。V5 建立资源表，V6–V8 建立同步任务及其执行结果和有效期，V9 建立审计表。原有数据库服务的实际版本在部署前单独核对。 [V5 迁移](../src/main/resources/db/migration/V5__create_cloud_resource.sql) · [V6 迁移](../src/main/resources/db/migration/V6__create_sync_job.sql) · [V7 迁移](../src/main/resources/db/migration/V7__add_sync_job_execution_result.sql) · [V8 迁移](../src/main/resources/db/migration/V8__add_sync_job_execution_lease.sql) · [V9 迁移](../src/main/resources/db/migration/V9__create_audit_log.sql) |
| 安全与缓存 | 已实现 Spring Security 服务端会话、CSRF 和 Argon2id 凭据校验，隔离演示账号已通过本机浏览器验收。Redis 留待后续评估。 [决策记录](DECISIONS.md) |
| 前端 | React、TypeScript、Vite 与 pnpm。正式本机演示由 Spring Boot 提供前端生产 `dist` 和同源 `/api/v1`。同步重试超时后刷新任务状态，企业角色查询超时后可人工重查。 [前端构建入口](../frontend/package.json) · [部署手册](DEPLOYMENT.md) |
| 测试 | 有 [Spring 上下文冒烟测试](../src/test/java/com/cloudopshub/CloudopsHubApplicationTests.java)、[Web 层测试](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerTest.java)，以及通过 `mysql-it` 和显式开关启用的 [Web 到 MySQL 集成测试](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerIntegrationTest.java) 与数据层回归。 |
| 浏览器验收 | Windows 上使用 PowerShell、Node.js、Edge CDP、回环同源网关及独立 MySQL 库。A01–A10 在两套空库上各完整实测一次，范围为登录、租户角色、资源、同步、审计和退出等关键路径。Day 20 的 44 项全量矩阵继续作为业务联调历史证据。 [操作手册](ACCEPTANCE.md) · [Day 20 矩阵](PROGRESS.md#实测结果与证据边界) |
| E2E（S9） | `e2e/` 下的 Playwright 测试由 GitHub Actions `e2e` job 在 CI 中运行（MySQL 8.0.42 + SeedSmokeFixtures + 同源网关 + Chromium），覆盖 A01–A10 关键路径；`tools/acceptance` 的 Windows Edge CDP 脚本保留为历史证据与本机验收路径。本机无 Node，Playwright 未在本机运行。 [S9 决策](DECISIONS.md#s9--playwright-端到端测试进入-ci2026-12-18) · [e2e 说明](../e2e/README.md) |
| 负载基准（S10） | `bench/k6.js` 为已登录管理员的读路径基准（角色、资源、同步任务、审计四类接口，登录每 VU 一次），`handleSummary` 输出 `k6-summary.json`；由 `workflow_dispatch` 手动作业 `.github/workflows/bench.yml` 运行（host 网络 MySQL 8.0.42 + `cloudops_bench_` 夹具库 + `grafana/k6` 容器）。阈值是参考值，首次运行后按实测调整。本机无 Node/k6/Docker，未在本机运行。 [S10 决策](DECISIONS.md#s10--k6-负载基准2026-12-18) · [bench 说明](../bench/README.md) |

## 当前架构

当前实现是一个 Maven 模块内的 Spring Boot 单体。`identity` 持有平台用户和调用方身份类型。`tenant` 负责所属企业列表、角色自查、创建企业与首位管理员，以及管理员添加已有成员。`cloudaccount` 负责模拟账号登记、租户内列表和厂商适配。`inventory` 负责内部资源导入和租户内资源查询。`sync` 负责租户内任务创建、后台执行、结果查询、重试和过期恢复。`audit` 负责追加业务事件和企业管理员分页查询。MyBatis-Plus 负责持久化访问，Flyway 管理 MySQL 表结构。

以小林的用户 ID 为 `1001`、甲公司为 `101`、乙公司为 `102` 为例。

1. Spring Security 验证密码后建立服务端会话。Controller 从已认证的 `PlatformUserDetails` 读取平台用户 ID，映射为 `PlatformUserPrincipal(1001)`，再校验 URL 中的租户 ID。`X-User-Id`、`userId` 和客户端提供的角色不参与身份或权限认定。 [身份类型](../src/main/java/com/cloudopshub/identity/security/PlatformUserDetails.java) · [Controller](../src/main/java/com/cloudopshub/tenant/controller/TenantMemberController.java)
2. `TenantMemberService.requireMemberRole` 通过 `findMember` 查询成员。Mapper 同时绑定 `tenant_id` 和 `user_id`，查询条件分别为 `(101, 1001)` 和 `(102, 1001)`。MySQL 返回两条不同的成员记录，角色分别为 `ADMIN` 和 `MEMBER`。 [Service](../src/main/java/com/cloudopshub/tenant/service/TenantMemberService.java) · [Mapper](../src/main/java/com/cloudopshub/tenant/mapper/TenantMemberMapper.java)
3. Controller 将目标租户 ID 和角色转换成 DTO。查不到成员记录时，Service 抛出成员权限异常，Controller 返回 403。 [成功 DTO](../src/main/java/com/cloudopshub/tenant/dto/MyTenantRoleResponse.java) · [错误 DTO](../src/main/java/com/cloudopshub/common/web/ApiErrorResponse.java)

Web 层回归通过 MockMvc 注入受控认证对象。Day 7 的真实 MySQL Web 测试提交实际密码，在同一个会话中核对甲、乙、丙的授权结果。 [Web 层回归](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerTest.java) · [真实 MySQL Web 测试](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerIntegrationTest.java)

## 数据库设计

以下 ER 图对应 [V1 租户迁移](../src/main/resources/db/migration/V1__create_tenant.sql) 和 [V2 用户与成员迁移](../src/main/resources/db/migration/V2__create_platform_user_and_tenant_member.sql) 的三张业务表。图中三张表的 `id` 均为自增主键，全部列均为 `NOT NULL`。

```mermaid
erDiagram
    tenant ||..o{ tenant_member : "tenant_id 外键，ON DELETE RESTRICT"
    platform_user ||..o{ tenant_member : "user_id 外键，ON DELETE RESTRICT"

    tenant {
        BIGINT id PK
        VARCHAR(64) code UK
        VARCHAR(128) display_name
    }
    platform_user {
        BIGINT id PK
        VARCHAR(64) username UK
    }
    tenant_member {
        BIGINT id PK
        BIGINT tenant_id FK "联合唯一键第 1 列"
        BIGINT user_id FK "联合唯一键第 2 列"
        VARCHAR(16) role "ADMIN 或 MEMBER"
    }
```

- `tenant.code` 和 `platform_user.username` 分别全局唯一。用户创建入口去除用户名首尾空白并按 `Locale.ROOT` 转小写，数据库的 `utf8mb4_0900_as_ci` 使用户名唯一约束忽略大小写、区分重音。 [用户创建入口](../src/main/java/com/cloudopshub/identity/service/PlatformUserService.java)
- `tenant_member` 的 `UNIQUE (tenant_id, user_id)` 约束的是字段组合。一个用户可加入多个租户，每个租户内只有一条成员记录和一个角色。成员表另有 `user_id` 索引。
- `tenant_id` 引用 `tenant.id`，`user_id` 引用 `platform_user.id`。两个外键均为 `ON DELETE RESTRICT`，已有成员引用时禁止删除父记录。`role` 使用 `utf8mb4_0900_bin` 并受 `CHECK (role IN ('ADMIN', 'MEMBER'))` 约束。 [成员数据层测试](../src/test/java/com/cloudopshub/tenant/TenantMemberIntegrationTest.java)
- Day 7 的 V3 另建 `platform_user_credential`。`user_id` 同时是主键和外键，引用 `platform_user.id`，删除规则为 `RESTRICT`。`password_hash` 保存 Argon2id 哈希。已有用户维持原 ID，缺少凭据记录时无法登录。 [V3 凭据迁移](../src/main/resources/db/migration/V3__create_platform_user_credential.sql)

## 角色查询接口

`GET /api/v1/tenants/{tenantId}/members/me` 查询调用方在目标租户中的角色，无请求体。`tenantId` 只接受无前导零的 ASCII 十进制数字，数值范围为 `1` 到 `9223372036854775807`（含端点）。身份校验先于参数解析，因此匿名请求即便路径为 `/abc/members/me` 仍返回 401。只有可信身份和有效租户 ID 都通过校验才会查询成员。

下列四种响应均为 JSON，并设置 `Cache-Control: no-store`。成功体中的 `tenantId` 是 JSON 数值，`role` 是字符串。错误体使用稳定的 `code` 和面向调用方的 `message`，客户端按 `code` 分支。

| 状态 | 触发场景 | 最小示例 |
| --- | --- | --- |
| 200 | 小林在测试中以受控身份请求甲公司 `/api/v1/tenants/101/members/me` | `{"tenantId":101,"role":"ADMIN"}` |
| 400 | 可信身份请求 `/api/v1/tenants/abc/members/me`，或使用零、负数、溢出或带前导零（如 `007`）的 ID | `{"code":"INVALID_TENANT_ID","message":"租户 ID 必须是有效的正整数"}` |
| 401 | 匿名请求，或 Servlet Principal 类型不受信任 | `{"code":"AUTHENTICATION_REQUIRED","message":"需要已认证的调用方身份"}` |
| 403 | 可信身份查询未加入的租户，或请求不存在的租户。两者返回同一错误 | `{"code":"TENANT_MEMBERSHIP_REQUIRED","message":"无权访问目标租户"}` |

同一受控身份请求乙公司 `/api/v1/tenants/102/members/me` 时，最小成功体为 `{"tenantId":102,"role":"MEMBER"}`。示例中的 ID 用于说明契约，真实 MySQL 测试使用数据库分配的 ID。 [接口实现](../src/main/java/com/cloudopshub/tenant/controller/TenantMemberController.java) · [状态和 JSON 断言](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerTest.java)

## 登录接口契约

以下接口已在 Day 7 实现。认证响应设置 `Cache-Control: no-store`，有正文的响应使用 JSON，错误体为 `code` 和 `message`。浏览器通过同源 Cookie 保持登录态。 [安全过滤链](../src/main/java/com/cloudopshub/identity/security/ApiSecurityConfiguration.java) · [认证 Controller](../src/main/java/com/cloudopshub/identity/security/AuthenticationController.java)

| 方法和路径 | 请求 | 成功响应 | 错误码 |
| --- | --- | --- | --- |
| `GET /api/v1/auth/csrf` | 无请求体，匿名可访问 | `200`，`{"headerName":"X-CSRF-TOKEN","token":"…"}` | — |
| `POST /api/v1/auth/login` | `application/x-www-form-urlencoded` 请求体包含 `username`、`password`，带 CSRF 请求头，URL 无查询参数 | `200`，`{"userId":1001,"username":"xiaolin"}`。服务端建立认证会话，浏览器接收会话 Cookie | 先校验 CSRF，缺失或无效返回 `403 CSRF_INVALID`。请求格式不符、账号不存在、尚无凭据或密码错误均返回 `401 INVALID_CREDENTIALS` |
| `GET /api/v1/auth/me` | 无请求体，浏览器携带已有 Cookie | `200`，`{"userId":1001,"username":"xiaolin"}` | `401 AUTHENTICATION_REQUIRED`，会话缺失或已失效 |
| `POST /api/v1/auth/logout` | 无请求体，带 CSRF 请求头 | `204`，无响应体，服务端使会话失效并清除 Cookie | `403 CSRF_INVALID` |

登录和登录状态接口的 `userId` 沿用 Java `long` 和 JSON 数值，前端 `CurrentUser.userId` 声明为 TypeScript `number`。浏览器能安全区分的正整数 ID 范围是 `1` 至 `9007199254740991`（`Number.MAX_SAFE_INTEGER`）。超过该范围的 ID 在 `response.json()` 解析后可能失真。当前页面只展示 `username`。Day 8 延续该响应契约，会话身份由服务端确定，页面选择企业时使用企业列表中的字符串 `tenantId`。 [前端认证类型](../frontend/src/auth.ts)

React 启动和刷新时调用 `GET /api/v1/auth/me`。接口返回 200 时显示真实用户名，返回 401 时显示登录页，连接异常时提供重试。错误密码保留登录页和凭据错误提示，登录或退出重试时重新取 CSRF Token。已登录工作台加载所属企业及选中企业的角色。企业与角色示例仅出现在工作台预览。 [前端会话请求](../frontend/src/auth.ts) · [前端页面](../frontend/src/App.tsx)

会话空闲超时为 30 分钟，登录成功更新会话 ID，认证会话中的密码和哈希已擦除。`JSESSIONID` 使用 `HttpOnly`、`SameSite=Lax` 和 `Path=/`。默认配置 `Secure=true`，本机 `local` profile 绑定回环地址并设置 `Secure=false`，便于通过 Vite 同源代理使用 HTTP。浏览器在每次提交登录或退出前获取 CSRF Token。 [会话配置](../src/main/resources/application.properties) · [本地配置](../src/main/resources/application-local.properties) · [认证测试](../src/test/java/com/cloudopshub/identity/AuthenticationControllerTest.java)

S8 起，会话改由 Spring Session JDBC 存到 MySQL 的 `SPRING_SESSION` / `SPRING_SESSION_ATTRIBUTES`（V14 迁移建表，`spring.session.jdbc.initialize-schema=never`），Cookie 名为 `SESSION`（Spring Session 默认），属性仍由 `server.servlet.session.*` 与 `spring.session.timeout` 映射（`HttpOnly`、`SameSite=Lax`、`Path=/`、30 分钟）。多个应用实例读到同一会话与 CSRF Token。既有 MockMvc 集成测试在 `application-mysql-it.properties` 中排除 `JdbcSessionAutoConfiguration` 以保留内存 `MockHttpSession` 语义；`SpringSessionJdbcIntegrationTest` 重新启用并用 `SESSION` Cookie 验证。 [S8 决策](DECISIONS.md#s8--spring-session-jdbc-多实例会话2026-12-18)

## 所属企业列表契约

Day 8 已实现 `GET /api/v1/auth/me/tenants`。请求无查询参数和请求体，浏览器携带同源会话 Cookie。服务端使用当前会话的可信平台用户 ID 查询成员关系，只返回该用户所属的企业，按企业 ID 数值升序排列。响应使用 JSON，并设置 `Cache-Control: no-store`。 [租户列表查询](../src/main/java/com/cloudopshub/tenant/mapper/TenantMemberMapper.java)

| 状态 | 场景 | 响应示例 |
| --- | --- | --- |
| `200` | 当前用户有所属企业 | `{"items":[{"tenantId":"101","code":"company-a","displayName":"甲公司"}]}` |
| `200` | 当前用户未加入任何企业 | `{"items":[]}` |
| `401` | 会话缺失或失效 | `{"code":"AUTHENTICATION_REQUIRED","message":"需要已认证的调用方身份"}` |

每个列表项的 `tenantId`、`code` 和 `displayName` 都是必有的 JSON 字符串。`tenantId` 使用无前导零的 ASCII 十进制正整数文本，范围为 `1` 至 `9223372036854775807`（含端点）。Java 与 MySQL 内部仍使用 `long` 和有符号 `BIGINT`，在构造列表响应时将 ID 转为字符串。`code` 和 `displayName` 取自 `tenant.code` 与 `tenant.display_name`。

页面默认选中列表中的第一家企业，将列表项的 `tenantId` 原样用作选择器的值，构造角色查询路径时使用 `encodeURIComponent(tenantId)`。现有 `/members/me` 继续返回数值型 `tenantId`，页面只读取其 `role` 字段，并沿用发起这次请求的字符串 ID 标识目标企业。切换时清除旧角色并取消上次请求。列表或角色查询返回 `401` 时回到登录页并清除用户、企业选择和角色。角色查询返回 `403` 时显示权限提示并保留登录态。 [前端实现](../frontend/src/TenantWorkspace.tsx) · [现有角色查询契约](#角色查询接口) · [ID 精度验证](PROGRESS.md#day-8--企业-id-契约)

## 创建企业接口

`POST /api/v1/tenants` 使用已登录会话和 `GET /api/v1/auth/csrf` 获取的 CSRF 请求头。请求体使用 JSON，仅绑定 `code` 和 `displayName` 两个必填字符串。服务端从可信认证主体取得创建人 ID。请求体或请求头中的用户 ID 和角色不参与创建。

- `code` 去掉首尾空白后为 1 至 64 个字符。可包含 ASCII 字母和数字，允许单个连字符分隔非空段，例如 `company-a`。服务端写入前统一转为小写。
- `displayName` 去掉首尾空白后为 1 至 128 个 Unicode 码点。保留大小写和中间空白。
- Service 在同一事务中插入 `tenant` 和创建人的 `tenant_member`，并固定赋予 `ADMIN`。管理员写入失败时回滚企业记录。`tenant.uk_tenant_code` 唯一约束处理重复和并发创建，其他数据库异常按服务器错误处理。 [事务服务](../src/main/java/com/cloudopshub/tenant/service/TenantService.java)

示例请求为 `{"code":" Company-A ","displayName":" 甲公司 "}`。成功及下列业务错误响应使用 JSON，并设置 `Cache-Control: no-store`。错误体使用 `code` 和 `message`。

| 状态 | 响应或触发条件 |
| --- | --- |
| `201` | `{"tenantId":"101","code":"company-a","displayName":"甲公司"}`。`tenantId` 为十进制字符串，可直接用作所属企业列表的选择器值。 |
| `400 INVALID_TENANT_INPUT` | 缺少请求体、JSON 无法解析、字段缺失、字段类型错误或字段不符合上述规则。 |
| `401 AUTHENTICATION_REQUIRED` | 请求通过 CSRF 检查，但会话中无可信平台身份。 |
| `403 CSRF_INVALID` | 缺少有效 CSRF Token。Spring Security 在认证和参数校验前执行此检查，因此未登录且未带 Token 的请求同样返回此错误。 |
| `409 TENANT_CODE_CONFLICT` | 规范化后的编码触发 `uk_tenant_code` 唯一约束。 |
| `415 UNSUPPORTED_MEDIA_TYPE` | 请求体媒体类型不支持。 |

## 添加已有企业成员接口

`POST /api/v1/tenants/{tenantId}/members` 使用已登录会话和 `GET /api/v1/auth/csrf` 返回的 CSRF 请求头。`tenantId` 采用与角色查询接口相同的正整数路径格式。JSON 请求体为 `{"username":" Xiaomei "}`。平台用户名去掉首尾 Unicode 空白并转为小写，规范化后须有 1 至 64 个 Unicode 码点。身份领域按规范化后的完整用户名作等值查询，并校验返回名称与规范化名称相同。

服务端从可信会话取得调用方 ID，在同一事务内先检查其在目标企业的角色，再查找目标用户并插入 `MEMBER` 记录。请求中的 `userId` 和 `role` 不参与授权、用户定位或角色赋值。并发或重复插入由 `(tenant_id, user_id)` 联合唯一约束拒绝，已有成员的角色保持原值。 [成员服务](../src/main/java/com/cloudopshub/tenant/service/TenantMemberService.java)

成功及下列业务错误响应设置 `Cache-Control: no-store`，错误体包含 `code` 和 `message`。

| 状态 | 响应或触发条件 |
| --- | --- |
| `201` | `{"tenantId":"101","username":"xiaomei","role":"MEMBER"}`。`tenantId` 为十进制字符串。 |
| `400 INVALID_TENANT_ID` | 路径中的企业 ID 无效。 |
| `400 INVALID_TENANT_MEMBER_INPUT` | JSON 不可读，或 `username` 缺失、类型不符、规范化后为空或超长。 |
| `401 AUTHENTICATION_REQUIRED` | 通过 CSRF 检查，但会话没有可信平台身份。 |
| `403 CSRF_INVALID` | 缺少有效 CSRF Token。 |
| `403 TENANT_ADMIN_REQUIRED` | 调用方在目标企业没有 `ADMIN` 角色，包括目标企业不存在。 |
| `404 PLATFORM_USER_NOT_FOUND` | 已通过目标企业管理员校验，目标用户名不存在。 |
| `409 TENANT_MEMBER_ALREADY_EXISTS` | 目标用户已经是该企业成员，已有记录保持原角色。 |

## 成员角色修改与移除接口

S3 新增两条仅目标企业 `ADMIN` 可调用的接口，用于修改已有成员角色和移除成员（[S3 决策](DECISIONS.md#s3--成员角色修改与移除--最后一名管理员不变量2026-12-18)）。两者都要求已登录会话、`GET /api/v1/auth/csrf` 返回的 CSRF 请求头，并从可信认证主体取得调用方 ID；路径中的 `tenantId` 与 `userId` 走统一的无前导零正整数规则（`1` 至 `9223372036854775807`）。身份校验先于参数解析。

`PUT /api/v1/tenants/{tenantId}/members/{userId}` 的 JSON 请求体为 `{"role":"ADMIN"}` 或 `{"role":"MEMBER"}`。成功返回 `200` 和 `{"tenantId":"101","userId":"1002","role":"ADMIN"}`；同角色请求幂等成功（不写入）。`DELETE /api/v1/tenants/{tenantId}/members/{userId}` 成功返回 `204` 和空的响应体。两者都设置 `Cache-Control: no-store`。

事务内先按固定顺序锁定目标企业的全部 `ADMIN` 成员行，再锁定调用者成员行并复核其仍为 `ADMIN`，随后锁定目标成员行：不存在或不属于该企业时视为同一错误。目标当前为 `ADMIN` 且本次会把它变为非 `ADMIN` 或移除时，在同一事务内检查除目标外是否仍有其他 `ADMIN`，没有则返回 `409` 且零写入。并发降级/移除由行锁串行化，同一企业始终至少保留一名管理员。 [成员服务](../src/main/java/com/cloudopshub/tenant/service/TenantMemberService.java)

| 状态 | 响应或触发条件 |
| --- | --- |
| `200` | `PUT` 成功，`role` 为请求的目标角色。 |
| `204` | `DELETE` 成功，无响应体。 |
| `400 INVALID_TENANT_ID` | 路径中的企业 ID 无效。 |
| `400 INVALID_TENANT_MEMBER_ID` | 路径中的成员用户 ID 无效。 |
| `400 INVALID_TENANT_MEMBER_INPUT` | `PUT` 的 JSON 不可读，或 `role` 缺失、类型不符、不是 `ADMIN`/`MEMBER`。 |
| `401 AUTHENTICATION_REQUIRED` | 通过 CSRF 检查，但会话没有可信平台身份。 |
| `403 CSRF_INVALID` | 缺少有效 CSRF Token。 |
| `403 TENANT_ADMIN_REQUIRED` | 调用方在目标企业没有 `ADMIN` 角色（包括并发降级后复核失败），或目标企业不存在。 |
| `404 TENANT_MEMBER_NOT_FOUND` | 目标成员不存在，或目标成员不属于该企业（跨企业成员 ID 与不存在使用同一响应）。 |
| `409 TENANT_LAST_ADMIN_REQUIRED` | 操作会把该企业最后一名 `ADMIN` 变为非 `ADMIN` 或移除，已有数据保持原样。 |

本切片未新增成员变更审计事件，也未提供成员列表接口与前端成员管理页面；这些留给后续切片（原因见 [S3 决策](DECISIONS.md#s3--成员角色修改与移除--最后一名管理员不变量2026-12-18)）。

## 云账号与资源清单设计

Day 11 已确认首版使用模拟云厂商 `MOCK` 和单一资源类型 `VM_INSTANCE`。一个企业可登记多个云账号，每个账号只归属一个企业。每台模拟云主机关联一个账号，并归属同一企业。`cloudaccount` 负责账号登记和厂商适配，`inventory` 负责资源导入与查询。跨领域调用沿用公开服务接口。Day 12 已验收 `cloud_account` 迁移、云账号登记与列表。Day 13 已实现模拟云厂商适配器。Day 14 已验收 V5 `cloud_resource`、重复导入、租户复合外键、资源查询 API 和工作台首屏。 [Day 11 设计记录](PROGRESS.md#day-11--云账号与资源清单设计) · [Day 12 验收](PROGRESS.md#day-12--模拟云账号登记与列表) · [Day 14 验收](PROGRESS.md#day-14--云资源入库与清单查询)

### 范围与权限

| 操作 | 目标企业 `ADMIN` | 目标企业 `MEMBER` |
| --- | --- | --- |
| 登记模拟云账号 | 允许 | `403 TENANT_ADMIN_REQUIRED` |
| 查看账号及非敏感元数据 | 允许 | 允许 |
| 查询、筛选和分页查看云主机 | 允许 | 允许 |
| 创建待执行同步任务 | 允许 | `403 TENANT_ADMIN_REQUIRED` |
| 查看本企业近期同步任务 | 允许 | 允许 |
| 重试本企业符合条件的失败任务 | 允许 | `403 TENANT_ADMIN_REQUIRED` |
| 从工作台更新或删除账号、操作主机、触发导入 | 首版未开放 | 首版未开放 |

模拟环境无需密钥，表和接口均不包含凭据字段。S6 新增 `cloud_account_credential`（V13）保存 AES-256-GCM 加密的凭据密文与密钥版本，由 `CredentialStore` 接口与 `LocalCredentialStore` 管理（`store`/`read`/`rotate`/`delete`）；密钥环由 `cloudops.credentials.keys`（`版本:Base64` 逗号分隔）与 `cloudops.credentials.active-key-version` 注入，未配置时不阻塞启动、仅调用时失败。首版不提供凭据输入 HTTP 接口，HTTP 适配器暂不读取凭据；凭据不进入浏览器响应、日志、审计记录或测试数据。真实账号所有权验证及外部密钥管理服务引用留到真实厂商接入阶段。资源下线判定留到同步阶段。 [S6 决策](DECISIONS.md#s6--凭据加密与密钥轮换2026-12-18)

### 数据模型与租户约束

两表采用 InnoDB，所有字段必填。内部 ID 使用有符号 `BIGINT`，主键自增。名称使用 `utf8mb4`。时间字段使用 `DATETIME(6)`，按 UTC 写入，API 输出 UTC ISO 8601 字符串。

| 表 | 字段 | 主键、唯一键和外键 | 查询索引 |
| --- | --- | --- | --- |
| `cloud_account` | `id BIGINT`、`tenant_id BIGINT`、`provider VARCHAR(24)`、`external_account_id VARCHAR(128)`、`display_name VARCHAR(128)`、`created_at`、`updated_at` | 主键 `(id)`。业务唯一键 `(tenant_id, provider, external_account_id)`。显式唯一键 `(tenant_id, id)` 供下表引用。`tenant_id` 引用 `tenant(id)`，更新和删除受限 | `(tenant_id, id)` 同时支持所属企业账号列表 |
| `cloud_resource` | `id BIGINT`、`tenant_id BIGINT`、`cloud_account_id BIGINT`、`resource_type VARCHAR(32)`、`region VARCHAR(64)`、`external_resource_id VARCHAR(128)`、`display_name VARCHAR(128)`、`status VARCHAR(24)`、`last_seen_at`、`created_at`、`updated_at` | 主键 `(id)`。业务唯一键 `(tenant_id, cloud_account_id, resource_type, region, external_resource_id)`。复合外键 `(tenant_id, cloud_account_id)` 引用 `cloud_account(tenant_id, id)`，更新和删除受限 | `(tenant_id, id)` 支持全企业分页，`(tenant_id, cloud_account_id, id)` 支持单账号分页。Day 15 实测地区和状态在租户索引扫描后过滤，沿用现有索引。 [查询计划](PROGRESS.md#day-15--资源筛选与游标分页) |

- `provider` 接受 `MOCK` 或 `HTTP`（S5 起；V12 迁移把 CHECK 从仅 `MOCK` 扩展为两者），`resource_type` 仅为 `VM_INSTANCE`，`status` 为 `RUNNING`、`STOPPED` 或 `UNKNOWN`。区域使用 1 至 64 个小写 ASCII 字母、数字及分隔段的单个连字符。
- `HTTP` 适配器通过 `GET {cloudops.cloud.http.base-url}/accounts/{externalAccountId}/instances` 读取 JSON 数组；带连接/读取超时、Resilience4j 重试（默认 3 次，仅对 5xx 与 IO 失败）与熔断，失败统一为 `CloudInstanceReadException`（`HTTP_READ_FAILED` 或 `INVALID_RESPONSE`），`SyncJobRunner` 仍映射为 `CLOUD_READ_FAILED` 失败码。适配器路由由 `CloudInstanceReaderRouter` 按 `provider` 分发。 [S5 决策](DECISIONS.md#s5--真实-http-云适配器与弹性2026-12-18)
- 外部账号 ID 和外部资源 ID 均在各自入口去除首尾空白后校验，允许 1 至 128 个 ASCII 字母、数字、点、下划线和连字符。原始字母大小写保留，字段使用 `ascii_bin` 排序规则，`vm-A` 与 `vm-a` 是两个 ID。大小写规则适用于去重和精确匹配。
- 例如乙公司账号的父键为 `(102, 502)`。如果一条甲公司资源误写成 `(tenant_id=101, cloud_account_id=502)`，相应父键不存在，数据库会拒绝写入。应用查询时仍按 `tenant_id` 限定范围，联表同时匹配租户和账号 ID。 [MySQL 8.0 外键约束](https://dev.mysql.com/doc/refman/8.0/en/create-table-foreign-keys.html)
- 资源重复导入用完整业务唯一键去重，保留原行主键，只更新名称、状态、最近发现时间和更新时间。较旧的观测不覆盖较新的状态。本次缺失的资源保留。适配器读取在数据库事务外，批次入库由唯一约束裁决重复写入。 [MySQL 8.0 重复键更新](https://dev.mysql.com/doc/refman/8.0/en/insert-on-duplicate.html)

### API 共用规则

三个接口均使用同源登录会话。调用方取自可信认证主体，服务端先检查目标企业权限，再查询账号或资源。写入需要 `GET /api/v1/auth/csrf` 获取的 CSRF 请求头。响应设置 `Cache-Control: no-store`，错误体为 `{"code":"…","message":"…"}`。

新接口的 `tenantId`、`cloudAccountId`、`resourceId` 和分页游标使用规范化的十进制字符串。路径和查询中的 ID 为不带前导零的 ASCII 正整数，范围为 `1` 至 `9223372036854775807`。浏览器使用企业选择器的字符串值构造路径。已有认证和角色自查接口沿用原有数字字段。 [所属企业列表契约](#所属企业列表契约) · [角色查询接口](#角色查询接口)

账号列表和资源查询统一按各自的内部 `id DESC` 排序。`limit` 可选，默认 `20`，接受整数 `1` 至 `100`。首屏省略 `beforeId`，翻页把上一页 `nextCursor` 原样作为 `beforeId`，查询附加 `id < beforeId`。在应用租户、筛选和游标条件并排序后，最多读取 `limit + 1` 行，响应只包含前 `limit` 行。读到额外一行时，`nextCursor` 为**最后一条已返回记录**的字符串 ID。读到 `limit` 行或更少即为末页，`nextCursor` 为 `null`。空结果同样返回 `200`，响应为 `{"items":[],"nextCursor":null}`。切换企业或改变筛选条件后从首页查询。

| 状态 | 错误码和触发条件 |
| --- | --- |
| `400` | `INVALID_TENANT_ID` 对应无效路径 ID。`INVALID_CLOUD_ACCOUNT_INPUT` 对应填报字段或请求体无效。`INVALID_QUERY_PARAMETERS` 对应账号筛选 ID、地区、状态、游标或 `limit` 无效。 |
| `401` | `AUTHENTICATION_REQUIRED`，缺少可信会话。写请求通过 CSRF 检查后适用。 |
| `403` | `CSRF_INVALID` 对应写请求缺少有效 Token。`TENANT_ADMIN_REQUIRED` 对应登记调用方缺少目标企业管理员权限。`TENANT_MEMBERSHIP_REQUIRED` 对应列表调用方缺少目标企业成员关系。 |
| `404` | `CLOUD_ACCOUNT_NOT_FOUND`，已授权的资源查询指定的账号在目标企业范围内未找到。不存在的账号和另一企业的账号使用相同状态与错误体。 |
| `409` | `CLOUD_ACCOUNT_ALREADY_EXISTS`，登记触发企业内账号业务唯一键，原账号保持原值。 |

### 云账号登记与列表接口

两条接口及工作台已在 Day 12 通过真实 MySQL 回归和 Edge 自动浏览器验收。 [Day 12 验收记录](PROGRESS.md#day-12--模拟云账号登记与列表)

`POST /api/v1/tenants/{tenantId}/cloud-accounts` 仅允许目标企业管理员。请求为 JSON，包含 `provider`、`externalAccountId` 和 `displayName`。显示名去除首尾空白后为 1 至 128 个 Unicode 码点。企业 ID 来自路径，账号 ID 由数据库生成。

`POST /api/v1/tenants/101/cloud-accounts` 请求示例

```json
{"provider":"MOCK","externalAccountId":"mock-acct-a","displayName":"甲公司演示账号"}
```

`201` 响应示例

```json
{"tenantId":"101","cloudAccountId":"501","provider":"MOCK","externalAccountId":"mock-acct-a","displayName":"甲公司演示账号","createdAt":"2026-12-09T02:00:00Z"}
```

`GET /api/v1/tenants/{tenantId}/cloud-accounts` 允许目标企业管理员和普通成员。查询参数为 `limit`、`beforeId`。`200` 响应的 `items` 每项与登记响应同结构，另有 `nextCursor`。例如 `GET /api/v1/tenants/101/cloud-accounts?limit=1` 查询只有一个账号的企业时，即使返回条数等于 `limit`，未读到额外一行也会返回末页。

```json
{"items":[{"tenantId":"101","cloudAccountId":"501","provider":"MOCK","externalAccountId":"mock-acct-a","displayName":"甲公司演示账号","createdAt":"2026-12-09T02:00:00Z"}],"nextCursor":null}
```

### 资源查询接口

Day 14 已实现并在隔离 MySQL 上验收资源查询 API，覆盖租户授权、跨企业账号统一 404、组合筛选、游标分页和空列表。 [Day 14 API 验收](PROGRESS.md#第二步--资源查询-api-已验收)

`GET /api/v1/tenants/{tenantId}/resources` 允许目标企业管理员和普通成员。可选条件为 `cloudAccountId`、`region`、`status`、`limit`、`beforeId`。账号、地区和状态按 AND 组合。指定账号时，在通过租户成员校验后按 `(tenant_id, id)` 校验账号归属。跨企业账号与不存在账号统一返回 `404` 和 `{"code":"CLOUD_ACCOUNT_NOT_FOUND","message":"云账号不存在"}`。格式有效的地区和状态筛选无匹配资源时返回空列表。

`GET /api/v1/tenants/101/resources?cloudAccountId=501&limit=1` 的 `200` 首页示例

```json
{"items":[{"tenantId":"101","resourceId":"703","cloudAccountId":"501","accountDisplayName":"甲公司演示账号","resourceType":"VM_INSTANCE","externalResourceId":"vm-001","displayName":"甲-网关","region":"mock-cn-north","status":"RUNNING","lastSeenAt":"2026-12-09T02:10:00Z"}],"nextCursor":"703"}
```

`GET /api/v1/tenants/101/resources?cloudAccountId=501&limit=1&beforeId=703` 的 `200` 末页示例

```json
{"items":[{"tenantId":"101","resourceId":"701","cloudAccountId":"501","accountDisplayName":"甲公司演示账号","resourceType":"VM_INSTANCE","externalResourceId":"vm-002","displayName":"甲-批处理","region":"mock-cn-south","status":"STOPPED","lastSeenAt":"2026-12-09T02:10:00Z"}],"nextCursor":null}
```

### 工作台与验收样例

工作台保留企业选择器和当前角色区。云账号区显示名称、厂商和外部账号 ID，管理员可打开登记表单。只读资源清单显示主机名、实例标识、归属账号、地区、状态和 UTC 最近发现时间。Day 15 已验收账号、地区、状态组合筛选和游标分页。「应用筛选」「清空筛选」都重新查询首页，筛选无结果与企业暂无资源分别提示。续页失败时保留已显示结果并用原游标重试。切换企业时重置筛选和游标，切换企业或应用新条件时取消旧请求并丢弃迟到结果。 [Day 15 浏览器验收](PROGRESS.md#day-15--资源筛选与游标分页)

| 企业及演示账号角色 | 云账号样例 | 云主机样例 |
| --- | --- | --- |
| 甲 `101`，`cloudops-demo` 为 `ADMIN` | `501` · `mock-acct-a` · 甲公司演示账号 | `703` · 甲-网关 · `vm-001` · `mock-cn-north` · `RUNNING`；`701` · 甲-批处理 · `vm-002` · `mock-cn-south` · `STOPPED` |
| 乙 `102`，`cloudops-demo` 为 `MEMBER` | `502` · `mock-acct-b` · 乙公司演示账号 | `704` · 乙-应用 · `vm-001` · `mock-cn-north` · `RUNNING`；`702` · 乙-归档 · `vm-003` · `mock-cn-north` · `STOPPED` |

| 验收场景 | 预期 | 状态 |
| --- | --- | --- |
| 管理员成功登记 | 甲公司管理员登记新账号返回 `201`，账号出现在甲公司列表中。 | Day 12 已验收 |
| 重复登记 | 同一企业重复登记同厂商、同外部账号 ID 返回 `409`，原记录保持原样。 | Day 12 已验收 |
| 普通成员无权登记 | 乙公司普通成员的工作台隐藏表单，带有效 CSRF 直接发送登记请求返回 `403 TENANT_ADMIN_REQUIRED`，查库无新增账号。 | Day 12 已验收 |
| 切换企业数据隔离 | 甲、乙分别只看到本企业账号与资源。切换后清除旧列表并取消上一企业的请求。 | 账号列表 Day 12、资源首屏 Day 14 已验收 |
| 跨企业账号筛选与关联 | 在甲按乙的 `502` 筛选，与按不存在的账号筛选得到相同 `404`。MySQL 同时拒绝将甲的资源关联到乙账号。 | Day 14 API 与数据库已验收 |
| 重复导入 | 重复导入甲公司同账号同地区的 `vm-001` 仍只有一行，主键保持原值，新观测可更新状态。乙公司的同名资源独立保留。 | Day 14 已通过 MySQL 验收 |
| 分页、筛选与 ID | `limit=1` 时甲公司资源依次返回 `703`、`701`，第二页游标为 `null`。验证多个筛选条件交集、超出分页上限的 `400`，以及相邻大整数 ID 和游标的字符串精度。 | Day 14 API 与 Day 15 浏览器筛选、分页、失败重试及大整数透传均已验收 |

## 创建同步任务接口

Day 16 的 `POST /api/v1/tenants/{tenantId}/cloud-accounts/{cloudAccountId}/sync-jobs` 创建待执行任务。路径 ID 遵守 [API 共用规则](#api-共用规则)，请求无必需的消息体字段。请求带登录会话、有效 CSRF Token 与一个 `Idempotency-Key` 请求头。键为 1–64 个 ASCII 字母、数字、下划线或连字符，精确区分大小写。工作台每次新操作生成一个键，结果不明时沿用该键重试。

服务端先校验调用方是目标企业管理员，再按 `(tenant_id, id)` 核对云账号归属。发起人取自已认证的服务端身份。V6 的 `sync_job` 存储自增任务 ID、租户 ID、账号 ID、发起人 ID、幂等键、状态及 UTC `DATETIME(6)` 创建时间。复合外键 `(tenant_id, cloud_account_id)` 引用云账号，发起人引用 `platform_user(id)`，两者更新和删除均受限。数据库对 `(tenant_id, cloud_account_id, requested_by_user_id, idempotency_key)` 强制唯一。并发重放读回原任务，任务创建只写入 `PENDING`。

首次创建返回 `201 PENDING`，同一范围内重放返回 `200`、同一任务 ID 和查回时的任务状态。响应设置 `Cache-Control: no-store`，各 ID 为十进制字符串，`createdAt` 为 UTC ISO 8601。

```json
{"syncJobId":"901","tenantId":"101","cloudAccountId":"501","requestedByUserId":"1001","status":"PENDING","createdAt":"2026-12-11T02:00:00.123456Z"}
```

| 状态 | 错误码与触发条件 |
| --- | --- |
| `400` | `INVALID_TENANT_ID`、`INVALID_CLOUD_ACCOUNT_ID`、`INVALID_IDEMPOTENCY_KEY`，分别对应路径租户 ID、账号 ID 或请求头无效。 |
| `401` | `AUTHENTICATION_REQUIRED`，通过 CSRF 校验后缺少可信会话。 |
| `403` | `CSRF_INVALID` 对应 CSRF Token 缺失或无效，`TENANT_ADMIN_REQUIRED` 对应目标企业权限不足。 |
| `404` | `CLOUD_ACCOUNT_NOT_FOUND`，跨企业账号与不存在账号使用相同错误体。 |

## 执行同步任务与查询结果

V7 增加可空字段 `started_at`、`finished_at`、`resource_count` 和 `failure_code`，以及调度索引 `(status, id)` 和租户查询索引 `(tenant_id, id)`。已有 `PENDING` 可直接被领取。执行器默认关闭，设置 `CLOUDOPS_SYNC_EXECUTION_ENABLED=true` 启动 Spring 定时器。每轮按 ID 升序查看最多 20 条候选，默认在上一轮结束 5 秒后再轮询，可通过 `CLOUDOPS_SYNC_EXECUTION_POLL_DELAY` 覆盖。

V8 领取时按租户、任务 ID 和 `PENDING` 条件更新为 `RUNNING`，同时递增 `execution_number`、用 MySQL UTC 时间写入 `execution_expires_at`。有效期默认 120 秒，可通过 `CLOUDOPS_SYNC_EXECUTION_LEASE_SECONDS` 设置正整数秒数。领取事务提交后，重新校验任务原发起人的管理员权限和云账号归属，再在事务外读取厂商。

终态更新核对租户、任务 ID、执行编号、`RUNNING` 状态和数据库时间下仍有效的执行资格。资源写入与 `SUCCEEDED` 共享事务，执行资格失效时一起回滚。运行时失败先回滚，再独立尝试写入 `FAILED`。成功空读记为 0，保留此前资源。

独立的定时扫描每轮处理最多 20 条过期执行，并以条件更新记为 `FAILED / SYNC_EXECUTION_INTERRUPTED`。管理员可通过重试接口重新排队。V7 的 `PENDING` 从执行编号 0 开始。V7 已开始或结束的任务从编号 1 继续，遗留 `RUNNING` 在迁移时设为到期，启用 V8 调度后的扫描负责标记失败。升级时先停止 V7 执行器，再应用迁移并启用 V8 调度。

`GET /api/v1/tenants/{tenantId}/sync-jobs?limit=20` 使用登录会话。目标企业的 `ADMIN` 与 `MEMBER` 均可读取。按目标企业过滤后以任务 ID 降序返回，`limit` 可省略，默认 20、范围 1–100。空列表返回 `200 {"items":[]}`，响应带 `Cache-Control: no-store`。工作台手动刷新同时重取近期任务和当前已应用筛选下的资源首页。

```json
{"items":[{"syncJobId":"901","tenantId":"101","cloudAccountId":"501","requestedByUserId":"1001","status":"SUCCEEDED","createdAt":"2026-12-11T02:00:00Z","startedAt":"2026-12-11T02:00:01Z","finishedAt":"2026-12-11T02:00:02Z","resourceCount":2,"failureCode":null,"executionNumber":1,"retryable":false}]}
```

各 ID 为十进制字符串，时间为 UTC ISO 8601。未开始或未完成时，相应时间为 `null`。尚无读取结果时 `resourceCount` 为 `null`，若已读取但写入失败则保留观测条数。列表只提供公开字段。`executionNumber` 是任务已领取次数，`retryable` 表示任务状态、失败码和次数满足重试条件。页面组合目标企业的管理员角色与 `retryable` 决定是否显示按钮。

| 状态 | 错误码与触发条件 |
| --- | --- |
| `400` | 租户 ID 无效返回 `INVALID_TENANT_ID`，页大小无效返回 `INVALID_QUERY_PARAMETERS`。 |
| `401` | 缺少可信会话返回 `AUTHENTICATION_REQUIRED`。 |
| `403` | 缺少目标企业成员关系返回 `TENANT_MEMBERSHIP_REQUIRED`，不存在的企业使用同一响应。 |

### 重试失败任务

`POST /api/v1/tenants/{tenantId}/sync-jobs/{syncJobId}/retry` 需要目标企业的 `ADMIN` 会话和有效 CSRF。JSON 请求示例为 `{"executionNumber":1}`，编号取自失败任务列表中的正整数。成功返回 `200`、`Cache-Control: no-store` 和 `{"syncJobId":"901","executionNumber":1,"status":"PENDING"}`。成功重排保留原任务 ID、创建时间、原发起人和创建幂等键，清空上一轮结果，下一次领取才将执行编号递增。

`CLOUD_READ_FAILED`、`SYNC_EXECUTION_FAILED` 和 `SYNC_EXECUTION_INTERRUPTED` 可重试。初次执行与重试合计最多三次。`REQUESTER_NOT_ADMIN` 和 `CLOUD_ACCOUNT_NOT_FOUND` 为终态失败。重排时按租户、任务 ID、`FAILED`、预期编号、允许的失败码和次数上限原子更新。

| 状态 | 错误码与触发条件 |
| --- | --- |
| `400` | `INVALID_TENANT_ID`、`INVALID_SYNC_JOB_ID` 或 `INVALID_SYNC_JOB_EXECUTION_NUMBER`。 |
| `401` | CSRF 校验通过后缺少可信会话，返回 `AUTHENTICATION_REQUIRED`。 |
| `403` | CSRF 校验失败返回 `CSRF_INVALID`，缺少目标企业管理员权限返回 `TENANT_ADMIN_REQUIRED`。 |
| `404` | 目标企业内任务不存在，返回 `SYNC_JOB_NOT_FOUND`。跨企业任务 ID 使用同一响应。 |
| `409` | 状态变化、编号过旧、失败码不可重试或次数耗尽，返回 `SYNC_JOB_NOT_RETRYABLE`。 |

## 操作审计

Day 19 在 `audit` 领域实现了六类业务审计，S2（[V10](../src/main/resources/db/migration/V10__extend_audit_log_for_tenant_events.sql)）补充创建企业与添加企业成员两类，共八类。首版从 V9 生效后的新业务操作开始记录，无历史回填；V10 后新产生的创建企业与添加成员操作开始记审计。首版不记录登录、退出和被拒绝的请求。验收状态见 [Day 19 操作审计](PROGRESS.md#day-19--操作审计) · [S2 记录](PROGRESS.md#s2--v10-审计扩展创建企业与添加成员2026-12-18)。

### 审计表与租户归属

[V9](../src/main/resources/db/migration/V9__create_audit_log.sql) 新建 InnoDB `audit_log` 表，默认字符集为 `utf8mb4`。必填 `tenant_id` 引用 `tenant(id)`，更新和删除均为 `RESTRICT`。操作者、对象和原发起人的 ID 作为历史值保存，写入点通过可信业务上下文确认对象归属。

| 字段 | 类型及语义 |
| --- | --- |
| `id`、`tenant_id` | 有符号 `BIGINT`，均必填。`id` 为自增主键。 |
| `occurred_at` | `DATETIME(6) NOT NULL`，由写入 SQL 通过 `UTC_TIMESTAMP(6)` 赋值。 |
| `actor_type`、`actor_user_id` | `VARCHAR(8)` 和可空 `BIGINT`。`USER` 必须有正整数用户 ID，`SYSTEM` 的用户 ID 为空。 |
| `action`、`target_type`、`target_id` | `VARCHAR(40)`、`VARCHAR(24)` 和正整数 `BIGINT`，均必填。对象为 `CLOUD_ACCOUNT`、`SYNC_JOB`、`TENANT` 或 `TENANT_MEMBER`。 |
| `outcome`、`reason_code` | `VARCHAR(16)` 和可空 `VARCHAR(40)`。结果为 `SUCCEEDED` 或 `FAILED`，后者必须写入允许的失败原因。 |
| `requested_by_user_id`、`execution_number` | 可空 `BIGINT` 和 `INT NOT NULL DEFAULT 0`。仅同步任务事件保存原发起人；执行结果和重试保存正编号，其他事件用 `0`。 |

`uk_audit_log_event` 对 `(tenant_id, target_type, target_id, action, execution_number)` 强制唯一。分页索引为 `ix_audit_log_tenant_id (tenant_id, id)`。表和写入模型同时约束操作者、对象、动作和结果的组合。普通失败原因允许 `REQUESTER_NOT_ADMIN`、`CLOUD_ACCOUNT_NOT_FOUND`、`CLOUD_READ_FAILED` 和 `SYNC_EXECUTION_FAILED`，中断使用 `SYNC_EXECUTION_INTERRUPTED`。

### 写入链路与事务

`tenant`、`cloudaccount` 和 `sync` 负责业务授权与状态变更，通过 [AuditLogWriter](../src/main/java/com/cloudopshub/audit/service/AuditLogWriter.java) 写入类型化 [AuditEvent](../src/main/java/com/cloudopshub/audit/entity/AuditEvent.java)。写入方法使用 `Propagation.MANDATORY` 加入调用方事务，由 [AuditLogMapper](../src/main/java/com/cloudopshub/audit/mapper/AuditLogMapper.java) 追加审计行。`USER` 使用真实会话中的操作者 ID，定时执行和过期扫描使用 `SYSTEM`。人工重试同时保存实际重试人和任务原发起人，执行前仍复核原发起人的权限。

| 动作 | 操作者 | 写入条件及事务边界 |
| --- | --- | --- |
| `TENANT_CREATED` | 创建企业的用户 | 企业与其首位 `ADMIN` 插入后、同一事务内追加；`target_id` 为企业 ID，`requested_by_user_id` 为空。 |
| `TENANT_MEMBER_ADDED` | 执行添加的管理员 | 成员记录实际插入并取得 ID 后、同一事务内追加；`target_id` 为成员记录 ID，`requested_by_user_id` 为空。 |
| `CLOUD_ACCOUNT_REGISTERED` | 登记账号的用户 | 账号实际插入并取得 ID 后追加，与账号同事务。 |
| `SYNC_JOB_CREATED` | 任务创建人 | 只记录首次创建，与 `PENDING` 任务同事务。 |
| `SYNC_JOB_RETRIED` | 实际发起重试的管理员 | 条件重排影响一行后记录，与重新排队同事务，保存被重试的失败执行编号。 |
| `SYNC_EXECUTION_SUCCEEDED` | 系统执行器 | 有效执行成功更新终态后记录，资源、状态与审计同事务。 |
| `SYNC_EXECUTION_FAILED` | 系统执行器 | 在独立失败事务内更新终态并写入审计。 |
| `SYNC_EXECUTION_INTERRUPTED` | 系统扫描器 | 每条候选独立处理，只有过期更新影响一行时才记录，中断状态与审计同事务。 |

重复登记、同键重放、重试竞争输家和过期旧执行者均不会追加成功审计。审计插入失败会回滚对应事务，HTTP 写入返回 `500 AUDIT_WRITE_FAILED`。同步执行遇到审计写入故障或事务异常时不追加普通失败终态。仍为 `RUNNING` 的任务由执行有效期和后续扫描恢复，每条过期候选独立提交或回滚。审计只保存批准的结构化字段，业务日志只保留必要标识和安全错误类别。 [任务执行器](../src/main/java/com/cloudopshub/sync/service/SyncJobRunner.java) · [审计异常响应](../src/main/java/com/cloudopshub/audit/controller/AuditWriteExceptionHandler.java)

### 审计查询接口

`GET /api/v1/tenants/{tenantId}/audit-logs` 仅允许目标企业的 `ADMIN`。Controller 从已认证的服务端主体取用户 ID，`AuditLogQueryService` 通过 `TenantMemberService.requireTenantAdmin` 校验，再调用审计 Mapper。客户端提交的用户 ID 或角色不参与授权。 [Controller](../src/main/java/com/cloudopshub/audit/controller/AuditLogController.java) · [查询服务](../src/main/java/com/cloudopshub/audit/service/AuditLogQueryService.java)

- 路径 `tenantId` 和可选 `beforeId` 采用无前导零的十进制正整数，范围为 `1` 至 `9223372036854775807`。省略游标查询首页。可选 `limit` 只接受 ASCII 数字，默认 `20`，范围为 `1–100`，显式空值无效。
- S4 新增可选筛选参数（AND 组合，均可省略）：`action`（`AuditEvent.Action` 枚举名）、`outcome`（`SUCCEEDED`/`FAILED`）、`targetType`（`CLOUD_ACCOUNT`/`SYNC_JOB`/`TENANT`/`TENANT_MEMBER`）、`occurredFrom`、`occurredTo`（UTC ISO 8601 时间，可带 `Z` 或偏移，按 UTC 解析；闭区间 `>=`、`<=`）。任一参数为空字符串、取值非法或 `occurredFrom` 晚于 `occurredTo` 时返回 `400 INVALID_QUERY_PARAMETERS`（筛选参数无效）且不查询成员。 [S4 决策](DECISIONS.md#s4--审计查询过滤与复合索引2026-12-18)
- SQL 始终绑定 `tenant_id`，带筛选时追加 `action`/`outcome`/`target_type`/`occurred_at` 条件，带游标时追加 `id < beforeId`，按 `id DESC` 读取 `limit + 1` 行。存在额外行时，用最后一条实际返回记录的 ID 作为 `nextCursor`。恰好满页但无额外行时游标为 `null`。空页返回 `{"items":[],"nextCursor":null}`。游标只用作当前企业查询的上界，无需查询游标归属或总数。V11 为上述筛选新增复合索引 `(tenant_id, action, id)`、`(tenant_id, outcome, id)`、`(tenant_id, target_type, id)`、`(tenant_id, occurred_at, id)`。
- 响应中所有 `BIGINT` ID 均为十进制字符串，浏览器直接传递原字符串。`occurredAt` 使用 UTC ISO 8601。系统事件的 `actorUserId`、云账号登记的 `requestedByUserId`、不涉及执行轮次的 `executionNumber` 和成功事件的 `reasonCode` 各自返回 `null`。只返回响应 DTO 中列出的公开字段。 [响应 DTO](../src/main/java/com/cloudopshub/audit/dto/AuditLogItemResponse.java)

例如 `GET /api/v1/tenants/101/audit-logs?limit=20&beforeId=801` 可以返回以下末页。

```json
{"items":[{"auditLogId":"800","tenantId":"101","occurredAt":"2026-12-12T02:15:04.123456Z","actorType":"USER","actorUserId":"1002","action":"SYNC_JOB_RETRIED","targetType":"SYNC_JOB","targetId":"901","requestedByUserId":"1001","executionNumber":1,"outcome":"SUCCEEDED","reasonCode":null}],"nextCursor":null}
```

成功及约定的错误响应均设置 `Cache-Control: no-store`，错误体包含稳定的 `code` 和面向调用方的 `message`。

| 状态 | 错误码与触发条件 |
| --- | --- |
| `200` | 管理员查询成功，返回 `items` 和 `nextCursor`。 |
| `400` | 路径租户 ID 无效返回 `INVALID_TENANT_ID`；游标、页大小或 S4 筛选参数（`action`/`outcome`/`targetType`/`occurredFrom`/`occurredTo`）无效返回 `INVALID_QUERY_PARAMETERS`。 |
| `401` | 缺少可信认证身份，返回 `AUTHENTICATION_REQUIRED`。 |
| `403` | 普通成员、非目标企业成员及不存在的企业统一返回 `TENANT_ADMIN_REQUIRED`。 |

### 工作台审计面板

[工作台](../frontend/src/TenantWorkspace.tsx) 只在服务端确认当前企业角色为 `ADMIN` 后挂载 [审计面板](../frontend/src/AuditLogsPanel.tsx)。面板展示 UTC 时间、操作者、动作、对象、执行编号和结果，重试事件同时显示原发起人。加载更多追加结果，手动刷新回到首页。审计请求有 10 秒等待上限，超时后可在当前企业重试，续页失败保留原记录和游标。首页刷新可取消在途续页，切换企业取消旧请求和计时器，已失效的响应不再更新界面。

审计 `401` 进入会话失效流程。`403` 清空审计数据并让工作台撤下旧管理员入口，然后重新查询服务端角色。确认 `MEMBER` 后继续显示合法的云账号、资源和同步任务读视图。确认失去成员资格后隐藏企业业务内容，保留企业选择器。一轮最多自动复核一次，同一轮再次被拒绝时提供人工重试，防止重复挂载和连续请求。

## 可观测性

S7 引入最小可观测性：Micrometer 业务指标 + 后台线程 `traceId` + Actuator 暴露。 [S7 决策](DECISIONS.md#s7--可观测性指标与调度线程的关联标识2026-12-18)

- 指标（`common.observability.SyncMetrics`，低基数标签，不含租户/任务 ID）：`cloudops.sync.jobs.claimed`、`cloudops.sync.jobs.executed{outcome=SUCCEEDED|FAILED|DISCARDED}`、`cloudops.sync.execution.duration{outcome}`、`cloudops.sync.retries.queued`、`cloudops.sync.expired.recovered`、`cloudops.audit.query.duration`、`cloudops.cloud.http.read.duration{outcome=ok|failed}`。
- `common.observability.TraceContext.openScope()` 为调度线程的每轮工作生成 16 位十六进制 `traceId` 写入 MDC，关闭时恢复/清理；`SyncJobScheduler` 在 `runPendingJobs`/`recoverExpiredJobs` 外层建立 scope。
- Actuator 暴露 `health`、`info`、`prometheus`（`management.endpoints.web.exposure.include`）；`/actuator/**` 不在 `/api/**` 安全链内，部署时应由运维限制访问。Prometheus registry 依赖 `micrometer-registry-prometheus`（Boot BOM 管理版本）。
- 尚未纳入：Prometheus/Grafana 编排与告警、OpenTelemetry 后端、按租户标签、驱动层更细的 retry/熔断事件计数。

## 目标架构

在单个 Maven 模块内按业务领域组织 `com.cloudopshub`。以下职责涵盖现有实现和各领域后续演进的边界。

| 包 | 职责 |
| --- | --- |
| `identity` | 用户、身份、角色和权限 |
| `tenant` | 企业租户及成员关系 |
| `cloudaccount` | 云账号生命周期、凭据引用和云厂商适配器 |
| `inventory` | 资源清单、资源归属、查询与分页 |
| `sync` | 资源同步任务、状态、重试和结果 |
| `audit` | 关键操作的审计与查询 |
| `common` | 跨领域共享基础设施和通用组件 |

- Controller 校验 HTTP 输入并映射 DTO。Service 负责业务规则、授权和事务。Mapper 负责持久化。跨领域调用使用公开的 Service 或应用接口。
- 从可信的调用方身份建立租户上下文，缺少授权上下文时拒绝访问。租户专属业务表使用 `tenant_id`，并将租户范围纳入查询、写入、关联和租户内唯一约束。
- 优先保存云凭据引用。凭据不得出现在日志、响应、审计记录或测试数据中。云 API 调用置于数据库事务之外，重试路径须考虑幂等。
- 通过 `src/main/resources/db/migration/` 下的 Flyway 版本化脚本演进表结构。工程约束和例外以根目录 [AGENTS.md](../AGENTS.md) 为准。

## Codex 工作流（模式 B）

技术讨论、架构设计、编码、测试、审查和项目管理都在 CloudOps Hub 的 Codex 项目聊天中进行。Codex 负责调查、实现和验证，项目负责人确认关键取舍并验收。

1. **开始新任务。** 在 Codex 中选择 CloudOps Hub 项目。从 [AGENTS.md](../AGENTS.md) 和目标目录的规则开始，查看 Git 状态、相关差异与实现。用本页补齐背景，读 [PROGRESS.md](PROGRESS.md) 找到当前任务，用 [ROADMAP.md](ROADMAP.md) 确认阶段验收条件，查 [DECISIONS.md](DECISIONS.md) 了解技术取舍。
2. **执行并验证。** 写清任务目标、范围和验收条件。保留已有改动并做范围内修改。查看 Git diff，运行任务范围和环境允许的检查，记录实际命令、结果和未验证项。
3. **留下交接。** 完成开发任务后更新 [PROGRESS.md](PROGRESS.md)，记录结果、阻塞和下一步。项目事实变化时更新本页，阶段或验收条件变化时更新路线图，重要技术取舍变化时记入决策。代码、配置、Git 历史和验证结果用于核实文档中的事实。提交或推送按任务授权执行。

新聊天可直接粘贴下面这段，再补充具体目标和限制。

> 请先读根目录 AGENTS.md 和 docs 中的 PROJECT_CONTEXT、ROADMAP、PROGRESS、DECISIONS，核对 Git 状态和相关实现。按本次目标执行，或者在未指定目标时，从 PROGRESS 继续下一个可执行任务。保留已有改动，按验收条件验证，并记录实际结果和下一步。
