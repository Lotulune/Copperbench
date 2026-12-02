# 任务授权与自动验收

本文描述 Stage 15 之后新增的源码能力；使用它们需要包含本次改动的 Copperbench 构建。已经发布的安装包不会自动获得这些接口。

## 一次授权，持续执行

在桌面 **AI 与 MCP → 任务授权** 中填写任务名称、绝对目录、允许的操作和有效期。审查范围后点击“确认授权”，把返回的授权 ID 提供给 agent。默认有效期为 2 小时，最长 24 小时；授权目录包括其子目录。

| 范围 | 允许的 Copperbench 操作 |
| --- | --- |
| `create` | 在授权目录中创建工作区 |
| `edit` | 内容、资产和注册表修改，应用工作区计划，创建恢复点，准备测试模板，发布数据生成结果 |
| `build` | 生成和构建 |
| `test` | 校验、数据生成、GameTest |
| `run_client` | 运行客户端 |
| `run_server` | 运行专用测试服务器，须另行接受 Minecraft EULA |
| `restore` | 恢复历史版本，仍保留恢复前安全恢复点和 revision 检查 |

默认选择 `create,edit,build,test,run_client`。恢复历史版本和专用服务器需要单独选择。首次没有可用桌面工作区时，也可在具有图形会话的本机终端签发授权：

```powershell
.\copperbench.exe bootstrap authorize-task `
  --root "D:\ModProjects\BellTrial" `
  --label "寻路铃开发与验收" `
  --capabilities create,edit,build,test,run_client `
  --ttl-seconds 7200
```

此步骤显示一次本机确认窗口。若终端启动的窗口不可见，可直接使用桌面“AI 与 MCP”中的任务授权表单。无图形会话时会明确拒绝签发；agent 不能用 `--approve`、`userApproved: true` 或工作区中的文件自行批准。

签发后，创建工作区不再逐次弹窗，也不再把建议工作区目录当成硬性根目录：

```powershell
$taskGrant = '<user-issued authorization ID>'
.\copperbench.exe bootstrap create-workspace `
  --generator-id fabric-1.21.1 --mod-name "Wayfinder Bell" --mod-id wayfinder_bell `
  --workspace-folder "D:\ModProjects\BellTrial\wayfinder_bell" `
  --task-authorization $taskGrant --no-prompt true
