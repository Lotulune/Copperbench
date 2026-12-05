# Agent 接入快速开始

[English](getting-started.en.md) · [同一个步道方块](trail-block.md) · [SDK 兼容边界](../../sdk/compatibility.md)

先选入口：已有桌面工作区使用 `Workspace.connect(...)`；独立 Python 使用 `Workspace.open(...)` 并保持宿主活到任务结束，多个短脚本处理同一工作区时改用 `Workspace.attach(...)`，共用一个空闲后自动退出的后台宿主（见 [SDK 说明](../../sdk/python/README.md#多个脚本共用一个-core)）；通用 MCP 客户端打开工作区后，使用桌面「工具 → AI 与 MCP」的用户配对及非秘密连接元数据。该路径不依赖旧版本启动窗口中的「连接外部 Agent」帮助入口；帮助文本不会签发 token。

不是由 Copperbench 创建的 Fabric 或 NeoForge Gradle 工程（模组是根工程或其中一个模块，[范围与限制](../adr/0020-adopt-existing-gradle-projects.md)、[多模块](../adr/0021-adopted-projects-dependencies-and-modules.md)）用工程文件夹代替 `.mcreator` 路径：`Workspace.attach(工程文件夹)`、`Workspace.open(工程文件夹)` 或 `headless --workspace <文件夹>`。这类工程的每个文件都是手写文件，没有生成器、结构化元素和用户代码块；`workspaceKind` 为 `gradle_project`，测试写在开工摘要给出的 `gameTestSources`（模组是某个模块时在该模块下），在独立宿主中按 Mojang 映射编译；模组运行时需要的其他模组列在 `copperbench-tests.json` 的 `hostMods` 中（[验收说明](task-authorization-and-acceptance.md)）。桌面可从启动页的「打开文件夹」打开这类工程，MCP 与内置对话随窗口启动。

三个[最小可执行示例](../../sdk/agent-workflows.md)说明当前客户端的入口、前提和退出方式。各平台发布版本与包级验证见[当前下载](../releases/current.md)，实际接口以所连宿主的能力发现为准。编码前核对 MCP `2025-11-25`、Native transport `1`、Core 握手／普通操作 `1.0`；编辑器查询另选 `1.1`，不能从成功的 `1.0` 握手推断支持。原有权限和计划边界继续适用。

只读发现先核对 ready operations／MCP `tools/list`，再取 `get_workspace_environment` 的生成器、工具链、应用身份与 `data.fieldContracts`。当前主线提供 `get_mod_element_field_contract` 和 `get_field_reference_options`；Native `discover_field_contract(...)` 区分 available／not_exposed／unsupported，不创建探针元素。block、procedure、function、code 等在环境里有专用合同的类型返回 not_exposed，原因码为 `FIELD_CONTRACT_DEDICATED`，`dedicatedContract` 就是环境 `fieldContracts` 里同名的合同；这些类型可以创建。Native 旧环境提取的缺类型诊断为 `NATIVE_FIELD_CONTRACT_UNAVAILABLE`，MCP／TypeScript 的旧环境便捷方法使用 `FIELD_CONTRACT_NOT_EXPOSED`；两者均保留 Core 诊断与格式错误。修改前重读适用 revision／hash，分页遍历到 `nextCursor=null`。从 [W1/W2/W3](../../sdk/agent-workflows.md)进入失败修复、原任务恢复与精确导出。

已有主线还提供 `get_workspace_doctor`／`workspace.doctor()`、`preview_generation`、显式 26.3 预览和[版本复制协商](version-copy-upgrade.md)。doctor 与生成预检不下载依赖、不启动构建，也不授予写权限。`get_mod_element_editor`／MCP `read_mod_element` 的现代 SDK 默认选 [editor schema 1.1](editor-schema.md)，需要旧响应时显式选 `1.0`；普通操作继续使用 `1.0`。

本文面向本机 AI 客户端和自动化集成开发者。Copperbench MCP 当前为开发预览协议，版本、Schema 和工具字段仍可能在预览版间变化。

对实际暴露[任务授权与自动验收](./task-authorization-and-acceptance.md)合同的宿主，本机用户可批准目录、操作和期限，Agent 携带该授权使用文件快照、GameTest 宿主和报告。先核对实际工具／环境能力，不将“源码可用”或当前下载版本号当作全部接口已暴露的证明。

## 默认路线：直接写代码，用 Copperbench 验证

默认直接编写工作区内的 Java、JSON 与资源，再用产品构建和验证。结构化元素、Procedure 和模板是可选捷径，适合时再用；写代码之前不需要先读字段契约。

- `list_workspace_files` 或 `read_workspace_file` 结果中 `ownership` 为 `generated` 的文件归生成器所有，不要修改；唯一例外是生成的 Java 文件里的用户代码块。`read_workspace_file` 用 `userCodeBlocks` 列出这些块（例如主类的 `mod init`），重新生成时会保留块内内容。经 Core 替换时，块外每个字节都必须保持不变，否则会被拒绝。在主类的 `mod init` 块里加一行调用，就能在启动时运行自己的类。手写文件可以用自己的工具编辑，也可以经 Core 用 Native `write_file(path, text, expected_sha256=...)` 替换；不传哈希的 `write_file(path, text)` 新建文件，文件已存在时拒绝。经 Core 的写入会先建立恢复点。
- 纹理、声音和模型用 Native `import_asset(本机文件, 目标相对路径)` 导入：同一用户的宿主为该文件签发导入授权，再走原有的预览、恢复点和引用检查。不支持该授权的旧宿主返回 `NATIVE_OPERATION_UNAVAILABLE`。
- 先构建，再用 GameTest 证明行为：`prepare_game_tests()` 一次，在 `src/gametest/java` 下编写测试方法，然后 `run_game_tests()` 并等待原任务。构建出的 JAR 不等于玩法验收。

## 配对与丢失令牌后的恢复

在「工具 → AI 与 MCP」先显示一次令牌，再复制完整配置。单独的「复制 URL」只复制地址，不包含鉴权信息。令牌只交给本机受信任客户端，不写入聊天、仓库或日志。

当前源码新增「重新配对」入口，尚未因此发布新安装包。运行包含该入口的桌面版本时，如果显示令牌后离页且没有保存，可由用户确认重新配对；旧令牌及 MCP 连接会失效，权限档位不变，已启动的工作区任务不会被此操作取消。显示新令牌、更新客户端配置并重新连接后，继续查询原任务 ID，不要重新启动同一任务。配对失败可在对话框中重试；如果提示存储的权限配置无效，先关闭对话框并明确选择有效权限档位，服务恢复后再获取令牌。

没有该入口或宿主不支持时，重新打开工作区后再获取令牌。新旧版本都不能通过反复选择当前权限档位来恢复令牌。各平台包含哪些改动仍以[当前下载](../releases/current.md)为准。

## 安全边界

- 服务仅绑定 `127.0.0.1`，入口为 `/mcp`。
- 令牌按工作区隔离，不得提交到仓库或发送到远端日志。
- 权限档位为 Read Only、Workspace、Full Access。
- 写操作使用 `expectedRevision`；冲突必须重新读取，不能静默覆盖。
- 删除、外部发布、凭据导出和启用 Java 插件必须由用户确认。

完整规则见 [MCP 权限模型](../security/permission-model.md)。
需要让通用 Agent 实际完成“读取 → 修改 → 构建 → 冲突恢复”时，继续阅读
[外部 Agent 操作手册](./agent-playbook.md)。该手册同时给出 `create_mod_element`、Procedure IR、
Workspace Plan、增量任务日志和 `code` 使用边界的可复制示例。

## 推荐调用顺序

1. 初始化连接并读取服务能力。
2. 调用 `get_workspace` 获取工作区与当前 revision。
3. 使用 `list_mod_elements` 获取元素摘要。大型工作区使用 `cursor` / `limit` / `sort` / `filter` / `fields`，并持续使用响应里的 `nextCursor`，直到其为 `null`；旧 `page/pageSize` 仅保留一个预览周期兼容。
4. 对写操作先调用对应 preview 工具，检查诊断和引用影响。
5. 需要把多个内容写操作作为一个原子单元时，调用 `plan_workspace_changes`，再用 `preview_workspace_plan` 复核语义差异、权限和 revision；取得用户确认后调用 `apply_workspace_plan`。
6. 单项写操作仍以最新 `expectedRevision` 提交。
7. 运行校验或构建；长任务使用 `get_task` 查询状态和日志，并把最近收到的日志序号作为 `afterLogSequence` 传回以增量恢复。
8. 修订冲突时重新读取并重新生成计划，不要自动重试覆盖。

需要还原恢复点时，先调用 `preview_recovery_restore`。它比较当前工作树和目标恢复点，返回还原真正会涉及的文件；`restore_recovery_point` 接受用户签发的 `restore` 任务授权，或本机 UI 的明确批准，MCP 客户端不能自行声明桌面用户已经批准。

## 从空目录开始原生开发

Stage 14B 提供不依赖已有 `.mcreator` 文件的产品级 bootstrap 入口。外部 agent 先发现生成器，再使用用户签发的[任务授权](./task-authorization-and-acceptance.md)创建工作区。传入 `--no-prompt true` 后，缺少授权会立即返回可审查的 `USER_APPROVAL_REQUIRED`，便于自动化客户端处理；本机交互创建仍可省略该参数显示确认窗口。Agent 没有可自行批准的 `--approve` 参数：

```powershell
.\copperbench.exe bootstrap list-generators
.\copperbench.exe bootstrap create-workspace `
  --generator-id fabric-1.21.1 `
  --mod-name "Survey Pulse" `
  --mod-id survey_pulse `
  --workspace-folder "$env:USERPROFILE\MCreatorWorkspaces\survey_pulse" `
  --task-authorization '<user-issued authorization ID>' --no-prompt true
```

数据包工作区可以加 `--import-archive <数据包.zip>` 从已有数据包开始，见[数据包工作区](../user/data-packs.md#agent-与命令行)。创建成功的 JSON 会返回新的 `.mcreator` 路径。随后使用正常 headless 或 Desktop MCP 入口读取真实工程环境；headless 形式为：

```powershell
.\copperbench.exe headless --workspace <path.mcreator> environment
```

`environment` / MCP `get_workspace_environment` 会返回当前 generator、Minecraft/Loader、Gradle、JDK、源码/资源根目录以及原生优先工作流提示。Windows 产品本身运行在随包 JBR 25 上；需要 Java 21 的 Minecraft/Gradle 轨道使用安装包内独立的 `jdk21` sidecar。外部 Agent 不应把应用 JVM 当成工作区 Java 版本。

编码前还应检查实际生成的 `build.gradle` 中的映射声明。目前 `environment` 未单独返回映射方案；本阶段 Fabric 1.21.1 工程使用 `loom.officialMojangMappings()`，不能仅凭 Fabric 加载器推断为 Yarn 符号。依赖文档应与工程声明的映射和版本对应。

之后可以直接用 IDE 或普通文件工具编辑工作区内 Java、资源和测试文件，再通过 `headless ... build`、Desktop MCP `build_workspace` / `get_task` 或原生 Gradle Wrapper 获取真实编译诊断。故意或意外产生的编译错误应按诊断定位、直接修复文件并重新构建；不需要把整段 Java 重新包装成结构化 JSON。外部文件修改仍受源码指纹、revision、归属冲突和 recovery point 保护，Copperbench 也不会仅因文件已经写入就把它报告成已编译或行为已验证。

这个 bootstrap 入口用于创建 Copperbench 工作区；任意第三方 Fabric/NeoForge 工程的完整导入仍不是 Stage 14B 的隐含承诺。原生 `gradlew` 继续可直接使用，Copperbench 提供的是上下文、诊断、审阅、引用和恢复层，而不是替代通用 Agent 或 IDE。


JCEF 客户端会接收任务的 `task_progressed`、`task_log_appended`、
`task_completed` 和失败诊断事件；页面重载时会重放 Core 保留的任务事件，
如果发现序列缺口则自动刷新工作区和任务投影。MCP/Headless 客户端继续使用
`get_task` 轮询作为兼容路径，直到任务事件订阅协议单独冻结。

无界工作区列表统一使用 `cursor` / `limit` / `sort` / `filter` / `fields` / `nextCursor`，单页最多 200 项。当前覆盖 `list_mod_elements`、`list_recovery_points`、`list_publish_batches`，以及指定 `registry` 后的 `list_workspace_registries`；空 payload 的桌面 UI 旧投影仍保留。Cursor 绑定数据集和查询条件，workspace revision 变化返回 `LIST_CURSOR_STALE`，数据集或查询条件变化返回 `LIST_CURSOR_INVALID`。大型工作区集成必须遍历到 `nextCursor=null`。

`plan_workspace_changes` 当前覆盖元素 create/update/delete、Procedure 更新，以及 registry create/update/delete/rename。计划记录统一 `baseRevision`、`idempotencyKey`、预分配对象 ID、语义差异、权限评估和目标状态摘要；`apply_workspace_plan` 成功时只推进一次 workspace revision，并只建立一个计划级恢复点。`planId` 是可审计的内容摘要，`planToken` 是当前 Copperbench 会话签发的 HMAC 认证令牌；客户端不得自行生成或修改两者。旧 revision 返回 `WORKSPACE_PLAN_STALE`；对已经达到同一目标状态、且持有当前会话有效 `planToken` 的同一计划重放不会再次推进 revision。Copperbench 重启后旧 `planToken` 会失效，应重新读取 workspace 并生成新计划。构建、运行、迁移、导入和外部发布等长任务/边界操作不进入这一批原子内容计划。

## 本地可复用模板

Stage 14D 的模板入口用于复用已经验证过的一组元素、Procedure 与资产，而不是替代原生文件编辑。模板默认只保存在当前用户的 `~/.copperbench/templates`，不上传云端，也没有远程模板商店。

推荐 MCP 流程：

1. 在源工作区调用 `create_local_template`，传入 `templateName`、需要打包的 `elementIds`、可选的工作区相对 `assetPaths`、`description` 与最新 `expectedRevision`。导出是本地模板操作，不推进 workspace revision。
2. `create_local_template` 只接受自包含的结构化依赖集合：选中的元素/Procedure 如果引用模板外元素或 Registry、存在悬空引用、异常 ownership，或资产路径越界/经过符号链接，创建会失败。资产内容与 SHA-256 会嵌入模板文件。
3. 在目标工作区调用 `list_local_templates`，再用 `preview_local_template_instantiation` 提交 `templateName`、目标 `expectedRevision` 和新的 `idempotencyKey`。目标 generator 必须与模板一致；实例化会为模板内元素分配新的稳定 ID，并重写模板内部 UUID 引用。
4. preview 返回的是标准 Workspace Plan。检查 `semanticDiff`、`changedPaths`、`review`、`permission`、`safety` 和 `templateAssets` 后，把**未经修改的** `plan` 交给现有 `apply_workspace_plan`。
5. 元素/Procedure 与资产在同一个 revision、同一个 recovery point 和同一个文件快照事务中提交。目标资产已经存在时 preview 返回 `WORKSPACE_PLAN_SOURCE_CONFLICT`；修改模板内容、Base64、路径、SHA、`planId` 或 `planToken` 会在写入前被完整性校验拒绝。

典型调用顺序为：

```text
create_local_template
list_local_templates
preview_local_template_instantiation
apply_workspace_plan
```


## 开发验证

仓库提供测试用 MCP 服务和一致性脚本：

```powershell
pwsh -NoProfile -File .\scripts\verify-mcp-conformance.ps1 `
  -OutputDirectory build\mcp-conformance-results
```

脚本要求 JDK 25、Node.js 和 npm。结果写入指定目录，CI 同样保存该报告。工具 Schema 的基线测试位于 `ui-core/tests/schema.test.mjs`。

FR-AI-02 已由 PR #14、合并后 main CI 和 `main@515c212c` 的 Nightly `32998281437` 正式关闭；`list_new_workspace_generators`、`list_installed_plugins` 等产品有界目录不进入这一分页门禁，`get_workspace_references` 属于图查询并由独立的 2,000/10,000 引用性能门禁约束。FR-AI-03 Workspace Plan、FR-AI-04 Task Events/reconnect 与 FR-AI-05 SDK/evals 已由固定提交 Windows Nightly `33098518016` 在明确 source `main@e8caf018` 上正式关闭：完整 Java/Javadoc/scale、Playwright、MCP conformance 与 8/8 generator golden 均通过，Windows-only `Stage10NativeJcefTaskReconnectTest` 在真实 JCEF/Chromium 中 1/1 执行通过；Workspace Plan 的支持边界复核继续把构建、运行、迁移、导入和外部发布留在原子内容计划之外。`sdk/typescript`、`sdk/python` 和 10 项 `sdk/evals` 已交付，专用真实 HTTP MCP live eval **10/10** 通过；Nightly 证明合并后的实现处于全绿产品基线，但不冒充再次执行 live-eval harness。MCP 继续以版本化 `get_task(afterLogSequence)` 作为恢复路径，不额外引入未冻结的自定义 push notification 方言。源码检出中的历史需求见 [下一阶段 PRD](https://github.com/Lotulune/Copperbench/blob/07924ba11a00a8bab9ac1b720bbc01867f27a506/PRD-NEXT.md)，当前实际能力仍按目录与环境元数据发现；客户端仍应把当前协议视为 `0.x` 预览。
