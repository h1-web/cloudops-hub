# CloudOps Hub 项目上下文

CloudOps Hub 是一个模拟企业研发环境的多租户云资源管理后端。平台将逐步支持企业成员管理、云账号接入、云资源清单、资源同步和操作审计。云账号、资源和同步记录必须有明确的租户归属，关键操作需要可追溯。

学习目标是用真实的业务任务练习需求分析、架构设计、代码阅读、AI 代码审查、调试、测试与交付。每个功能都应能说明调用链、数据归属、失败场景和验收方法。

## 第一版需求

**使用者。** 企业租户内有管理员（`ADMIN`）和普通成员（`MEMBER`）。同一平台用户可以加入多家企业，并分别拥有各自的租户角色。平台开发与验收人员使用隔离的 MySQL 测试库和受控测试身份验证权限边界。

| 产品范围 | 核心场景与验收条件 |
| --- | --- |
| 当前已实现 | 建立平台用户、企业租户和成员关系。用户名全局唯一，同一用户在同一租户最多一条成员记录，即使并发加入也只能成功一次。调用方可查询自己的租户角色。甲、乙公司各自返回对应角色，未加入的租户返回 403，缺少可信身份返回 401，可信身份下非法租户 ID 返回 400。数据层和 Web 用例已有历史验收记录。 |
| 路线图已规划 | 先完成真实登录、可信身份映射和企业成员管理。后续逐步交付云账号接入、资源清单、同步与审计。按路线图验证租户隔离、凭据保护、同步幂等以及关键操作可追溯。 |
| 尚未确定 | 成员邀请和角色管理的具体流程、首个云厂商与首批资源类型均待确认。订单、计费、AI 助手是否纳入产品以及优先级也待确认。 |