```

MCP 写请求使用可选字段 `taskAuthorizationId`。CLI 对应 `--task-authorization`。TypeScript SDK 的 `taskAuthorizationId` 选项和 Python SDK 的 `task_authorization_id` 选项会把 ID 附到相关写请求；查询、取消和撤销不依赖仍然有效的任务授权。

```typescript
const client = CopperbenchClient.fromWorkspace(workspacePath, mcpToken, {
  taskAuthorizationId: approvedTaskId
});
await client.initialize();
await client.prepareGameTests(currentRevision);
// Retain the returned task ID and poll getTask(taskId, lastLogSequence).
```

撤销可以在桌面完成，也可调用 `revoke_task_authorization`，或运行：

```powershell
.\copperbench.exe bootstrap list-authorizations
.\copperbench.exe bootstrap revoke-authorization --authorization-id $taskGrant
```

授权记录持久化于用户配置目录下的 `task-authorizations`，由工作区之外的私有密钥签名。每次提交相关操作都会重新检查签名、目录、操作范围、到期和撤销状态。MCP 的查询和撤销限于覆盖当前工作区的授权；本机 UI 可管理本用户签发的全部任务授权。MCP 审计保留请求中的授权 ID。

**授权是补充批准机制。** 它不会替换 MCP 认证、提升 Read Only 连接或取消 revision 检查，也不会开放外部发布、凭据导出和 Java 插件启用。原本由 Workspace 连接允许的基础编辑/构建权限仍然存在；撤销任务授权不会撤销该连接令牌。到期和撤销阻止后续使用此授权的请求，已启动任务需通过任务面板或 `cancel_task` 取消。目录检查约束 Copperbench 操作，Gradle 脚本仍以当前系统用户执行，并非操作系统沙箱。

## 测试机与 CI：无人值守创建工作区

任务授权最长 24 小时，签发时要本机确认一次。定期无人值守运行的测试机或 CI（例如每周试用）可以改为长期允许在某个目录下创建工作区：

```powershell
.\copperbench.exe bootstrap allow-unattended-create --root "D:\CopperbenchTrials" --label "每周试用"
```

之后在该目录（含子目录）中执行 `bootstrap create-workspace`，不需要 `--task-authorization`，也不弹窗；成功结果的 `data.approval.source` 为 `unattended_create`，并记录目录、标签和策略文件位置。要导入的数据包 ZIP 也必须在允许的目录中。

这项设置放宽了确认要求：能在这台机器上运行 Copperbench 的任何进程，包括 agent，都可以在允许的目录中创建工作区，也可以运行同一命令添加目录。因此只在测试机或 CI 上使用，不要在日常开发机上添加个人目录。它只覆盖创建工作区；修改、构建、测试和运行客户端仍按原来的方式授权。不能允许整个磁盘。

策略保存在用户配置目录 `task-authorizations/unattended-create.json`，用同一把私钥签名；手工改动该文件后签名失效，所有目录都不再生效，需要删除该文件后重新添加。查看和撤销：

```powershell
.\copperbench.exe bootstrap list-unattended-create
.\copperbench.exe bootstrap revoke-unattended-create --root "D:\CopperbenchTrials"
```

未允许的目录仍返回 `USER_APPROVAL_REQUIRED`，`denial.unattendedCreate` 说明原因（未配置、目录不在范围内或策略无效）。MCP 的 `create_workspace` 不读取这项设置。

## 从模板到玩法验收

1. MCP 调用 `prepare_game_tests({expectedRevision, taskAuthorizationId})`，或执行 `headless ... prepare-game-tests`。
2. 编辑 `src/gametest/java` 下的测试，并按需修改 `copperbench-tests.json`。
3. 调用 `run_gametest` 或执行 `headless ... run-gametest`。
4. 查询任务直到终态，再检查 `task.verification` 的结果、用例和被测内容。

接管的 Gradle 工程（[ADR-0020](../adr/0020-adopt-existing-gradle-projects.md)）流程相同，但测试放在 `src/copperbenchTest`，工程自己的构建不会编译它们；`createdPaths` 列出实际位置。没有 `copperbench-tests.json` 时返回 `GAMETEST_NOT_CONFIGURED`，不会猜测工程的测试任务。

准备命令会创建配置、README 和版本对应的加载检查用例；已有配置或测试文件不会被覆盖。具备本地历史服务时，准备前先创建恢复点。**初始用例只验证模组加载，玩法行为需要自己补充断言。** 桌面任务面板在测试失败时提供“准备测试模板”，准备完成后可直接“运行测试”。

默认配置：

```json
{
  "schemaVersion": "1.0",
  "mode": "packaged_jar",
  "sourceDirectory": "src/gametest/java",
  "resourceDirectory": "src/gametest/resources",
  "entrypoints": ["copperbench.acceptance.AcceptanceTests"],
  "minimumTests": 1
}
```

`packaged_jar` 模式使用当前生成器固定的 Minecraft、Loader、API 和 Gradle 插件坐标。产品自动构建真实工作区快照，选择唯一的模组 JAR，创建独立测试宿主，并复制该 JAR 到宿主的 `run/mods`。宿主包含测试源码与加载/报告辅助代码，不复制模组实现源码。测试可以引用被测 JAR 的类型；需要定制运行环境的项目可使用下面的 `workspace` 模式。接管的工程用自己的 wrapper 和依赖构建，宿主使用对应版本轨道的 wrapper 和坐标，两者的 Gradle、Loom 与映射可以不同。

宿主默认只装载被测 JAR 和加载器 API。模组运行时需要的其他模组列在 `hostMods` 中（[ADR-0021](../adr/0021-adopted-projects-dependencies-and-modules.md)），与被测 JAR 一起放进宿主的 `run/mods`，测试也可以引用它们的类型：

```json
"hostMods": [
  { "maven": "me.shedaniel.cloth:cloth-config-fabric:15.0.140", "repository": "https://maven.shedaniel.me/" },
  { "path": "libs/helper-mod.jar" }
]
```

- `maven` 与 `repository` 按构建脚本中的依赖和仓库填写，只接受不带凭据的 `https` 地址。产品读取该版本的 Gradle 模块元数据（`.module`），按 Gradle 的规则选出运行时 JAR，并核对元数据给出的 SHA-256；没有 `.module` 时取 Maven 布局的主 JAR，坐标带分类器（`group:artifact:version:classifier`）时直接取该文件。下载经 Gradle 用户目录 `gradle.properties` 中的 HTTPS 代理（`systemProp.https.proxyHost`），保存在产品缓存中，之后不再联网。
- `path` 是工程内的 JAR，不能位于冻结构建不复制的目录（`build`、`run`、`.gradle` 等）。
- 不解析传递依赖：被列出的模组自己需要的模组也要列出。缺少时验收以 `GAMETEST_PROCESS_EXITED` 失败，加载器日志说明缺少哪个模组。
- 每项必须是该加载器的模组 JAR（含 `fabric.mod.json`，或 `neoforge.mods.toml`/`mods.toml`）。文件名与被测 JAR 或其他条目相同时返回 `GAMETEST_HOST_MOD_CONFLICT`，取不到文件时返回 `GAMETEST_HOST_MOD_UNAVAILABLE` 或 `GAMETEST_HOST_MOD_MISSING`。
- 验收记录的 `hostMods` 列出每个模组的来源、文件名和 SHA-256；运行结束后再次核对，任何一个被改动都会返回 `GAMETEST_ARTIFACT_CHANGED`。`workspace` 模式不接受 `hostMods`，依赖由工程自己的测试任务负责。

Fabric 测试入口由 `entrypoints` 注册。NeoForge 1.20.1/1.21.1 使用 GameTest 注解，26.x 使用事件注册；生成的模板已经包含相应入口和报告器。NeoForge 1.20.1 启动 GameTest 仍需要带有 EULA 接受记录的 `run_server` 授权；准备和编译模板不会接受 EULA。

已经自行配置 Gradle 测试任务的工程可以保留自己的宿主：

```json
{
  "schemaVersion": "1.0",
  "mode": "workspace",
  "task": "runGameTest",
  "reportPath": "build/test-results/gametest.xml",
  "minimumTests": 3
}
```

该模式在真实文件快照中运行指定任务，要求本次任务产生 JUnit/GameTest XML；它绑定源码快照，不宣称独立 JAR 验收。没有配置文件时兼容原有 `runGameTest` 任务，默认报告路径为 `run/gametest-results.xml`。原先只返回退出码、未产生测试报告的脚本现在会明确失败。

## 被测内容与报告

内部 `.mcreator/localHistory`、`.mcreator/workspaceBackups` 和 `.mcreator/userSettings` 不属于验收输入；历史服务的临时文件和用户设置更新不会干扰快照。根目录的 `*.mcreator` 工作区定义、真实源码以及 `.mcreator` 下其他自定义输入仍会进入指纹。真实输入在捕获期间消失或改变会返回 `WORKSPACE_SNAPSHOT_CHANGED`，需要从当前文件重试。

`run_server`、`run_datagen`、`run_gametest` 都复制当前磁盘上的源码、资源、入口、构建脚本、测试和 `.mcreator` 文件。快照排除根目录的 `build`、`out`、`run`、`runs`、`buildSrc/build`、日志、IDE 状态、`.kotlin`、`.copperbench` 和 `.env` / `.env.*`，以及 Git/Gradle/Node 缓存。用户原有运行世界不会随这些目录复制。路径中的符号链接和重定向会被拒绝；复制前后文件清单或内容变化会返回 `WORKSPACE_SNAPSHOT_CHANGED`，不会继续验证混合版本。

每次任务使用新的 `.copperbench/task-runs/<kind>/<taskId>/`，其中包含 `source-manifest.json`。GameTest 另写 `verification.json`，任务查询和 JSONL 事件也返回同一份结构化结果：

- `status`、`reasonCode`；运行中为 `pending`，完成后为 `passed` 或 `failed`。
- `discovered`、`executed`、`passed`、`failed`、`skipped` 及逐用例失败消息。
- `acceptanceExecuted` 和 `frameworkTests`：保留真实总数，同时区分用户验收用例与 Minecraft 的 `minecraft:always_pass` 内置自检；每个用例的 `scope` 标明归属。内置自检不能满足 `minimumTests`。
- `sourceSnapshot.sha256`、文件清单位置、工作区 ID 与 revision。
- `packaged_jar` 模式的 `artifactSha256`、被测 JAR 位置及运行环境。
- XML 的 `reportPath`、`reportSha256`、任务时间和进程退出码。
- `sourceCurrentAtCompletion`：完成时工作区 revision 和磁盘文件指纹是否仍与被测快照一致。

只有进程成功退出、报告是本次生成、实际执行的验收用例数量达到 `minimumTests` 且没有失败，任务才通过。缺少/过期/无效报告、零用例、仅跳过用例、失败用例和非零进程退出均不能通过。JAR 部署时和运行后都会核对内容哈希；测试期间工作区发生变化会返回 `GAMETEST_SOURCE_CHANGED`，需要重跑。数据生成预览也会因原生文件变化而失效，即使其 revision 未改变。XML 禁止外部实体和 DTD，并限制报告大小、嵌套深度与用例数。

可自动验证的服务端行为应写成断言。真实输入、客户端显示与完整存档重进可由具有桌面操作能力的 agent 按[客户端验收流程](./client-acceptance.md)留证；美术质量、声音听感和趣味性仍保留人工判断。一个加载检查通过不代表这些体验已验收。

## CLI 流式反馈

```powershell
.\copperbench.exe headless --workspace '<path.mcreator>' run-gametest `
  --task-authorization $taskGrant --stream true
```

