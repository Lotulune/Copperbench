# 第三方通知基线

## MCreator

- 来源：<https://github.com/MCreator/MCreator>
- 固定 tag：`2026.3.49611`（0.2.0 起；此前为 `2026.2.33518`）
- 固定提交：`b3bc648485848dca471679fd5d59fc1cabf9ce30`
- 基础许可：`GPL-3.0-only`。标准正文位于根目录 `LICENSE.txt`；上游 Section 7 额外许可、模板例外、商标与 mappings 通知位于 `LICENSE-ADDITIONAL-TERMS.md`。
- 归属：Copyright 2020 Pylo and contributors。

本产品是 MCreator 的独立衍生分支，不受 Pylo、MCreator、Mojang 或 Microsoft 官方认可。发行包不得包含 Pylo/MCreator 商标名称或 Logo，但应在“关于/许可证”中说明派生来源。

MCreator 固定源码包含 `license/` 下 34 份第三方许可/通知文件（2026.3.49611 比 2026.2.33518 多了 Jackson 和 JSON Schema Generator 两份）。首次源码导入和每次上游同步必须原样保留该目录，并由打包测试确认它进入发行物的许可证入口。

## MCreator Fabric Generator

- 来源：<https://github.com/Goldorion/Fabric-Generator-MCreator>
- 固定 tag：`26.1.2-2026.2-2.8`
- 固定提交：`abfe19329126b679a26baafe5cade5a75d455528`
- 作者/归属：Goldorion、NerdyPuzzle、Spectrall 及贡献者。
- 仓库许可证据：固定 tag 的 `LICENSE` 与 `src/main/resources/LICENSE` 均为同一 GPL-3.0 文本，SHA-256 为 `84771a42604a9b025460094c46fd64768e319b557b7dffdaf80a0137a9f2f243`。

### Fabric 26.3（2026-12-08 导入）

- 固定 tag：`26.3-2026.3-2.10.3`（2026-11-29 发布，非预发布）
- 固定提交：`f9667b6e44c4126d1f3c278f41facef15a100710`
- 内置为 `plugins/generator-fabric-26.3`，内容取自该提交的 `src/main/resources`，共 714 个文件。只有 `plugin.json` 按上游 `build.gradle` 的 `processResources` 规则展开占位符，其余文件与 Git 对象逐字节一致。逐文件哈希与内容树哈希保存在 `evidence/maintenance/2026-12-08/fabric-26.3-import/source-verification.json`。
- 许可证据：仓库根目录 `LICENSE` 与 `src/main/resources/LICENSE` 的正文相同，与 26.1.2 导入的 GPL-3.0 文本也相同，只有换行方式不同（根目录为 CRLF，资源目录为 LF）。在 Windows（`core.autocrlf=true`）检出后，两者的 SHA-256 均为 `84771a42604a9b025460094c46fd64768e319b557b7dffdaf80a0137a9f2f243`。
- 文件级声明：97 个模板带 GPL-3.0 许可证头，署名为 Pylo 与 Goldorion 及开源贡献者，导入时原样保留。`fabric-26.3/workspacebase/gradlew` 与 `gradlew.bat` 是 Gradle 的 Apache-2.0 包装脚本，许可见 `license/` 中的 Gradle 条目。没有发现 LGPL 或其他许可的文件级声明。

MCreator 插件页面曾显示 LGPLv3，与固定仓库文件不一致。产品只依据被导入提交中的实际许可证文件，保留冲突记录，不把插件页元数据当作再许可依据。

## Minecraft mappings

上游声明部分生成器使用 Microsoft 官方 mappings。完整且未修改的 mappings 不得随源码或安装包重新分发；构建/生成流程必须保留上游提示与适用的 Minecraft EULA 链接。

## 构建与运行时组件

固定 MCreator 源码的 `license/` 目录包含 Apache Commons、Log4j、Blockly、FlatLaf、FreeMarker、Gradle、Gson、Guava、JGit、JNA、OpenJDK、RSyntaxTextArea、SnakeYAML Engine 等依赖的许可或通知。此文件仅作为阶段 0 索引，不替代完整许可证正文，也不表示未来 JCEF/React 依赖已完成审计。

### Copperbench Web UI（2026-10-22）

`license/Copperbench UI Dependency Licenses.txt` 收录生产 UI 中 55 个 npm 包提供的完整许可/通知正文，包含 React、Lucide、react-markdown 及 Markdown 解析依赖。Blockly 继续使用原有 `license/Blockly License.txt`，上游通知保持不变。

范围依据实际生产 bundle 的模块清单；包版本由 `ui-shell/package-lock.json` 固定。各上游许可文件及汇总正文的 SHA-256 保存在 `evidence/maintenance/2026-10-22/ui-runtime-licenses.json`。Windows、Linux 和 macOS 的现有导出任务复制整个 `license/` 目录，许可正文随包提供；这项记录不扩大各平台的支持或验收声明。

## 内嵌模型预览（2026-10-23）

内嵌模型预览使用锁定版本 `three@0.186.1`。上游 MIT 许可及版权正文保存在 `license/Three.js License.txt`，随现有 `license/` 导出流程分发；未修改上游库。开发期的 `@types/three` 只提供类型检查，不进入运行时产物。

## 可选外部建模工具（2026-09-13）

- [Blockbench](https://github.com/JannisX11/blockbench)：GPLv3；官方说明允许插件/主题采用独立许可，原创输出归创作者所有。
- [Blockbench MCP 社区插件](https://github.com/jasonjgardner/blockbench-mcp-plugin)：独立社区项目，GPLv3；不是 Blockbench 官方 MCP。
- 当前 Copperbench 提供安装说明、进程/文件往返、建模任务与回导及可选本机 MCP 发现，不分发这两个项目的二进制或插件代码。社区插件 `1.7.0` 候选源码固定为 `b187b4b056f0efafcc573335400ecbb21ad26ecc` 供隔离验证使用，尚未宣称该版本已通过真实插件验收。
- 未来随产品分发任何上游产物前，需记录精确版本/提交、保留许可证及版权、标记修改，并提供对应源码及构建材料的有效获取方式。插件许可例外不能替代社区插件自身的 GPL 义务。
- 不暗示官方合作或背书。产品流程与验收范围记录在源码仓库的 [PRD-BLOCKBENCH.md](https://github.com/Lotulune/Copperbench/blob/07924ba11a00a8bab9ac1b720bbc01867f27a506/PRD-BLOCKBENCH.md)。

## 修改记录要求

- 任何修改后的上游文件必须在项目变更记录中注明修改日期与目的。
- 发行物必须同时提供本产品源码、构建脚本、依赖锁定信息和许可证入口。
- 不得删除第三方版权、作者列表、文件头或无担保声明。
