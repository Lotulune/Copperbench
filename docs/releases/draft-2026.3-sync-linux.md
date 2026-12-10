# Copperbench 0.2.0 — Linux x86_64（草稿）

> 草稿：版本号定为 0.2.0。版本号在发布准备 PR 中提升，届时把本文件改名为 `v0.2.0-linux.md`，删除本提示，并按 Linux 固定候选的实际门禁结果补全验证范围。Linux 候选需要在 CI 中打包，推送前尚未构建或验证。

本版本包含 [Windows 说明草稿](draft-2026.3-sync.md)中的全部变化：上游基线升级到 MCreator 2026.3.49611，Minecraft 26.3 成为 Fabric 和 NeoForge 正式支持的最新稳定轨，26.3 预览工作区在第一次打开时迁移（预览的锁文件移到 `.copperbench/migrations/preview-26.3/` 并写出报告，不删除），26.1.2 不再用于新建工作区，新建的 NeoForge 1.21.1 工作区改用 21.1.265，采纳上游安全修复，以及 SDK、MCP 和 headless 新建带刷怪蛋生物和食物使用时长的修复。

**English:** Linux ships the same changes as Windows: the MCreator 2026.3.49611 base, Minecraft 26.3 supported for Fabric and NeoForge, migration of earlier 26.3 preview workspaces (lock files moved and reported, not deleted), no new 26.1.2 workspaces, NeoForge 1.21.1 at 21.1.265 for new workspaces, upstream security fixes, and the SDK/MCP/headless spawn egg and food use duration fixes.

目标平台为 Ubuntu 24.04 LTS x86_64，提供图形安装 Setup.tar.gz、Debian .deb、便携 .tar.gz 和应用内更新组件。使用同一 Release 的 `linux-candidate-sha256.txt` 核对下载；安装步骤见[中文](../user/linux-installation.md)或 [English](../user/linux-installation.en.md)。Linux 包内置 Gradle 9.8.2 和 9.7.1，供新建的 26.3 工作区使用。

**验证范围（待补全）：** <Linux 固定候选的门禁、独立消费者核验和发布比对结果。完整 GNOME/Wayland 安装与玩家操作认证范围不变，`formalSupportClaim=false`。>

各平台公开状态以[当前下载](current.md)为准。