标准输出按行返回 JSON：初始化状态、任务接受结果、含增量日志的 `task_update`、最终结果。默认不加 `--stream true` 时仍返回原有单个最终 JSON。MCP/SDK 继续使用 `get_task(taskId, afterLogSequence)`；不要反复从 0 请求整段日志，也不要把任务已接受当成验收完成。

`run-client` 和 `run-server` 持续观察实际运行任务，直到进程正常关闭、失败或取消；它们不套用有限构建／验收任务的 45 分钟等待上限。需要检查命令终态，不能用渲染就绪日志代替正常关闭证据。

## 无交互启动与 Windows 运行恢复

外部 agent 创建工作区时应传入 `--no-prompt true`。没有任务授权时，产品立即返回 `USER_APPROVAL_REQUIRED`、请求的目录/模组/生成器和所需 `create` 范围，供用户审查；不会进入等待不可见弹窗的状态。拿到用户签发的授权 ID 后，保留该参数重试即可。默认不传此参数的本机创建命令仍显示原有确认窗口。

创建命令目前在 Gradle 初始化完成后一次返回最终 JSON，没有构建任务那样的中间流式进度。请保留 stdout、stderr 和耗时，不要把短时间无输出直接判定为完成或失败。创建失败时先检查稳定 `code` 和可用的 `detail` 原因，再决定修复或重试；不要自行签发授权或绕过产品入口。

