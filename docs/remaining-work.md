# Copperbench remaining work

Published versions and package-specific verification are maintained in [current downloads](releases/current.md). See [current status](status.md) for source capabilities and preview boundaries.

## 下一阶段：方向调整

依据与取舍见 [ADR-0019](adr/0019-agent-harness-and-asset-workbench.md)（2026-12-02 采纳）。按顺序做，前一组没有结论时不展开后一组。

**先做：让默认路径符合新定位**

1. 改写内置对话的系统指令（`AgentWorkspaceContext.instructions()`）、[Agent 接入指南](ai/getting-started.md)和 [SDK 路线](../sdk/agent-workflows.md)：默认直接编写工作区内的 Java、JSON 与资源，结构化元素作为可选捷径。完成标准：重跑对照任务时，Copperbench 组不再因为先读契约和创建元素而多花成本。进展：内置指令、Agent 接入指南和 [Python SDK 说明](../sdk/python/README.md)已改为原生路线，并加入 `native_edit_brief()`、临时文件目录和 GameTest 生存玩家模板；2026-11-20、11-21 两轮对照中 Copperbench 组没有再读字段契约或创建元素，独立评分与裸 Agent 组相同，端到端耗时仍是裸 Agent 组的 1.4 到 2.5 倍，多出的部分主要是 GameTest 验收（每格一次运行，记录在本地 `output/`，不入库）。[SDK 路线](../sdk/agent-workflows.md)也已改为原生路线在前，结构化元素为可选捷径，W1 至 W3 保留为固定回归。
2. 已完成：修掉对照实验暴露的三处绕行：Fabric 构建以 `cmd.exe /c gradlew.bat` 启动，父进程环境带 `NoDefaultCurrentDirectoryInExePath=1` 时首次构建失败（`Fabric1211ProcessRunner`）；`update_workspace_file` 不能新建手写文件；独立宿主拿不到 `import_asset` 所需的授权。另需复核被试报告的两点：物品 `textureBase64` 被接受但不生效，方块元素生成的战利品表没有掉落。
3. 把对照任务做成可重跑的评测：同一 GameTest 宿主加载两组产物，断言注册 ID、配方产出、挖掘条件和物品行为。完成标准：每次运行给出逐项通过/失败，而不是只有“构建成功”。已完成：Emberkit T1/T2 的逐项评分器（`runAgentEvaluation`，见 [examples/agent-eval/emberkit](../examples/agent-eval/emberkit/README.md)）已合入，并在两轮对照中使用。
4. MCreator 2026.3 正式发布后评估同步成本（冲突范围、产品外壳受影响的服务、生成器差异），再决定是否执行。NeoForge 26.3 元素覆盖、26.3 数据包与资源包生成器都取决于这一步。

**其次：数据包**

5. 确认数据包工作区打开后只提供该生成器支持的元素类型，并在游戏内验证一次加载（测试存档或 `packloader` 客户端）。进展：游戏内加载已验证。`runDataPackLoadDelivery` 经 Core 写入函数、配方和标签并构建 `datapack-1.21.1`，再把 ZIP 原样放进 Fabric 1.21.1 GameTest 宿主的存档；数据包被启用、函数执行、配方与标签加载 4 项均通过。元素类型的提供范围已核对并修正：此前新建对话框列出全部 37 类，Core 也会接受生成器不支持的类型（保存后不生成任何文件）；现在只提供并接受生成器声明了模板的类型，`datapack-1.21.1` 为 10 类。第 5 项已完成。
6. 对 `src/main/data` 下的原始 JSON 做结构校验和引用检查，覆盖没有元素类型的内容；不为每个注册表新做编辑器。已完成：数据包工作区的校验、构建和导出先检查 JSON 能否解析、路径与目标版本目录名、`pack.mcmeta`、标签条目，以及本命名空间内对函数、标签、进度、战利品表、配方和数据驱动注册项的引用，问题以 `DATA_PACK_*` 诊断在 Gradle 之前报告；只报告 Minecraft 会跳过或加载失败的情况，其他命名空间的引用不解析。三个数据包生成器从元素生成的内容和已在游戏内加载过的手写样例都通过检查（地物与结构的默认值无法生成，未覆盖）。
7. 导入现有数据包 ZIP 为工作区；补中英文用户指南。26.2 与 26.3 的生成器随第 4 项取得。进展：导入与指南已完成。新建数据包工作区可以从已有 ZIP 开始（桌面选择器、`create_workspace` 的 `importArchivePath`、`bootstrap create-workspace --import-archive`），按声明的格式建议版本和 ID，复制 `data/` 与 `pack.png`，并报告未导入的条目、`pack.mcmeta` 中不保留的字段和内容检查结果；用户指南见[数据包工作区](user/data-packs.md)（[English](user/data-packs.en.md)）。26.2 与 26.3 的生成器仍取决于第 4 项。

**其次：资产**

