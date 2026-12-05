# Current downloads / 当前下载

Copperbench Windows 与 Linux **0.1.21** 均已正式发布。新增数据包工作区，并能打开已有的 Fabric 与 NeoForge Gradle 工程；资产页可以删除文件、按用途筛选纹理并注册声音；内置对话默认让 Agent 直接编写代码再验证。

| Platform / 平台 | Stable release / 稳定版 | Packages / 格式 | Installation / 安装 |
| --- | --- | --- | --- |
| Windows 11 x64 | [0.1.21](https://github.com/Lotulune/Copperbench/releases/tag/v0.1.21), published 2026-12-01T18:51:26Z | 图形安装 EXE · Portable ZIP · MSIX · 应用内更新组件 | [简体中文](../user/getting-started.md) · [English](../user/getting-started.en.md) |
| Ubuntu 24.04 LTS x86_64 | [0.1.21](https://github.com/Lotulune/Copperbench/releases/tag/v0.1.21-linux-stable), published 2026-12-01T20:42:42Z | 图形安装 Setup.tar.gz · Debian .deb · Portable .tar.gz · 应用内更新组件 | [简体中文](../user/linux-installation.md) · [English](../user/linux-installation.en.md) |

使用同一 Release 的校验文件：Windows 为 `SHA256SUMS.txt`，Linux 为 `linux-candidate-sha256.txt`。Windows 包保持 Authenticode 未签名分发；首次构建需要联网，Blockbench 与创作 CLI 单独安装和配置。

## Release scope / 版本验证范围

- 两平台二进制源码为 `18fa33ee559e92eb956b5a5d6cb2e7a033af2aa0`。Windows 使用签名标签 `v0.1.21`；Linux 签名发布标签指向 `c577abbfaaa2bb4ca0a2043cb21f283fcac617a0`，直接晋级已验证的固定候选文件。
- Windows 全部 15 项公开资产经独立下载、逐文件哈希、校验清单和来源核验，见[Windows 发布记录](../testing/maintenance-release-0.1.21.md)。
- Linux 13 项候选门禁、独立消费者与完整草稿下载比对通过，18 项公开资产与固定候选及授权一致，见[Linux 发布记录](../testing/linux-publication-0.1.21.md)。
- [公开包安装验收](../testing/installed-release-0.1.21.md)记录隔离云端的安装、0.1.20 升级、用户文件保留与卸载结果及限制。发布前另用本地构建的便携包验收了接管工程、数据包与桌面入口，见 [Windows 发布记录](../testing/maintenance-release-0.1.21.md)；完整 GNOME/Wayland 与玩家操作认证未扩展，Linux 保持 `formalSupportClaim=false`。

[Windows 0.1.20](../testing/maintenance-release-0.1.20.md)和 [Linux 0.1.20](../testing/linux-publication-0.1.20.md)保留各自源码、包哈希与范围。随包文档保留构建时的文本；后续记录不改变已发布字节。
