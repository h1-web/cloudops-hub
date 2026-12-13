# CloudOps Hub 同源部署与演示

本手册支持 Windows 上的回环演示。Spring Boot 可执行 JAR 在同一端口提供 React 生产静态资源和 `/api/v1`。云账号与实例来自 `MOCK`。本入口面向本机演示，正式公网部署须单独配置 HTTPS、Secure Cookie 和访问控制。

## 构建

从提交对应的干净检出或独立导出开始。准备 Windows 上的 PowerShell 7.2 或以上、JDK 17、Node.js 22.12 或以上、项目声明的 pnpm 11.25.0，以及已核实归属的 MySQL 8.0.42。浏览器可使用 Edge。

在仓库根目录执行以下命令。若依赖已缓存，Maven 可加 `--offline`，pnpm 可加 `--offline`。首次缓存不足时，从已配置的可信依赖仓库补齐现有版本。打包跳过测试，后端回归和浏览器验收独立执行。

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -DskipTests package
Push-Location frontend
pnpm install --frozen-lockfile
pnpm exec tsc --noEmit --project tsconfig.json
pnpm run build
Pop-Location
```

产物分别为 `target/cloudops-hub-0.0.1-SNAPSHOT.jar` 和 `frontend/dist`。从同一检出执行初始化与启动，避免混用不同版本的 JAR 和前端。

## 初始化专用数据库

在已核实的回环 MySQL 实例创建一个独立空库，库名为 `cloudops_demo_` 加 8–16 位小写十六进制。创建两个仅允许 `@127.0.0.1` 且只授权给该库的账号。MySQL 的 `partial_revokes` 关闭时，库级授权中的下划线应逐个转义。

| 账号 | 权限 |
| --- | --- |
| 运行账号 | `SELECT, INSERT, UPDATE` |
| 迁移账号 | `SELECT, INSERT, UPDATE, CREATE, ALTER, INDEX, REFERENCES` |

下列值通过当前 PowerShell 进程的环境传入。使用本机受控的凭据来源或交互式掩码输入，避免将密码写入命令参数、脚本和报告。

| 环境变量 | 内容 |
| --- | --- |
| `CLOUDOPS_SMOKE_DB_URL` | `jdbc:mysql://127.0.0.1:<端口>/cloudops_demo_<标识>`，无查询参数 |
| `CLOUDOPS_SMOKE_DB_SERVER_UUID`、`CLOUDOPS_SMOKE_DB_DATADIR` | 已核实隔离实例的 `@@server_uuid`、`@@datadir` |
| `CLOUDOPS_SMOKE_DB_USER`、`CLOUDOPS_SMOKE_DB_PASSWORD` | 运行账号 |
| `CLOUDOPS_SMOKE_RUN_ID` | 本次生成的独立 12 位小写十六进制，初始化及重启沿用同值 |
| `CLOUDOPS_SMOKE_FLYWAY_USER`、`CLOUDOPS_SMOKE_FLYWAY_PASSWORD` | 迁移账号，仅初始化时需要 |
| `CLOUDOPS_SMOKE_LOGIN_A`、`CLOUDOPS_SMOKE_LOGIN_B` | 两个独立演示密码，仅初始化及自行登录时需要 |

将 `$DemoState` 设为仓库外、尚不存在的本轮目录，将 `$DemoPort` 设为空闲端口，再执行：

```powershell
.\tools\demo\run-demo.ps1 -Mode Initialize -StateDir $DemoState
.\tools\demo\run-demo.ps1 -Mode Start -StateDir $DemoState -Port $DemoPort
```

初始化工具核验实例、库、账号授权和空库，执行 V1–V9 并用业务服务创建甲乙企业、测试成员以及甲的分页夹具。用户名和租户 ID 在状态目录的 `fixture.json`。A 在甲为 `ADMIN`、乙为 `MEMBER`，B 在甲乙均为 `ADMIN`。两家企业的正常与失败模拟账号由后续演示登记。

启动前会复核运行账号、V9 迁移历史、夹具和初始化时的 JAR 哈希。正式运行以 `java -jar` 启动，仅传入运行账号，使用生产静态目录，启用同步调度。迁移在初始化步骤完成。当前演示使用回环 HTTP，启动器仅在此模式下关闭 Cookie 的 `Secure` 标志，沿用 `HttpOnly`、`SameSite=Lax` 和 CSRF 校验。浏览器使用 `http://127.0.0.1:<端口>/`，刷新使用同一入口。

在启动所在终端按 Ctrl+C 停止应用，再确认该端口已释放。按原参数启动可复用同一演示库。重新演示全流程时新建空库和状态目录。脚本保留已有数据和账号。

## 双企业演示顺序

1. A 登录，刷新后确认同一会话。切换甲乙核对管理员和普通成员视图。B 在独立浏览器会话登录。
2. 在甲登记 `mock-acct-a` 与 `mock-acct-fail`，B 在乙登记 `mock-acct-b`。分别提交两家正常账号的同步，待状态成功后刷新任务和资源。
3. 两家各获得 2 条真实业务导入的模拟 VM。比较同名 `vm-001` 的企业、账号与内部 ID。甲资源为预置 19 条加正常同步的 2 条，可验证 20+1 分页和账号、地区、状态组合筛选。
4. A 提交甲的失败账号同步，待 `CLOUD_READ_FAILED`。B 在甲人工重试同一任务，刷新后验证执行编号推进且仍为模拟读取失败。
5. 用管理员审计核对登记、任务创建、执行结果和重试。确认 B 是实际重试人、A 是原发起人。切乙核对审计及任务归属。A 在乙保留普通成员读取权限。
6. 退出，验证受保护接口返回 `401`。更广的权限、幂等、租约中断与故障用例见 [验收手册](ACCEPTANCE.md) 和 [历史矩阵](PROGRESS.md#day-20--双企业联调与第四周验收)。

## 排查

- 首页或资源失败时检查 `frontend/dist/index.html` 与哈希资源文件，并确认访问的是启动端口的根路径。本版工作台通过根路径运行。
- 初始化拒绝时核对实例 UUID、数据目录、版本、`@127.0.0.1` 授权、库名及空库要求。迁移或初始化中断时，保留原库和日志，用新的专用空库复验。
- 登录后无法恢复会话时检查浏览器所用主机、端口和 Cookie 配置。HTTP 回环演示通过同源 `/api/v1` 工作，写请求须通过现有 CSRF 流程。
- 同步长时间停在等待时，检查正式启动参数、应用进程、调度及所选账号。失败的模拟账号按设计持续失败，可用任务执行编号和审计记录核对重试。
