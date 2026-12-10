# Current downloads / 当前下载

Copperbench Windows 与 Linux **0.2.0** 均已正式发布。上游基线升级到 MCreator 2026.3.49611，Minecraft 26.3 成为 Fabric 和 NeoForge 正式支持的轨道；早期 26.3 预览工作区第一次打开时自动迁移（锁文件移到备份目录并写出报告，不删除）；26.1.2 不再用于新建工作区；新建的 NeoForge 1.21.1 工作区改用 21.1.265；另外采纳上游安全修复，并修正通过 SDK、MCP 新建带刷怪蛋的生物和食物使用时长、所属进程已结束的任务记录，以及 NeoForge 1.20.1 的数据目录。用 0.2.0 保存过的工作区不保证还能在 0.1.x 中正确打开，升级前请备份重要工作区。

| Platform / 平台 | Stable release / 稳定版 | Packages / 格式 | Installation / 安装 |
| --- | --- | --- | --- |
| Windows 11 x64 | [0.2.0](https://github.com/Lotulune/Copperbench/releases/tag/v0.2.0), published 2026-12-10T17:31:24Z | 图形安装 EXE · Portable ZIP · MSIX · 应用内更新组件 | [简体中文](../user/getting-started.md) · [English](../user/getting-started.en.md) |
| Ubuntu 24.04 LTS x86_64 | [0.2.0](https://github.com/Lotulune/Copperbench/releases/tag/v0.2.0-linux-stable), published 2026-12-10T20:03:03Z | 图形安装 Setup.tar.gz · Debian .deb · Portable .tar.gz · 应用内更新组件 | [简体中文](../user/linux-installation.md) · [English](../user/linux-installation.en.md) |

使用同一 Release 的校验文件：Windows 为 `SHA256SUMS.txt`，Linux 为 `linux-candidate-sha256.txt`。Windows 包保持 Authenticode 未签名分发；首次构建需要联网，Blockbench 与创作 CLI 单独安装和配置。

## Release scope / 版本验证范围

- 两平台二进制源码均为签名标签 `v0.2.0` 所在的 `bec2c34364a29ff116ade3e3cca83d2a5e602806`。Linux 签名发布标签指向 `b2a5f2b927fe81b659b94681c4bf46d528292d42`，它在该源码之上只增加了 Linux 固定授权，直接晋级已验证的固定候选文件。
- Windows 全部 21 项公开资产经独立下载、逐文件哈希、校验清单和来源核验，见[Windows 发布记录](../testing/maintenance-release-0.2.0.md)。两平台都带有全部 6 个 Gradle 发行版的更新组件。
- Linux 13 项候选门禁、独立消费者与完整草稿下载比对通过，20 项公开资产与固定候选及授权一致，见[Linux 发布记录](../testing/linux-publication-0.2.0.md)。
- [公开包安装验收](../testing/installed-release-0.2.0.md)记录隔离云端的安装、0.1.22 升级、用户文件保留与卸载结果及限制。发布前，同步分支的本地 Windows 候选（不是发布字节）在安装后验收了 Fabric 26.3 与 NeoForge 26.3 的游戏内检查和 26.3 预览工作区迁移，见 [Windows 发布记录](../testing/maintenance-release-0.2.0.md)；26.3 没有在 Linux 上构建或运行，完整 GNOME/Wayland 与玩家操作认证未扩展，Linux 保持 `formalSupportClaim=false`。

[Windows 0.1.22](../testing/maintenance-release-0.1.22.md)和 [Linux 0.1.22](../testing/linux-publication-0.1.22.md)保留各自源码、包哈希与范围。随包文档保留构建时的文本；后续记录不改变已发布字节。
