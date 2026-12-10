# Copperbench 0.2.0 — Windows（草稿）

> 草稿：版本号定为 0.2.0。版本号在本分支合并后的发布准备 PR 中提升，届时把本文件改名为 `v0.2.0.md`，删除本提示，并按实际验收结果补全“验证范围”。

0.2.0 把上游基线从 MCreator 2026.2.33518 升级到 **MCreator 2026.3.49611**，并把 Minecraft 26.3 从预览轨改为正式支持的最新稳定轨。

**Minecraft 26.3 正式支持（Fabric 与 NeoForge）**

- 「新建工作区」提供 `fabric-26.3` 和 `neoforge-26.3`，元素类型和字段与其他正式轨道相同，不再需要开启预览。
- NeoForge 26.3 使用 MCreator 2026.3 自带的生成器（NeoForge 26.3.0.99，ModDevGradle 2.0.148，Gradle 9.8.2）。
- Fabric 26.3 使用随产品内置的 Goldorion Fabric 生成器 `26.3-2026.3-2.10.3`（Fabric Loader 0.19.5，Fabric API 0.162.0+26.3，Gradle 9.7.1）。Copperbench 修正了它的三处模板问题：
  - 地物没有注册：带自定义地物（Feature 元素）的模组在加载世界时失败，矿石和植物也不会在世界中生成；
  - HUD（Overlay）没有注册，游戏中不显示；
  - 生物出现在地牢刷怪笼的代码在模组初始化之前运行，导致服务器日志报告这些生物“没有属性”。
- Fabric 26.3 的工作区模板使用 Fabric Loom `1.18-SNAPSHOT`（与上游一致）。Loom 快照更新可能在 Copperbench 不变的情况下改变或破坏构建；如果出现这种情况，请反馈。
- NeoForge 26.3 工作区下载游戏资源时需要 Java 21 工具链，Copperbench 把随包的 JDK 21 提供给 Gradle，不需要再从网络下载 JDK。

**26.3 预览轨退役**

- 早期版本用 26.3 预览轨创建的工作区，第一次打开时会自动迁移到新的生成器。预览专用的依赖锁和依赖校验文件（`gradle.lockfile`、`gradle/verification-metadata.xml` 等）**不会删除**，而是移到 `.copperbench/migrations/preview-26.3/`，被替换的构建文件也在那里保留一份副本，并写出迁移报告 `report.json`。元素、代码元素和其他文件保持不变。详见 [26.3 预览工作区迁移](../user/preview-26.3-migration.md)。
- 通过预览协议对 26.3 发出的 SDK、MCP 或 Agent 请求会被拒绝（`PREVIEW_TARGET_UNKNOWN`）；请改用普通命令。

**26.1.2 不再用于新建工作区**

- 「新建工作区」和 `list_new_workspace_generators` 不再提供 Fabric / NeoForge 26.1.2。已有的 26.1.2 工作区仍可打开和构建，但不再验证；请在 26.2 或 26.3 新建工作区后迁移内容。`datapack-26.1.x` 数据包工作区不受影响。

**上游同步**

- 帮助页中的上游基线和「帮助与关于」窗口的「上游源码」链接改为 MCreator 2026.3.49611。
- 采纳上游的安全修复：单实例通道只接受字符串参数，拒绝其他类型的反序列化；XML 解析不再加载外部 DTD 和外部实体。上游同版本的 ZIP 解压修复没有移植，因为 Copperbench 已有的解压检查会拒绝目标目录以外的条目。
- 上游 2026.3 新增的 MCP 服务器保持关闭；Copperbench 的 MCP 仍只通过带权限检查的桌面 MCP 运行时提供。Java 插件仍默认禁用。
- Overlay 的网格字段随上游改名（`spacingX`、`spacingY`、`offsetX`、`offsetY`），偏移量从网格原点算起。
- 多部件方块状态（multipart）只在支持它的生成器中可选；不支持的生成器会给出明确提示，而不是生成错误代码。
- 新建的 NeoForge 1.21.1 工作区随上游改用 NeoForge 21.1.265（ModDevGradle 2.0.148），原为 21.1.232。

**SDK、MCP 与 headless**

