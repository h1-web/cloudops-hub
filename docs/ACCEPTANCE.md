# CloudOps Hub 浏览器冒烟验收

本手册用于在独立环境重复执行 A01–A10。工具使用 PowerShell、Node.js、Edge CDP 和现有 Java 业务服务，连接真实 Spring Boot 和隔离 MySQL。业务全量矩阵及本工具的实测记录分别见 [Day 20 验收](PROGRESS.md#day-20--双企业联调与第四周验收) 和 [Day 21 质量验收](PROGRESS.md#day-21--综合质量验收)。

## 环境与准备

- Windows 上的 PowerShell 7.2 或更新版本、JDK 17、Node.js 22.12 或更新版本、`frontend/package.json` 声明的 pnpm 版本，以及已安装的 Microsoft Edge。Day 21 的构建实测使用 JDK 17.0.10、Maven Wrapper 的 Maven 3.10.2、Node.js 24.22.3、pnpm 11.25.0。浏览器每轮使用新的无头独立配置目录。
- 从待验收提交导出独立源码副本，使用仓库的 Maven Wrapper 和锁文件，在该副本生成 Spring Boot 可执行 JAR 与前端生产构建。默认读取 `target/cloudops-hub-0.0.1-SNAPSHOT.jar` 和 `frontend/dist`。使用同一提交的产物，并保留既有验收报告及演示环境使用的构建。
- 选择已核实归属的本机 MySQL 8.0.42 实例。每轮运行前，由操作者在授权下创建全新的空库和专用账号。库名使用 `cloudops_day21_e2e_` 加 8–16 位小写十六进制。脚本通过预检后应用现有 V1–V9。

在独立副本根目录执行打包。首次缓存不足时，在授权下使用 Maven Central 或已配置的可信仓库联网构建。若使用隔离 Maven 设置文件，通过 `-gs` 和 `-s` 传入，确认联网构建所用设置未强制离线。下载范围由现有 POM 和插件决定。

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -DskipTests package
```

缓存完整后可离线重复打包。两个打包命令均跳过测试，后端回归需单独执行和取证。

```powershell
.\mvnw.cmd --offline --batch-mode --no-transfer-progress -DskipTests package
```

在独立副本的 `frontend` 目录检查类型并构建。前端缓存不足时，可在授权下联网运行 `pnpm install --frozen-lockfile` 获取锁定依赖。

```powershell
pnpm install --frozen-lockfile --offline
pnpm exec tsc --noEmit --project tsconfig.json
pnpm run build
```

## 数据库权限和环境变量

用仅供本轮、限定 `@127.0.0.1` 的两个账号，分别授予以下库级权限。MySQL 未启用 `partial_revokes` 时，库级授权中的下划线需逐个转义，保证只匹配该库。工具检查实际账号、权限集合、实例 UUID、数据目录、版本、端口和当前库。只有迁移账号能改表结构。

| 角色 | 本轮库权限 |
| --- | --- |
| 运行与夹具写入 | `SELECT, INSERT, UPDATE` |
| Flyway | `SELECT, INSERT, UPDATE, CREATE, ALTER, INDEX, REFERENCES` |

| 进程环境变量 | 内容 |
| --- | --- |
| `CLOUDOPS_SMOKE_DB_URL` | `jdbc:mysql://127.0.0.1:<端口>/cloudops_day21_e2e_<运行标识>`，无查询参数 |
| `CLOUDOPS_SMOKE_DB_SERVER_UUID`、`CLOUDOPS_SMOKE_DB_DATADIR` | 从已核实的隔离实例获得的 UUID 和数据目录 |
| `CLOUDOPS_SMOKE_DB_USER`、`CLOUDOPS_SMOKE_DB_PASSWORD` | 本轮运行账号 |
| `CLOUDOPS_SMOKE_FLYWAY_USER`、`CLOUDOPS_SMOKE_FLYWAY_PASSWORD` | 本轮迁移账号，和运行账号不同 |

通过本机受控方式把凭据提供给调用进程的环境变量，避免写入命令参数或日志。A、B 的登录凭据每轮生成，仅传给初始化和浏览器子进程。入口拦截继承的 Spring、JVM、Node 和冒烟环境覆盖。报告仅保存允许的业务字段、断言及脱敏状态。浏览器配置、截图和报告留在仓库外。

## 运行方式

从仓库根目录执行。提前为 `$SmokeSource`、`$SmokeOutput` 和 `$EdgeExecutable` 设置本轮源码副本、外部报告目录和 `msedge.exe` 的路径。输出根目录必须在仓库和独立源码副本之外，两个端口须各自空闲。可用 `-BackendJar` 指定独立副本内的可执行 JAR。

```powershell
pwsh -NoProfile -File .\tools\acceptance\run-smoke.ps1 `
  -SourceDir $SmokeSource `
  -OutputDir $SmokeOutput `
  -EdgePath $EdgeExecutable `
  -ApplicationPort 8281 -GatewayPort 5281
```

入口从 `java.home` 选择 JDK 实际可执行文件，以便核对 JVM 进程与监听端口归属。脚本解压 JAR 后以 `BOOT-INF/classes` 和 `BOOT-INF/lib` 组成类路径，用 `javac -encoding UTF-8` 编译验收入口，并以 `java -Dfile.encoding=UTF-8` 运行 `SeedSmokeFixtures seed` 和 `SeedSmokeFixtures serve`。前者核实空库、迁移及事务内造数，后者启动本轮应用及同步调度。正式 `java -jar` 通过单独的同源入口验收。 [部署与演示手册](DEPLOYMENT.md)

甲企业预置 1 个分页账号和 19 条 VM，乙企业的账号、资源、任务和审计初始为空。A 在甲为 `ADMIN`、乙为 `MEMBER`，B 在甲乙均为 `ADMIN`。账号、用户、租户和任务 ID 在本轮动态获得。

后端和同源网关仅绑定回环地址。网关提供本轮 `dist`，将 `/api/` 转发给本轮后端。浏览器使用 `http://127.0.0.1:<网关端口>/`，绕开 Vite 开发代理。入口核对监听者与本轮启动的进程是否一致，收尾只停止本轮进程。

| 工具 | 职责 |
| --- | --- |
| [run-smoke.ps1](../tools/acceptance/run-smoke.ps1) | 校验参数与端口，准备构建产物，编译及编排本轮进程，汇总退出和清理结果 |
| [SeedSmokeFixtures.java](../tools/acceptance/SeedSmokeFixtures.java) | 核实数据库和账号权限，执行 Flyway，调用业务服务准备夹具并启动专用验收应用 |
| [acceptance-gateway.mjs](../tools/acceptance/acceptance-gateway.mjs) | 在本机提供生产静态资源和同源 API 转发 |
| [edge-session.mjs](../tools/acceptance/edge-session.mjs) | 管理 Edge CDP 会话、真实 HTTP 状态采集、界面操作及失败截图 |
| [browser-smoke.mjs](../tools/acceptance/browser-smoke.mjs) | 执行十项场景，核对页面与 API 结果并写入脱敏报告 |

## 必验场景

| 编号 | 断言 |
| --- | --- |
| A01 | A 登录后刷新，确认工作台和同一身份恢复 |
| A02 | A、B 分别切换甲乙，核对页面和服务端角色 |
| A03 | 乙已有业务数据时，A 可读但管理员入口隐藏；携有效 CSRF 的登记请求返回真实 `403 TENANT_ADMIN_REQUIRED`，列表未写入 |
| A04 | 页面实际登记三个模拟账号，各 POST 响应头为 `201`，列表核对唯一账号及归属 |
| A05 | 两家正常同步各提交 `201`，等待真实 `SUCCEEDED` 并在页面核对终态；各读取 2 条 |
| A06 | 两家 `vm-001` 的内部 ID、账号、租户与主机名符合隔离预期 |
| A07 | 甲资源分页 20+1，续页使用原游标且无重复。实际请求同时包含账号、北区和状态。筛选 `RUNNING` 得到甲 `vm-001`，`STOPPED` 显示无匹配，清空后的请求移除三项参数并恢复原首屏 |
| A08 | B 重试 A 的失败任务，保持任务 ID、账号和原始发起人，执行编号递增，继续读取失败且无资源写入 |
| A09 | 甲 9 条、乙 3 条。按动作、对象和必要轮次核对唯一性，再核对操作者、原发起人、租户、轮次、结果和失败码。两轮执行失败均无同轮成功审计，创建和重试无额外记录 |
| A10 | 页面退出返回 `204`，同一会话随后请求受保护接口返回 `401` |

A03 在 A05 后运行，保证普通成员的入口断言在实际有账号和同步任务的页面上成立。S02 的故障代理重放、执行租约中断、真实降权和其余完整联调场景沿用专项验收，详见 [Day 20 验收矩阵](PROGRESS.md#实测结果与证据边界)。

## 退出结果与排查

每次运行生成一个新的 `smoke-<运行标识>` 目录。查看 `run-result.json` 的整体阶段、退出码、监听 PID、进程与清理记录，以及 `smoke-result.json` 的逐项结果。十项均为 `PASS` 且收尾成功时返回 `0`。失败、超时、未执行、报告缺失或清理失败均返回非零。

- 编译、启动和浏览器进程仅记录允许列表内的状态行，省略原始 stdout、stderr 和请求详情。HTTP 状态在响应头到达时记录，和响应体读取分开。
- 失败时报告实际操作的 A/B 会话。仅在该会话处于预期同源工作台且无密码输入框时保存截图，登录阶段失败看结构化状态。Edge 配置目录是本地诊断目录，分享证据时仅选脱敏报告和必要截图。
- 预检失败时确认两个端口空闲、JDK 包含 `javac`、Node 版本满足要求、JAR 含所需目录且 `dist/index.html` 存在。数据库错误先核对实例归属、空库状态及账号精确授权。任务超时时核对调度器、角色和资源归属。若监听 PID 校验失败，查看实际监听者和 `java.home`，保留归属检查。
- 每次计划重跑时准备独立空库、专用账号和独立报告目录。若中断前已迁移或造数，保留失败库及证据，用新的空库再验。脚本不删除库、账号或证据，复盘后由获授权操作者按本轮清单处理。

标准场景结束后，需独立查库时用只读授权核对 Flyway V9、角色、资源归属和审计记录。甲企业预期为 2 成员、3 账号、21 资源、2 任务、9 审计，乙企业为 2 成员、1 账号、2 资源、1 任务、3 审计。
