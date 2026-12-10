# ADR-0012：内置并负责维护 Fabric 生成器

- 状态：已接受（2026-12-09 补充：26.3 轨道改用 Goldorion 生成器，见文末）
- 日期：2026-08-16

Fabric 是主加载器，因此产品不能要求创作者另行安装社区生成器。项目将在保留作者署名、许可文本和修改记录的前提下，将 [MCreator Fabric Generator](https://github.com/Goldorion/Fabric-Generator-MCreator) 的选定版本作为第一方内置生成器维护，并为四条版本轨道建立自己的构建与回归责任。

目标分支仓库中的 `LICENSE` 与 README 声明 GPL-3.0，和本产品许可兼容；MCreator 插件页同时显示 LGPLv3，存在发布元数据不一致。首次导入必须固定具体提交、保存许可证据并检查文件级声明，不能从滚动分支无审查复制代码。

内置不表示抹去项目来源，也不表示原作者为本产品背书。后续应尽量向原项目贡献可独立采用的修复，但产品发布不能依赖其维护节奏。

## 2026-12-09：26.3 轨道

项目所有者 2026-12-09 批准，记录与 MCreator 2026.3 同步的第 3 阶段：

- 26.3 成为正式支持轨道。NeoForge 采用上游 MCreator `2026.3.49611` 的 `generator-26.3.x`，原样同步；Fabric 内置 Goldorion 生成器 `26.3-2026.3-2.10.3`（提交 `f9667b6e44c4126d1f3c278f41facef15a100710`），作为 `generator-fabric-26.3`。导入时，除展开占位符的 `plugin.json` 外，所有文件与上游逐字节一致。标签、提交与文件哈希固定在 `compliance/baseline.lock.json` 的 `fabricGenerator263`，导入记录在 `evidence/maintenance/2026-12-08/fabric-26.3-import/`。
- Copperbench 自己的 26.3 原生预览插件退役，被上述生成器取代。旧的预览工作区在打开时迁移，迁移只移动、不删除文件（`docs/user/preview-26.3-migration.md`）。
- 依赖锁定（选项 A）：采用的 26.3 工作区模板按上游原样提供，与 26.2 轨道相同，没有 `gradle.lockfile`、依赖校验元数据或 `dependencyLocking`。因此 Fabric 26.3 模板跟随 Goldorion 的 Loom `1.18-SNAPSHOT`，新的快照可能在 Copperbench 未改动时改变甚至破坏工作区构建。现在不固定版本；真的出问题时，再在该模板 `build.gradle` 的 plugins 块里固定到正式版本。GameTest 验收宿主仍使用固定坐标。
- 本地修复：Goldorion 2.10.3 的若干模板引用了生成器不提供的数据键，或在原版启动阶段就注册了模组实体。这些问题让 Fabric 26.3 的特性、矿石与植物生成和 HUD 覆盖层从未注册，地牢生物也被提前注册。修复逐项记录在 `CHANGES-FROM-UPSTREAM.md` 和导入记录的 `local-changes.json`，属于应向原项目贡献的独立修复。
