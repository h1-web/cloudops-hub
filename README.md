<p align="center">
  <img src="docs/showcase/cover.svg" width="100%" alt="CloudOps Hub · 多租户云资源管理工作台">
</p>

<h1 align="center">多租户云资源管理工作台</h1>

<p align="center">
  <a href="#demo">工作台演示</a> ·
  <a href="#design">架构与源码</a> ·
  <a href="#run">本地运行</a> ·
  <a href="#tests">测试结果</a>
</p>

CloudOps Hub 帮助运维人员在多个企业之间切换，盘点云主机、跟踪同步任务，并查明谁发起了任务、谁重试过、每次执行结果如何。

**两家企业都有一台 `vm-001`，同步时会互相覆盖吗？** 这是本项目可以直接复现的场景。甲企业的实例是「甲-网关」，乙企业的实例是「乙-应用」。系统按企业和云账号区分资源，用户切换企业后，工作台重新获取角色和资源列表。

> 云厂商由固定的 MOCK 适配器模拟，便于复现成功和失败场景。身份认证、权限检查、调度、事务与审计均在本地 Spring Boot 和 MySQL 中运行，无需真实云密钥。

<a id="demo"></a>
## 工作台演示

### 切换企业，验证权限和资源归属

同一用户 A 在甲企业是管理员，在乙企业是普通成员。下图中，A 可以查看乙的同步结果和两台主机。登记账号、发起同步和查看审计的操作仅向管理员开放，服务端也会独立校验权限。

![乙企业普通成员可以查看本企业的账号、同步任务和资源清单](docs/showcase/beta-member.png)

### 读懂一次失败重试

下图中的任务 **#3** 由用户 **#1** 发起，用户 **#2** 手动重试。审计中的「手动重试任务 · 成功」表示任务已重新排队。第 2 次执行仍然读取失败，所以任务列表依然显示「失败」。两条记录分别回答了操作是否受理、资源是否同步成功。

![任务 3 的两次执行均失败，审计保留重试操作者和原发起人](docs/showcase/sync-results.png)

<details>
<summary><b>复现以上场景</b> · 准备两个独立浏览器会话，分别登录 A 和 B</summary>

| 步骤 | 操作 | 预期结果 |
| --- | --- | --- |
| 1 | A 在甲登记 `mock-acct-a`，B 在乙登记 `mock-acct-b` | 两家企业各自看到本企业账号 |
| 2 | 分别发起同步，稍后点击「刷新任务与资源」 | 每家各导入两台虚拟机，`vm-001` 的名称不同 |
| 3 | A 在甲清空筛选并点击「加载更多」 | 19 条预置数据加 2 台虚拟机，首屏 20 条，续页 1 条 |
| 4 | A 在甲登记 `mock-acct-fail` 并同步，失败后由 B 在甲重试 | 同一任务进入第 2 轮，刷新审计可核对两名用户 |
| 5 | A 切到乙 | 显示普通成员视图，甲的资源与审计不再显示 |

</details>

<a id="design"></a>
## 架构与源码

后端采用单 Maven 模块，按身份、企业、云账号、资源、同步和审计划分业务。Spring Boot 同源提供 React 页面和 REST API。后台调度器通过 MySQL 领取任务，演示环境无需额外部署消息队列。

```mermaid
flowchart LR
  UI["React + TypeScript"] -->|/api/v1| HTTP["Spring Security + MVC"]
  HTTP --> S["业务服务"]
  S -->|MyBatis-Plus| DB[("MySQL 8")]
  T["Spring Task"] --> R["同步执行器"]
  R -->|领取与回写| DB
  R -->|事务外读取| M["MOCK 云适配器"]
```

