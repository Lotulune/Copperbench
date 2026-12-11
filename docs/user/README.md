# Copperbench 使用说明（稳定版）

本指南介绍工作区、创作与交付流程；各平台当前发布版本、下载链接、资产证明与验证范围统一见[当前下载](../releases/current.md)。不同平台和版本的入口可能不同，请结合实际安装版本操作。


默认简洁界面请从[简洁创作首作路线](simple-creation.md)开始（[English](simple-creation.en.md)），包括 CLI 安装检测、动画教程、失败恢复和对话整理。
当前源码新增的专业工作台对话、模型与权限选择、文件差异和独立验证见[专业版 Agent](professional-agent.md)。
0.2.0 把上游基线升级到 MCreator 2026.3.49611，Minecraft 26.3 成为 Fabric 和 NeoForge 正式支持的轨道；早期 26.3 预览工作区第一次打开时自动迁移（锁文件移到备份目录并写出报告，不删除）；26.1.2 不再用于新建工作区；新建的 NeoForge 1.21.1 工作区改用 21.1.265；另外采纳上游安全修复，并修正通过 SDK、MCP 新建带刷怪蛋的生物和食物使用时长、所属进程已结束的任务记录，以及 NeoForge 1.20.1 的数据目录。新用户可跟随简洁模式的对话首作路线；手动编辑教程使用顶部的专业工作台。聊天使用主机上已安装并配置的 CLI。旧安装包保留原功能与验收范围。

第一次使用请从[第一件作品：步道方块](./first-creation.md)开始。源码能力和支持边界见[当前状态](../status.md)。用早期版本的 26.3 预览轨创建的工作区，打开前请先读 [26.3 预览工作区迁移](./preview-26.3-migration.md)。

关键路线：[安装](getting-started.md) → [首作](first-creation.md) → [构建失败与导出](build-and-export.md)；完整英文路线从 [Quick start](getting-started.en.md) 开始。有首启引导时选择「开始创作」；没有该入口或已跳过时，可从「新建工作区」手动创建 Fabric 1.21.1 工程。

## 工作区

一个工作区同一时间只有一个活动生成器（Fabric 或 NeoForge 的某一个版本）。创建、打开、从官方 MCreator 迁入都走同一套 Java 服务。迁入会复制到新目录，并保留未知字段。

工作区文件扩展名仍是 `.mcreator`，以便兼容上游插件。Windows 偏好设置默认位于 `%USERPROFILE%\.copperbench`；Linux 使用 XDG 配置目录，默认为 `~/.config/copperbench`。旧设置迁移和显式目录覆盖见 [Linux 安装说明](./linux-installation.md)。工作区内的 `.copperbench` 是项目元数据。

### 打开已有的 Gradle 工程

0.1.21 起，启动页提供「打开文件夹」，也可以把文件夹拖进启动页。文件夹里只有一个 `.mcreator` 时按工作区打开；否则 Copperbench 按 Fabric 或 NeoForge Gradle 工程识别，并在单独的窗口中打开。模组可以是根工程，也可以是 `settings.gradle` 包含的某一个模块，其他模块作为它的辅助模块一起构建；总览页的「模组模块」显示识别出的模块。识别结果、不能构建的原因和支持范围见 [ADR-0020](../adr/0020-adopt-existing-gradle-projects.md) 与 [ADR-0021](../adr/0021-adopted-projects-dependencies-and-modules.md)。

- Copperbench 不生成也不改写这类工程的文件，构建使用工程自己的 Gradle Wrapper；自己的数据只写在工程的 `.copperbench/` 中。
- 可以浏览和编辑源码、管理资产、使用本地历史、构建、运行、GameTest 验收和导出，并通过 AI 与 MCP、Python 工作台让 Agent 工作。模组元素、Procedure、变量与数据、版本迁移和插件中心不可用，工作台固定为专业模式。
- 工程在 Git 仓库中时，总览页会询问是否把 `.copperbench/` 加入工程的 `.gitignore`。不回答或选择「不改动」都不会修改工程文件；选择加入时会先建恢复点。
- 构建默认使用产品的 Gradle 用户目录，以复用缓存和镜像设置；总览页可以改为工程环境默认的目录（`GRADLE_USER_HOME`，否则用户目录下的 `.gradle`），从下一个任务起生效。
- 最近列表会记住打开过的工程文件夹；从列表移除不会删除文件夹。