- 在 Minecraft 1.21.5 及以上的轨道（26.2、26.3）通过 SDK、MCP 或 headless 新建带刷怪蛋的生物时，保存曾失败并回滚（`WORKSPACE_PERSISTENCE_FAILED`），现在可以正常创建。桌面不受影响。
- 通过 SDK、MCP 或 headless 新建食物（或把已有物品改为食物）而没有指定使用时长时，使用时长曾为 0，食物会被瞬间吃掉；现在和桌面物品编辑器一样默认为 32 tick。显式指定的值（包括 0）保持不变；之前已经创建的食物不会被改写，需要时请手动修改使用时长。

**English:** This release moves the upstream base from MCreator 2026.2.33518 to MCreator 2026.3.49611 and makes Minecraft 26.3 a supported track for Fabric and NeoForge. NeoForge 26.3 uses MCreator 2026.3's own generator; Fabric 26.3 uses the bundled Goldorion Fabric generator 26.3-2026.3-2.10.3, with Copperbench fixes for custom features, ores and plants, HUD overlays and dungeon mobs. Workspaces created with the earlier 26.3 preview migrate on first open; their lock and verification files are moved into `.copperbench/migrations/preview-26.3/` and reported, not deleted. Minecraft 26.1.2 is no longer offered for new workspaces; existing 26.1.2 workspaces still open and build but are no longer verified. New NeoForge 1.21.1 workspaces use NeoForge 21.1.265 (was 21.1.232), following upstream. Upstream security fixes for the single-instance channel and external XML DTDs are included, upstream's new MCP server stays off, creating a mob with a spawn egg through the SDK, MCP or headless commands on 26.2 and 26.3 no longer fails, and food created through them without a use duration gets the item editor's 32 ticks instead of being eaten instantly.

Windows 11 x64 提供图形安装 EXE、便携 ZIP、MSIX 和应用内更新组件。使用同一 Release 的 `SHA256SUMS.txt` 校验下载。Windows 包未进行 Authenticode 签名，SmartScreen 可能显示提示。签名源码标签为 `v0.2.0`；准确提交、文件摘要和构建来源见 `RELEASE-METADATA.json` 及 GitHub provenance。

**兼容性：** 用本版本打开并保存过的工作区，不保证还能在 0.1.x 中正确打开（例如 Overlay 网格字段已改名，26.3 工作区在 0.1.x 中对应的是预览插件）。升级前请备份重要工作区。

**验证范围（发布前补全 Windows 发布流程结果）：** 本地用源码 `35336819c` 打包的 Windows 候选（版本号尚未提升）做了以下检查，安装在独立目录和独立的 Copperbench 用户目录中：

- 安装后的桌面程序可以启动和正常退出；headless 的新建工作区列表包含 `fabric-26.3` 和 `neoforge-26.3`，不含 26.1.2。
- 桌面「新建工作区」的生成器选择窗口（铅笔按钮）在这个候选上仍列出 26.1.2，修正后用只替换了 `lib/copperbench.jar` 的候选副本复查：Fabric 和 NeoForge 只列出 1.20.1、1.21.1、26.2 和 26.3，已有的 26.1.2 工作区仍能打开并显示其生成器。
- 从安装目录以外的工作目录新建 `neoforge-26.3` 工作区：随包的 JDK 21 和 JDK 25 交给 Gradle 工具链，没有下载 JDK。没有在断网环境下测试。
- 两个 26.3 预览工作区样例（Fabric、NeoForge）的迁移：打开前诊断为 `PREVIEW_26_3_RETIREMENT_PENDING`；打开后锁文件移到备份目录，`report.json` 完整，没有不支持的项目；再次打开为 `PREVIEW_26_3_RETIRED`。
- Fabric 26.3 和 NeoForge 26.3 的游戏内验收：客户端通过 Copperbench 的生命周期启动，在独立测试世界中检查了以下内容，均通过：
  - 自定义生物的属性；
  - 地牢刷怪笼中的模组生物；
  - HUD；
  - 矿石和植物生成；
  - 方块和物品；
  - 保存后重新打开同一世界；
  - 正常退出游戏，以及生命周期任务的最终状态。

  地牢用原版地物在准备好的位置放置，没有在自然地形中寻找。

Windows 发布流程、MSIX 安装和 Linux 候选尚未运行。详见[本地候选验收记录](../testing/integration-2026.3-local-acceptance.md)。

Linux 使用独立的 [发布说明草稿](draft-2026.3-sync-linux.md)，公开下载以[当前下载](current.md)为准。
