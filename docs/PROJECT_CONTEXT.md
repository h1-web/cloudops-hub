# CloudOps Hub 项目上下文

CloudOps Hub 是一个模拟企业研发环境的多租户云资源管理后端。平台将逐步支持企业成员管理、云账号接入、云资源清单、资源同步和操作审计。云账号、资源和同步记录必须有明确的租户归属，关键操作需要可追溯。

学习目标是用真实的业务任务练习需求分析、架构设计、代码阅读、AI 代码审查、调试、测试与交付。每个功能都应能说明调用链、数据归属、失败场景和验收方法。

## 技术与实现基线

| 领域 | 当前仓库和技术方向 |
| --- | --- |
| 应用与构建 | [pom.xml](../pom.xml) 声明 Java 17、Spring Boot 4.0.10 和单 Maven 模块。Windows 构建入口为 [mvnw.cmd](../mvnw.cmd)。 |
| Web | 已声明 Spring MVC、Jakarta Bean Validation 对应的 Spring Boot Starter 和 Actuator。主入口是 [CloudopsHubApplication.java](../src/main/java/com/cloudopshub/CloudopsHubApplication.java)。 |
| 持久化 | 已声明运行时 MySQL Connector/J。[应用配置](../src/main/resources/application.properties) 当前只设应用名。MySQL 8 测试库已完成 Flyway V1、V2 迁移及租户、平台用户和成员关系的数据层验收。 |
| 安全与缓存 | Spring Security 和 Redis 按后续阶段接入。接入时机及理由见 [DECISIONS.md](DECISIONS.md)。 |
| 测试 | 仓库含一个 [Spring 上下文冒烟测试](../src/test/java/com/cloudopshub/CloudopsHubApplicationTests.java)。另有显式启用的真实 MySQL Mapper 集成测试。实际验证记录见 [PROGRESS.md](PROGRESS.md)。 |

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