| 工程问题 | 实现方式 | 代码入口 |
| --- | --- | --- |
| 修改 URL 中的企业 ID 能越权吗？ | 从认证会话取得用户身份，再按用户和目标企业查询成员关系，写操作另查管理员角色 | [租户授权](src/main/java/com/cloudopshub/tenant/service/TenantMemberService.java) |
| 同一次提交发了两遍怎么办？ | 创建请求携带幂等键，数据库唯一约束处理并发重复提交 | [任务服务](src/main/java/com/cloudopshub/sync/service/SyncJobService.java) · [V6 约束](src/main/resources/db/migration/V6__create_sync_job.sql) |
| 旧执行比新执行更晚返回怎么办？ | 以执行编号和租约校验写入资格。资源、成功状态及成功审计在同一事务中提交，过期结果回滚 | [执行器](src/main/java/com/cloudopshub/sync/service/SyncJobRunner.java) · [条件更新](src/main/java/com/cloudopshub/sync/mapper/SyncJobMapper.java) |
| 后端受理了重试，浏览器却超时了怎么办？ | 等待 10 秒后提示结果未确认，先刷新任务并读取最新执行编号，避免自动重复提交 | [重试面板](frontend/src/SyncJobsPanel.tsx) · [请求封装](frontend/src/auth.ts) |
| 切换企业时旧请求还在返回怎么办？ | 按企业重建工作区，取消旧请求，角色确认前隐藏管理入口 | [企业工作台](frontend/src/TenantWorkspace.tsx) |

<a id="run"></a>
## 本地运行

已验证环境为 Windows、PowerShell 7.2+、JDK 17、Node.js 22.12+、pnpm 11.25.0 和 MySQL 8.0.42。首次运行需准备独立空库。

**1. 在仓库根目录构建前后端**

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -DskipTests package
Push-Location frontend
pnpm install --frozen-lockfile
pnpm run build
Pop-Location
```

**2. 初始化演示数据**

按[部署手册](docs/DEPLOYMENT.md)设置专用数据库、迁移和运行账号、实例标识及两名用户的演示密码。确认连接的是本机专用空库后执行以下命令。请勿提交密码或状态目录。

```powershell
$DemoState = Join-Path $env:LOCALAPPDATA "CloudOpsHub\Demo01"
$DemoPort = 8425
.\tools\demo\run-demo.ps1 -Mode Initialize -StateDir $DemoState
```

**3. 启动工作台**

```powershell
.\tools\demo\run-demo.ps1 -Mode Start -StateDir $DemoState -Port $DemoPort
```

打开 `http://127.0.0.1:8425/`。用户名见状态目录中的 `fixture.json`，密码使用初始化时设置的值。按 Ctrl+C 停止应用。重启时沿用相同 JAR、运行环境和状态目录，只执行第 3 步。

<a id="tests"></a>
## 测试结果

以下为已记录的本机验收结果。构建示例跳过后端测试，表中数字来自独立回归。

| 验证范围 | 结果 | 证据与复现 |
| --- | --- | --- |
| 后端回归 | 252 项中 251 通过，1 项按配置跳过，0 失败 | [Day 22 回归记录](docs/PROGRESS.md#day-22--工作台超时修复与回归) |
| 其中的 MySQL 集成测试 | 58 / 58 通过，覆盖 V1–V9 迁移、并发与回滚 | [同步集成测试](src/test/java/com/cloudopshub/sync/controller/SyncJobIntegrationTest.java) |
| Edge 双企业演示 | 10 / 10 通过，覆盖登录、隔离、同步、审计与退出 | [浏览器验收手册](docs/ACCEPTANCE.md) · [测试脚本](tools/acceptance/browser-smoke.mjs) |

唯一跳过项为演示账号初始化测试，回归时关闭了 `cloudops.demo.init`。当前版本面向本机演示，真实云厂商、生产 HTTPS 部署和大规模审计查询性能尚未验收。

[架构与数据库设计](docs/PROJECT_CONTEXT.md) · [技术决策](docs/DECISIONS.md) · [路线图](docs/ROADMAP.md) · [开发记录](docs/PROGRESS.md)