第一周的验收范围是现有成员模型、受控身份下的角色查询，以及需求、架构、数据模型和接口文档。真实用户登录与正式授权链路的验收进入下一轮。 [路线图](ROADMAP.md) · [第一周验收记录](PROGRESS.md#第一周交付验收)

## 技术与实现基线

| 领域 | 当前仓库和技术方向 |
| --- | --- |
| 应用与构建 | [pom.xml](../pom.xml) 声明 Java 17、Spring Boot 4.0.10 和单 Maven 模块。Windows 构建入口为 [mvnw.cmd](../mvnw.cmd)。 |
| Web | 已声明 Spring MVC、Jakarta Bean Validation 对应的 Spring Boot Starter 和 Actuator。主入口是 [CloudopsHubApplication.java](../src/main/java/com/cloudopshub/CloudopsHubApplication.java)。 |
| 持久化 | 已声明运行时 MySQL Connector/J。[应用配置](../src/main/resources/application.properties) 当前只设应用名。MySQL 8 测试库已完成 Flyway V1、V2 迁移及租户、平台用户和成员关系的数据层验收。 |
| 安全与缓存 | 已确认 Spring Security 服务端会话和隔离演示账号，Day 7 实现。Redis 留待后续评估。 [决策记录](DECISIONS.md) |
| 测试 | 有 [Spring 上下文冒烟测试](../src/test/java/com/cloudopshub/CloudopsHubApplicationTests.java)、[Web 层测试](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerTest.java)，以及通过 `mysql-it` 和显式开关启用的 [Web 到 MySQL 集成测试](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerIntegrationTest.java) 与数据层回归。 |

## 当前架构

当前实现是一个 Maven 模块内的 Spring Boot 单体。实际落地的领域代码在 `identity` 和 `tenant`。`identity` 持有平台用户和调用方身份类型，`tenant` 持有企业租户、成员关系和角色自查接口。MyBatis-Plus 负责持久化访问，Flyway 管理 MySQL 表结构。

以小林的用户 ID 为 `1001`、甲公司为 `101`、乙公司为 `102` 为例。

1. 测试通过 MockMvc 在请求上注入 `PlatformUserPrincipal(1001)`。Controller 从 Servlet 请求读该 Principal，再校验 URL 中的租户 ID。`X-User-Id` 和 `userId` 参数既不能建立身份，也不能覆盖已注入的身份。 [身份类型](../src/main/java/com/cloudopshub/identity/security/PlatformUserPrincipal.java) · [Controller](../src/main/java/com/cloudopshub/tenant/controller/TenantMemberController.java)
2. `TenantMemberService.requireMemberRole` 通过 `findMember` 查询成员。Mapper 同时绑定 `tenant_id` 和 `user_id`，查询条件分别为 `(101, 1001)` 和 `(102, 1001)`。MySQL 返回两条不同的成员记录，角色分别为 `ADMIN` 和 `MEMBER`。 [Service](../src/main/java/com/cloudopshub/tenant/service/TenantMemberService.java) · [Mapper](../src/main/java/com/cloudopshub/tenant/mapper/TenantMemberMapper.java)
3. Controller 将目标租户 ID 和角色转换成 DTO。查不到成员记录时，Service 抛出成员权限异常，Controller 返回 403。 [成功 DTO](../src/main/java/com/cloudopshub/tenant/dto/MyTenantRoleResponse.java) · [错误 DTO](../src/main/java/com/cloudopshub/tenant/dto/ApiErrorResponse.java)

当前受控身份只在测试请求中构造。普通运行时尚无登录或令牌验证组件为请求设置此 Principal，所以命中该接口的匿名请求返回 401。Day 7 由 Spring Security 验证凭据并建立服务端会话，再从已认证的用户详情读取 `platform_user.id`，映射为可信的 `PlatformUserPrincipal`。租户角色仍按目标租户和平台用户双条件查询。 [真实 MySQL Web 测试](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerIntegrationTest.java)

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

## 角色查询接口

`GET /api/v1/tenants/{tenantId}/members/me` 查询调用方在目标租户中的角色，无请求体。`tenantId` 只接受 ASCII 十进制数字，数值范围为 `1` 到 `9223372036854775807`（含端点）。身份校验先于参数解析，因此匿名请求即便路径为 `/abc/members/me` 仍返回 401。只有可信身份和有效租户 ID 都通过校验才会查询成员。

下列四种响应均为 JSON，并设置 `Cache-Control: no-store`。成功体中的 `tenantId` 是 JSON 数值，`role` 是字符串。错误体使用稳定的 `code` 和面向调用方的 `message`，客户端按 `code` 分支。

| 状态 | 触发场景 | 最小示例 |
| --- | --- | --- |
| 200 | 小林在测试中以受控身份请求甲公司 `/api/v1/tenants/101/members/me` | `{"tenantId":101,"role":"ADMIN"}` |
| 400 | 可信身份请求 `/api/v1/tenants/abc/members/me`，或使用零、负数、溢出的 ID | `{"code":"INVALID_TENANT_ID","message":"租户 ID 必须是有效的正整数"}` |
| 401 | 匿名请求，或 Servlet Principal 类型不受信任 | `{"code":"AUTHENTICATION_REQUIRED","message":"需要已认证的调用方身份"}` |
| 403 | 可信身份查询未加入的租户，或请求不存在的租户。两者返回同一错误 | `{"code":"TENANT_MEMBERSHIP_REQUIRED","message":"无权访问目标租户"}` |

同一受控身份请求乙公司 `/api/v1/tenants/102/members/me` 时，最小成功体为 `{"tenantId":102,"role":"MEMBER"}`。示例中的 ID 用于说明契约，真实 MySQL 测试使用数据库分配的 ID。 [接口实现](../src/main/java/com/cloudopshub/tenant/controller/TenantMemberController.java) · [状态和 JSON 断言](../src/test/java/com/cloudopshub/tenant/controller/TenantMemberControllerTest.java)

## 登录接口草案

以下为 Day 6 已确认方向下的接口草案，待 Day 7 实现。认证响应设置 `Cache-Control: no-store`，错误体沿用 `code` 和 `message`。浏览器通过同源 Cookie 保持登录态，API 直接返回状态码和 JSON。

| 方法和路径 | 请求 | 成功响应 | 错误码 |
| --- | --- | --- | --- |
| `GET /api/v1/auth/csrf` | 无请求体，匿名可访问 | `200`，`{"headerName":"X-CSRF-TOKEN","token":"…"}` | — |
| `POST /api/v1/auth/login` | `application/x-www-form-urlencoded`，字段 `username`、`password`，带 CSRF 请求头 | `200`，`{"userId":1001,"username":"xiaolin"}`。服务端建立认证会话，浏览器接收会话 Cookie | `401 INVALID_CREDENTIALS`，统一用于账号不存在、尚无凭据或密码错误。CSRF 缺失或无效返回 `403 CSRF_INVALID` |
| `GET /api/v1/auth/me` | 无请求体，浏览器携带已有 Cookie | `200`，`{"userId":1001,"username":"xiaolin"}` | `401 AUTHENTICATION_REQUIRED`，会话缺失或已失效 |
| `POST /api/v1/auth/logout` | 无请求体，带 CSRF 请求头 | `204`，服务端使会话失效并清除 Cookie | `403 CSRF_INVALID` |

页面刷新时调用 `GET /api/v1/auth/me` 确认登录态。登录表单收到 `401 INVALID_CREDENTIALS` 时显示通用凭据错误。受保护接口返回 `401 AUTHENTICATION_REQUIRED` 时清理前端用户和企业选择状态，回到登录页。现有角色查询返回 `403 TENANT_MEMBERSHIP_REQUIRED` 时保留登录态，提示目标企业不可访问。收到 `403 CSRF_INVALID` 时重新获取 Token，必要时检查登录态，再由用户决定是否重试。

会话空闲超时为 30 分钟，登录成功更新会话 ID。会话 Cookie 使用 `HttpOnly`、`SameSite=Lax`、`Path=/`，本机回环 HTTP 使用 `Secure=false`，HTTPS 演示使用 `Secure=true`。浏览器在提交登录前获取 CSRF Token，并在登录成功或登出后的首次写操作前重新获取。真实登录和凭据表落在 Day 7，所属企业列表落在 Day 8。 [认证决策](DECISIONS.md) · [开发代理](../frontend/vite.config.ts)

## 目标架构

在单个 Maven 模块内按业务领域组织 `com.cloudopshub`。以下是规划中的包和职责。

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
