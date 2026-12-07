# Current downloads / 当前下载

Copperbench Windows 与 Linux **0.1.22** 均已正式发布。修复 0.1.21 试用中发现的问题：Fabric 1.21.1 的剑和其余模板移植到 Minecraft 1.21.1，Fabric 1.20.1 与 Fabric 26.1.2 做了同样的复查；原版引用不再变成空气，删除的语言键和清空的字段重新打开后不再回来；新建工作区可以无人值守。

| Platform / 平台 | Stable release / 稳定版 | Packages / 格式 | Installation / 安装 |
| --- | --- | --- | --- |
| Windows 11 x64 | [0.1.22](https://github.com/Lotulune/Copperbench/releases/tag/v0.1.22), published 2026-12-07T13:16:10Z | 图形安装 EXE · Portable ZIP · MSIX · 应用内更新组件 | [简体中文](../user/getting-started.md) · [English](../user/getting-started.en.md) |
| Ubuntu 24.04 LTS x86_64 | [0.1.22](https://github.com/Lotulune/Copperbench/releases/tag/v0.1.22-linux-stable), published 2026-12-07T14:28:42Z | 图形安装 Setup.tar.gz · Debian .deb · Portable .tar.gz · 应用内更新组件 | [简体中文](../user/linux-installation.md) · [English](../user/linux-installation.en.md) |

使用同一 Release 的校验文件：Windows 为 `SHA256SUMS.txt`，Linux 为 `linux-candidate-sha256.txt`。Windows 包保持 Authenticode 未签名分发；首次构建需要联网，Blockbench 与创作 CLI 单独安装和配置。

## Release scope / 版本验证范围

- Windows 由签名标签 `v0.1.22` 所在的 `e23f55ea27787136646a087de7ef3c9087e02aaf` 构建；Linux 固定候选的二进制源码为 `b2da4d8ab8fd96e44632e15f59decb4f6116f4b2`，两者之间只改了发布记录和 `product-status.json`。Linux 签名发布标签指向 `eb9223f16a1f665705a7cdfedcb498525cad73a1`，直接晋级已验证的固定候选文件。
- Windows 全部 15 项公开资产经独立下载、逐文件哈希、校验清单和来源核验，见[Windows 发布记录](../testing/maintenance-release-0.1.22.md)。
- Linux 13 项候选门禁、独立消费者与完整草稿下载比对通过，18 项公开资产与固定候选及授权一致，见[Linux 发布记录](../testing/linux-publication-0.1.22.md)。
- [公开包安装验收](../testing/installed-release-0.1.22.md)记录隔离云端的安装、0.1.21 升级、用户文件保留与卸载结果及限制。发布前，试用问题在 Fabric 1.21.1 客户端中由玩家验收（使用开发导出版），本地构建的便携包验收了无人值守新建和 Fabric 1.21.1／1.20.1 构建，见 [Windows 发布记录](../testing/maintenance-release-0.1.22.md)；完整 GNOME/Wayland 与玩家操作认证未扩展，Linux 保持 `formalSupportClaim=false`。

[Windows 0.1.21](../testing/maintenance-release-0.1.21.md)和 [Linux 0.1.21](../testing/linux-publication-0.1.21.md)保留各自源码、包哈希与范围。随包文档保留构建时的文本；后续记录不改变已发布字节。
