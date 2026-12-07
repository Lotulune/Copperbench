# 当前状态与发布能力

各平台当前稳定版、下载链接、二进制源提交和包级验证范围统一见[当前下载](releases/current.md)。Windows 与 Linux 独立发布，版本和验证范围可能不同。

本页概述当前源码能力与验证分层。安装包包含哪些改动、完成了哪些安装或玩法检查，以对应发布记录为准；仓库中的后续改动不会改变已发布的包。

| 层次 | 范围 | 入口与证据 |
| --- | --- | --- |
| **已发布产物** | 按平台查看当前版本、包格式、源码身份、资产摘要及验证范围 | [当前下载与发布记录](releases/current.md) |
| **当前源码能力** | 首启与工作区创作引导、普通／精确交付、草稿保护和外部修改恢复、编译诊断定位、SDK 增量恢复与计量、双语离线安装器；贡献者可按改动层选择验证 | [首作](user/first-creation.md) · [构建与导出](user/build-and-export.md) · [贡献指南](../CONTRIBUTING.md) |
| **源码检查** | 单元、契约、浏览器、CI 和候选检查分别绑定实际检出的源码；检查通过不自动构成公开包安装或玩法通过 | [测试与证据索引](testing/README.md) |
| **历史验收** | VM r14/r12、C1–C4、Linux run3 和十三项补修保留原来源、失败和复验，不转作新包的完整安装／玩法通过 | [历史优化报告](testing/optimization-2026-10-15.md) |
| **预览与协商边界** | 26.3 需显式预览；editor schema 1.1、字段发现、doctor、生成预检和版本复制仍按各自合同与授权范围使用 | [编辑器](ai/editor-schema.md) · [版本复制](ai/version-copy-upgrade.md) · [Agent](ai/getting-started.md) |
| **包级验收边界** | 最终包安装／升级／卸载、GNOME Wayland/Xorg、Blockbench 往返、偏好迁移、玩家玩法和同世界重开按各包记录确认；旧性能和缓存结论保留原范围 | [平台验证范围](releases/current.md) |

## 0.1.22 发布快照

Windows 与 Linux **0.1.22** 已公开，下载链接与核验见[当前下载](releases/current.md)。Windows 二进制源码为 `e23f55ea27787136646a087de7ef3c9087e02aaf`，Linux 为 `b2da4d8ab8fd96e44632e15f59decb4f6116f4b2`，两者之间只改了发布记录和 `product-status.json`；Linux 签名发布标签指向 `eb9223f16a1f665705a7cdfedcb498525cad73a1`。

| 层次 | 范围 | 入口与证据 |
| --- | --- | --- |
| **0.1.22 更新** | 修复 0.1.21 试用问题：Fabric 1.21.1 模板移植到 1.21.1，Fabric 1.20.1 与 26.1.2 复查，原版引用不再变成空气，保存时不再留下已删除的条目，无人值守新建工作区 | [Windows 变更](releases/v0.1.22.md) · [Linux 变更](releases/v0.1.22-linux.md) |
| **发布验证** | Windows 公开资产与更新组件核验；Linux 候选、独立消费者、签名授权及完整草稿比对 | [Windows 记录](testing/maintenance-release-0.1.22.md) · [Linux 记录](testing/linux-publication-0.1.22.md) |
| **验证范围** | 试用问题在 Fabric 1.21.1 客户端中由玩家验收，使用的是开发导出版而非发布字节；本地构建的便携包在发布前验收无人值守新建与 Fabric 1.21.1／1.20.1 构建；发布校验和云端安装验收分别记录；其他加载器与版本的玩法、完整桌面认证未扩展，Linux `formalSupportClaim=false` | [包级验收](testing/installed-release-0.1.22.md) · [Linux 固定授权](testing/maintenance-linux-0.1.22.md) |

## 支持范围

桌面目标：Windows 11 x64、Ubuntu 24.04 LTS x86_64（GNOME Wayland／Xorg）。公开支持的 Java 生成器：Fabric 和 NeoForge，覆盖 **26.2、26.1.2、1.21.1、1.20.1**；另有需显式启用的 **26.3 预览**和独立的 `resourcepack-1.21.1`。0.1.21 起还可新建独立[数据包](user/README.md#数据包)工作区（`datapack-26.1.x`、`datapack-1.21.1`、`datapack-1.20.1`），26.2 与 26.3 没有数据包生成器。0.1.21 起还能[打开不是由 Copperbench 创建的 Fabric／NeoForge Gradle 工程](user/README.md#打开已有的-gradle-工程)（模组是根工程或其中一个模块），目标须是上述正式轨道（不含 26.3 预览）。每个工作区只有一个活动生成器，实际安装项查新建工作区列表或 `list_new_workspace_generators`，当前环境查 `get_workspace_environment`，矩阵查 `get_version_tracks`。

“支持轨道”表示该轨道已有相应生成、构建或运行记录，不表示所有元素组合、所有玩法或每个新安装包都重新验收过。完整历史保留在[测试索引](testing/README.md)，不随源码新增自动升级为当前产物证据。

## 改动后补哪些验收

| 改动影响 | 本次应补的检查 |
| --- | --- |
| 纯文档、About 和工具说明 | 内容、链接及相应帮助页 |
| 输入校验／保存边界 | 缺省、null、错类型、嵌套路径、修复重试；真实工作区失败后元素、文件、revision 不变；后期失败回滚 |
| 前端依赖 | 锁文件审计、实际依赖链、生产构建、受影响的界面／Blockly 路径 |
| JDK／安装／启动路径 | 对应平台的新候选安装与启动验收，绑定源码与包哈希 |
| MCP／Agent 路径 | 协议与权限、真实工作区修改／失败／修复链；涉及桌面配对时补桌面链路 |
| 客户端／玩法／持久化 | 用隔离工作区和新世界观察玩家行为；持久化须保存、正常退出客户端，再由新进程打开同一世界，并确认两次退出、日志和任务终态 |

只重新打开实际受影响的门禁。既有通过记录保留原来的提交、包哈希、平台和场景；新结论写入对应检查记录。