## 版本轨道

| 轨道 | 状态 |
| --- | --- |
| 最新 26.3 | Fabric / NeoForge 正式支持（新建工作区构建 + GameTest 验收 + runClient）。NeoForge 使用 MCreator 2026.3 的生成器，Fabric 使用 Goldorion Fabric 26.3 生成器 |
| 支持 26.2 | Fabric / NeoForge 正式支持（编译 + runClient）。Fabric 走未混淆 Loom |
| 已退役 26.1 | 不再用于新建工作区。已有 `26.1.2` 工作区仍可打开和构建，但不再验证；请在 26.2 或 26.3 新建工作区后迁移内容 |
| 维护 1.21.1 | 正式支持，有黄金构建 / runClient |
| 维护 1.20.1 | Fabric / NeoForge 正式支持（编译 + runClient）。NeoForge 钉选 `1.20.1-47.1.106` |

「新建工作区」列出已安装的生成器插件。Fabric 与 NeoForge 均有 26.3、26.2、1.21.1、1.20.1，并提供独立的 `resourcepack-26.3.x` 与 `resourcepack-1.21.1` 资源包生成器。选择生成器、填写模组名 / ID / 包名 / 文件夹，校验通过并确认后创建，随后在新窗口打开；选择资源包时不需要 Java 包名。0.1.21 起，同一流程中还提供[独立数据包](#数据包)生成器。MCP 与 headless 也可列出生成器并提交创建命令，但必须显式提供用户批准事实。旧版 Swing 对话框仍保留可回退。

八条生成器轨道有黄金生成与编译证据；这些证据不代表所有元素、字段组合及玩法均已验证。0.1.2 Linux 安装包的客户端复演覆盖 Fabric / NeoForge 1.21.1，具体环境和场景见[安装验收](../testing/maintenance-012-linux-installed-2026-09-28.md)。物理屏幕阅读器认证、最终干净 Windows RC 复演、外部测试者认证，以及 Linux 冷缓存／默认网络认证不在当前发布宣称内。外部 Agent 与陌生用户研究已按用户要求终止；内部回归不替代陌生用户可用性验证。

资源包工作区可导出 ZIP；`prepare_resource_pack_client` 只准备测试客户端文件，不自动启动 Minecraft。维护事项见[剩余完善清单](../remaining-work.md)。各平台版本的变更与验证范围从[当前下载](../releases/current.md)进入；0.2.0 的记录见 [Windows 说明](../releases/v0.2.0.md)和 [Linux 说明](../releases/v0.2.0-linux.md)。

## 模组元素

当前源码中的元素编辑面板和简洁创作页提供静态立体预览，可旋转、平移和缩放，并反映尚未保存的外观字段。资产页也可查看支持的模型几何；修改模型时使用 [Blockbench](blockbench-setup.md)。Java 实体模型显示可解析的默认姿态，游戏内动画、光照和自定义渲染仍以实际客户端为准。

应用内脚本编辑、持久控制台与当前工程 Python 对象接口见 [Python 工作台](./python-workbench.md)。

新 UI / MCP / headless 现在共用 Stage 11/12 的 37 种第一方 Java Mod Element schema：除方块、物品、配方、Procedure、Function、Loot Table、Advancement 外，还包括装备/战斗、实体、世界生成、GUI/Overlay、村民、粒子、药水、命令、规则等类型。`livingentity`、`biome`、`dimension`、`gui` 以及 Stage 12B/12C 的相关复杂类型会按用途分组显示字段，并对数字范围、枚举、资源引用、元素引用和 Procedure 引用提供对应控件；结构化列表（例如 Villager Trade 的交易条目）可直接逐行增删和编辑，不需要手写原始 JSON。

保存复杂元素时，未在当前编辑器中展示的字段和未知插件字段不会被静默删除；保存后重新打开工作区仍会保留。字段校验失败时，诊断会关联到具体元素和字段，支持直接定位到对应编辑控件。Procedure 继续使用内置 Blockly 工作台；未知上游 Blockly 节点只读显示并在往返保存时保留。Bedrock Add-on 类型仍不属于当前第一方 Java Mod Element 范围。

变量、标签和语言位于「变量与数据」视图，支持创建、编辑、引用计数以及重命名影响预览。语言工具支持 CSV/JSON 导入导出，以及 merge/keep/replace 冲突处理和缺失/重复键统计。

顶部运行入口提供客户端、专用服务端、datagen 和已有 GameTest。datagen 完成后只生成隔离暂存结果；必须先查看文件差异并明确确认，才会发布到工作区。历史 dedicated-server readiness 的八轨通过记录只覆盖对应工程与环境。GameTest 验收和已验证产物导出只证明报告所列测试及绑定的 JAR，不隐含客户端玩法通过；各轨能力以当前生成器与任务诊断为准。

## 源码、关系图与资产

- **源码**：浏览文件树、搜索并编辑手写文本文件，打开多个编辑标签页。切换页面保留草稿；保存时检查文件哈希与 Workspace Revision。生成器管理的文件只读。
- **关系图**：按模组元素类型和资产类型浏览工作区，搜索定位、展开分组、平移、缩放或移动节点。点击元素进入原编辑器，点击资产打开检查器；移动节点只调整显示位置。
- **资产与模型**：按类型筛选、搜索文件，查看引用和预览。支持的图片可平面查看或以纹理挤出方式观察；支持的模型 JSON 展示解析出的纹理与内容，其他格式可交给外部工具。
  文件操作菜单中的「删除文件」和「检查与筛选」里的「清理全部候选」会先预览：列出要删的文件、仍引用它们的模型等文件，以及元素中可能用到的名称。只有已核实的清理候选可以直接删除，其他情况要勾选确认。删除前会创建恢复点，可在「本地历史」中还原；生成器产出的文件和 `pack.mcmeta` 不能删除。
  纹理按用途（方块、物品、实体、界面等，取自 `textures/` 下的文件夹）再细分筛选；`src/main/resources/data` 与数据包 `src/main/data` 下的结构模板（`.nbt`）列为「结构」，可导入、移动和删除；4 MiB 以内的 `.ogg`、`.wav` 可在预览中试听。
  `sounds/` 下的 `.ogg` 详情中列出播放它的声音事件；还没有注册的文件可以直接填写事件名和声音类别注册。元素和代码只能播放已注册的声音事件。取消注册不会删除声音文件。
- **元素纹理字段**：旁边显示当前纹理的缩略图，「选择…」打开可搜索的缩略图网格，只列出该字段纹理类型目录下的纹理。
- **设置**：调整主题、语言和源码编辑器偏好；低频工具位于侧栏的“工具”分组。

## 本地历史

用「版本 / 恢复点」而不是 Git 术语。已有远端仓库不会被自动改写。恢复会回到一致快照。

## MCP 权限

本机 MCP 三档：只读、工作区、完全访问。删除工作区、导出凭据、对外发布、启用 Java 插件必须你亲自确认。AI 不能替你打开 Java 插件。

## Blockbench 与资源包

可选安装、社区 MCP 连接测试和当前自动建模边界见 [连接 Blockbench](./blockbench-setup.md)。

模型和纹理可以往返 Blockbench。资源包可以导出 ZIP，并准备到 `run/resourcepacks`。产品不会自动启动 Minecraft。Fabric 1.21.1 测试客户端已验证 ResourceManager 会加载该包。

## 数据包

数据包是不依赖 Fabric 或 NeoForge 的独立工作区，产物是可直接放进存档 `datapacks` 目录的 ZIP。模组里的配方、战利品表、进度、函数和标签仍在模组工作区中用对应的模组元素制作，不需要另建数据包。

0.1.21 起，「新建工作区」的「独立数据包」一行提供 `datapack-26.1.x`、`datapack-1.21.1` 和 `datapack-1.20.1`，0.2.0 起增加 `datapack-26.3.x`，也可以从已有的数据包 ZIP 开始。MCP 与 headless 的 `list_new_workspace_generators` 以 `loader: "data_pack"` 列出它们，打开后的工作区类型为 `data_pack`。校验、构建和导出会先检查游戏无法加载的内容。各版本提供的元素类型、导入规则、内容检查和游戏内测试见[数据包工作区](data-packs.md)（[English](data-packs.en.md)）。

## 加载器迁移

只做同版本 Fabric↔NeoForge 的安全拷贝。源工作区只读。预览报告里的阻断项没清完，不要当成迁移成功。

## 插件

- A：资源/生成器模板
- B：不碰 Swing 的 Java 逻辑
- C：Swing 界面，走旧版窗口
- X：拒绝或不兼容

Java 插件默认关闭，启用即完全本机信任。兼容中心列出已安装插件，以及上游工具是走新 UI、旧版窗口，还是明确不支持。

## 国内网络

首次启动会询问你是否在中国大陆。选“是”后，Copperbench 会把 Gradle 发行版改到华为云镜像，把 Maven Central / Plugin Portal 改到阿里云镜像，并把 Minecraft 库（`libraries.minecraft.net`）改到 BMCLAPI。这些文件写在 `%USERPROFILE%\.copperbench\gradle`，不是系统全局 `\.gradle`。该目录是所有工作区共用的 Gradle 用户主目录：发行包和 Maven 缓存只下一次。若官方源和国内镜像 URL 不同，产品会把已解压的同一份 Gradle 复制到对应哈希目录，避免重下。安装包若带了 `gradle-dists`，启动时会预填到这个目录。

Fabric Maven 与 NeoForge 专用仓库仍走官方地址。之后可在「设置 → 构建与运行」中开关「中国大陆镜像」。关闭后，镜像脚本会立即从上述目录删除，Maven 仓库与 Minecraft 库恢复官方源；新生成的工作区使用 `services.gradle.org`，已有工作区的 Gradle 发行版地址在下次生成时改回官方地址。若创建工作区时卡在 `services.gradle.org`，失败对话框也可以直接配置国内源并重试。

## 检查更新

在「帮助与关于」中选择「检查更新」，按提示更新。完整安装包和应用内更新组件均来自对应平台的正式 Release，入口见[当前下载](../releases/current.md)。

## 安装与卸载

统一图形安装器的中英步骤见[图形安装指南](./graphical-installation.md)，360 等安全软件的具体检测见[安全告警处理](./security-alerts.md)。

目标平台为 Windows 11 x64（build 22000 及以上）和 Ubuntu 24.04 LTS x86_64（GNOME Wayland / Xorg）；各平台包的实际验证范围见[当前下载](../releases/current.md)。Windows 10 会在安装器和启动时被拒绝；其他 Linux 发行版和架构尚未验证。安装入口见[快速开始](./getting-started.md)和 [Linux 安装说明](./linux-installation.md)。

安装后默认打开新产品外壳（无边框 JCEF 工作台）。若要旧版 Swing 工作区，启动时加 `-Dcopperbench.productShell=false`。

卸载默认保留用户设置，包括 Windows 的 `.copperbench` 和 Linux 的 XDG 配置。你自己选的工作区目录不会被卸载删除。GitHub 安装包没有 Authenticode 签名；Windows SmartScreen 可能提示“已保护你的电脑”，这是预期行为。