8. 元素编辑器中的纹理与资源字段改用带缩略图的选择器（现为文本框加候选列表）。已完成：资源字段（含结构化列表中的条目）显示当前纹理的缩略图，并可展开按名称或路径搜索的缩略图网格；候选只含该字段纹理类型目录下的工作区纹理，写入 MCreator 的纹理名（`textures/<类型>/` 下的路径，不带 `.png`）。此前候选写入带 `.png` 的文件名，生成的模型与渲染代码会引用不存在的 `copper_lamp.png` 纹理。缩略图复用资产预览查询，按内容哈希缓存。
9. 资产删除与“清理候选”的执行动作，受恢复点保护并预览受影响的引用。已完成：`preview_asset_delete` 列出要删的文件、会失效的资产引用和工作区中按名称找到的使用；`delete_asset` 先建恢复点再删除，失败回滚，除非全部是已核实的清理候选，否则须确认受影响的引用；生成器产出的文件和 `pack.mcmeta` 不能删除。资产页提供单个文件删除和“清理全部候选”，MCP、Python 与 TypeScript SDK 同步提供。
10. 资产分类区分纹理用途（方块、物品、实体、界面等）并纳入数据侧文件（结构 `.nbt` 等）；补声音试听与声音事件注册。已完成：资产投影为纹理提供 `usage`，资产页可按用途筛选；结构模板（`.nbt`）作为「结构」资产；4 MiB 以内的声音可试听；声音事件成为第四个注册表（`sounds`），可在声音文件详情中注册，取消注册保留声音文件。

**再次：范围与流程**

11. 为“接管现有 Fabric/NeoForge Gradle 工程”写范围决定：哪些能力不依赖 `.mcreator`，元数据放在哪里。进展：[ADR-0020](adr/0020-adopt-existing-gradle-projects.md) 按源码列出不依赖 `.mcreator` 的能力，第一阶段只接管单模块 Fabric/NeoForge 工程、元数据放在 `.copperbench/workspace.json`、不改写构建脚本；四个选择已于 2026-11-24 按建议确认（`.gitignore` 询问、默认用产品 Gradle 用户目录、先支持单模块、打开入口接受文件夹），全文随 #184 采纳。四步实现已完成：识别工程，经 Core 打开，浏览与编辑源码、资产和本地历史；构建、运行、GameTest 验收与已验证导出；`headless … api`、`serve`、`doctor`，Python SDK、MCP 与内置对话的原生路线；桌面「打开文件夹」、只保留适用视图的工作台、`.gitignore` 询问和 Gradle 用户目录选择。对照实验裸组的 Fabric 1.21.1 工程已原样完成构建与验收，构建脚本未改动。2026-11-27 的 Agent 对比中，接管路线与 `.mcreator` 路线评分相同（13/13）、验证深度相同，上下文少 18%、工具调用约为三分之一、时长约为 55%（每格一次运行，见 ADR-0020）。第二阶段按 [ADR-0021](adr/0021-adopted-projects-dependencies-and-modules.md) 实施（2026-11-29 确认）：验收宿主带上 `copperbench-tests.json` 中显式列出的模组依赖，支持只有一个加载器模块的多模块工程；多加载器工程暂不做。进展：`hostMods` 已实现，一个依赖 Cloth Config 的 Fabric 1.21.1 工程原样构建并通过验收；模组是某个模块的多模块工程已支持，一个带辅助库模块的工程原样构建、验收并导出。2026-11-29 的 Agent 对比中，带 Cloth Config 依赖的同一任务上，接管路线与裸 Gradle 的独立评分同为满分，上下文几乎相同，工具调用 7 次对 18 次，并多做了 5 个带依赖的运行时 GameTest（每格一次运行，见 ADR-0021）。资产工具也已识别模组模块的资源目录：资产页、`import_asset`、移动与删除、引用图、模型预览和 Blockbench 导入都把该模块的 `src/main/resources/assets` 与 `data` 下的结构模板当作资产根，其他模块与构建输出仍被拒绝（见 ADR-0021“已知限制”）。
12. 已完成：修订[发布流程](build/release-process.md)：不改变已发布产物的改动不走发布授权；入库证据限于发布绑定所需。[发布流程](build/release-process.md)已加入改动分级、按需发布和入库证据规则，[贡献指南](../CONTRIBUTING.md)同步；2026-12-02 随 ADR-0019 一起由项目所有者确认。

**停止投入**：扩充结构化元素类型和字段覆盖；以结构化元素覆盖率作为新版本轨道的发布条件。

## Current maintenance

- Maintain Minecraft, loader, generator and toolchain compatibility; keep user workflows, bilingual guides and regression coverage aligned with the supported versions.
- Independently check the semantics of the historical Fabric Commands remap warning. The [original integrity/runtime follow-up](https://github.com/Lotulune/Copperbench/blob/07924ba11a00a8bab9ac1b720bbc01867f27a506/docs/remaining-work.md#historical-integrityruntime-results-and-open-follow-up) retains the reproduced cases and their evidence.
- Revalidate affected source, installation or gameplay paths using the [change-specific checks](status.md#改动后补哪些验收). Existing records keep their source and package identities.

## Additional quality work

- Real JCEF accessibility verification in a known-good Windows accessibility environment.
- Authenticode signing.
- Broader Linux distributions, architectures and installed game-version coverage; macOS and other platform targets require their own implementation and acceptance evidence.

External-agent and unfamiliar-user studies were terminated by the user. They are not pending work or release gates; completed results retain their recorded limits.

Completed stage plans, audits and maintenance narratives are available in the [historical snapshot](https://github.com/Lotulune/Copperbench/blob/07924ba11a00a8bab9ac1b720bbc01867f27a506/docs/remaining-work.md). New follow-up belongs on this page only while it remains actionable.
