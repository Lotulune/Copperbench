# Copperbench <版本> — Windows（草稿）

> 草稿：版本号待定（建议见发布准备记录）。改版本号时把本文件改名为 `v<版本>.md`，删除本提示，并按实际验收结果补全“验证范围”。

<版本> 把上游基线从 MCreator 2026.2.33518 升级到 **MCreator 2026.3.49611**，并把 Minecraft 26.3 从预览轨改为正式支持的最新稳定轨。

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

- 关于页的上游基线和「上游源码」链接改为 MCreator 2026.3.49611。
- 采纳上游的安全修复：单实例通道只接受字符串参数，拒绝其他类型的反序列化；XML 解析不再加载外部 DTD 和外部实体。上游同版本的 ZIP 解压修复没有移植，因为 Copperbench 已有的解压检查会拒绝目标目录以外的条目。
- 上游 2026.3 新增的 MCP 服务器保持关闭；Copperbench 的 MCP 仍只通过带权限检查的桌面 MCP 运行时提供。Java 插件仍默认禁用。
- Overlay 的网格字段随上游改名（`spacingX`、`spacingY`、`offsetX`、`offsetY`），偏移量从网格原点算起。
- 多部件方块状态（multipart）只在支持它的生成器中可选；不支持的生成器会给出明确提示，而不是生成错误代码。

**SDK、MCP 与 headless**

- 在 Minecraft 1.21.5 及以上的轨道（26.2、26.3）通过 SDK、MCP 或 headless 新建带刷怪蛋的生物时，保存曾失败并回滚（`WORKSPACE_PERSISTENCE_FAILED`），现在可以正常创建。桌面不受影响。

**English:** This release moves the upstream base from MCreator 2026.2.33518 to MCreator 2026.3.49611 and makes Minecraft 26.3 a supported track for Fabric and NeoForge. NeoForge 26.3 uses MCreator 2026.3's own generator; Fabric 26.3 uses the bundled Goldorion Fabric generator 26.3-2026.3-2.10.3, with Copperbench fixes for custom features, ores and plants, HUD overlays and dungeon mobs. Workspaces created with the earlier 26.3 preview migrate on first open; their lock and verification files are moved into `.copperbench/migrations/preview-26.3/` and reported, not deleted. Minecraft 26.1.2 is no longer offered for new workspaces; existing 26.1.2 workspaces still open and build but are no longer verified. Upstream security fixes for the single-instance channel and external XML DTDs are included, upstream's new MCP server stays off, and creating a mob with a spawn egg through the SDK, MCP or headless commands on 26.2 and 26.3 no longer fails.

Windows 11 x64 提供图形安装 EXE、便携 ZIP、MSIX 和应用内更新组件。使用同一 Release 的 `SHA256SUMS.txt` 校验下载。Windows 包未进行 Authenticode 签名，SmartScreen 可能显示提示。签名源码标签为 `v<版本>`；准确提交、文件摘要和构建来源见 `RELEASE-METADATA.json` 及 GitHub provenance。

**兼容性：** 用本版本打开并保存过的工作区，不保证还能在 0.1.x 中正确打开（例如 Overlay 网格字段已改名，26.3 工作区在 0.1.x 中对应的是预览插件）。升级前请备份重要工作区。

**验证范围（待补全）：** <在这里写本地候选包的安装检查和 Fabric / NeoForge 26.3 游戏内验收的实际结果与限制，以及 Windows 发布流程的结果。>

Linux 使用独立的 [发布说明草稿](draft-2026.3-sync-linux.md)，公开下载以[当前下载](current.md)为准。