Windows 工作区 Gradle 启动前会用选定的 JDK 单独检查本地通信。如果 Unix-domain selector pipe 不可用、TCP 检查可用，产品只对该任务的子进程设置兼容选项，并记录 `GRADLE_IPC_TCP_FALLBACK`。两种方式均不可用时返回 `GRADLE_LOOPBACK_UNAVAILABLE`；该预检发生在用户构建任务之前，不会为了恢复连接而重复运行构建。它不修改系统环境变量，也不代表桌面 MCP 的安装回归已经完成。

桌面和创建命令的应用 JVM 也执行相应检查；使用 Gradle Tooling API 时，随包启动辅助 JAR 将已验证的兼容设置应用于守护进程启动前。这些处理仍只作用于产品进程，不修改全局配置。分发包中的 `lib/copperbench-local-ipc-agent.jar` 应与应用一起保留，agent 无需手动添加 Java 环境补丁。

GameTest 在 Windows 的隔离目录过深时，自动改用 Copperbench 用户缓存下的 `task-runs/<taskId>`。源码快照、被测 JAR 和验收报告保留在该目录，原工作区的 `.copperbench/task-runs/run_gametest/<taskId>/execution-location.json` 记录位置与源码指纹。任务日志记录 `GAMETEST_SHORT_PATH`；若缓存路径本身也过深则返回 `GAMETEST_PATH_TOO_LONG`。清理缓存会删除其中的验收文件，需要留档时应先复制报告与被测产物。

## 协商后的验收诊断

Native 和 MCP 的 `acceptance` 读取支持独立诊断版本协商。发送 `operation: "get"`、`supportedVersions: ["1"]`、`diagnosticVersions: ["1"]` 和 `payload: {"taskId": "..."}`，得到外层 `coverageDiagnostics`。未请求该版本的旧响应不添加此字段，strict v1.0 的 task/verification 对象保持原样；此诊断请求不能用于执行 run 或 export。

Python Native/MCP 客户端可调用 `get_acceptance_diagnostics(task_id)`，TypeScript 客户端可调用 `getAcceptanceDiagnostics(taskId)`。返回同一 Core 记录的机器状态与 `required`、`minimumTests`、`uniqueExecuted`、`shortfall`、`duplicates` 和 `missingCases`；不要解析英文 detail 决定业务分支。`required` 是固定清单的项数，`minimumTests` 是最低业务执行数；运行中或没有可用报告时，未知数量为 null。

状态区分 running、report_unavailable、business_failed、no_business、duplicate、required_cases_missing、insufficient、passed_current_input 和 passed_historical_input。原始身份及缺项参数在中英文下保持相同；界面只翻译说明文字，不发起新的生成、构建、验收或导出。

`inputScope` 明确标记 current_at_completion、current_at_export 或 historical_at_export。它描述已记录的时点，不替代下一次导出时的源码/JAR/XML复核。旧记录若未保存精确重复身份投影，报告无效时保留较宽的失败分类，不从被截断的展示名称或英文 detail 猜测身份。

## 已知运行限制

Windows 的一般长路径支持仍有限制。GameTest 已提供上述短目录回退；原工作区构建、Server 和 Datagen 的深路径仍需要选用较短的工作区目录。该修复不构成 Windows 任意长路径支持的承诺。
