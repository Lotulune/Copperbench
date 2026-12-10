# Linux 0.2.0 publication

[Linux v0.2.0-linux-stable](https://github.com/Lotulune/Copperbench/releases/tag/v0.2.0-linux-stable) was published at **2026-12-10T20:03:03Z**. Its signed tag points to `b2a5f2b927fe81b659b94681c4bf46d528292d42`, the merge of the authorization in [PR #217](https://github.com/Lotulune/Copperbench/pull/217). The binary source is `bec2c34364a29ff116ade3e3cca83d2a5e602806`, the merge of [PR #216](https://github.com/Lotulune/Copperbench/pull/216). The Windows tag `v0.2.0` is on the same commit, so both platforms ship the same source.

The release passed these steps:

- The [main producer](https://github.com/Lotulune/Copperbench/actions/runs/48595804194) passed all thirteen required candidate steps.
- The [independent consumer](https://github.com/Lotulune/Copperbench/actions/runs/48612226026) verified every frozen file, the exact source and run provenance, and the package contents.
- The [digest-bound authorization](maintenance-linux-0.2.0.md) permits only candidate `sha256:d2f037c67193f03dd91ee8f73f57dca153ed4b3c1c02995b3799a55308ea5725`.
- The [promotion](https://github.com/Lotulune/Copperbench/actions/runs/48629412272) was dispatched from the signed tag ref. Before publication it verified the signed latest-main source, the allowed source delta, every frozen file and complete downloaded-draft equality. Its production deployment was approved on the repository owner's instruction.

## Public assets

All 20 public asset digests were checked against the frozen candidate and authorization:

- The 18 files listed in `linux-candidate-sha256.txt` match it exactly, and that list is itself a candidate file. The published list has the same SHA-256 as the one the consumer verified.
- The remaining asset, `LINUX-RELEASE-AUTHORIZATION.json`, has the same SHA-256 as `release-control/linux-candidate-authorization.json` on `main`.

The check compared the GitHub release API digests with the consumer's checksum list. Release assets and workflow records are the permanent retrieval points.

0.2.0 has two more assets than 0.1.22: the update components for Gradle 9.7.1 and 9.8.2, which new 26.3 workspaces use.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| [Copperbench.0.2.0.Linux.x86_64.Setup.tar.gz](https://github.com/Lotulune/Copperbench/releases/download/v0.2.0-linux-stable/Copperbench.0.2.0.Linux.x86_64.Setup.tar.gz) | 1437248946 | `3b4294fa94c39dd18ba7f26d77d6e5de48089329016d900149e7e0e92a8be655` |
| [copperbench_0.2.0_amd64.deb](https://github.com/Lotulune/Copperbench/releases/download/v0.2.0-linux-stable/copperbench_0.2.0_amd64.deb) | 1342265648 | `3e9708a8cd397030d3973ec717daec7ba9e6f432a81de864f4facccbb1049f40` |
| [Copperbench.0.2.0.Linux.x86_64.tar.gz](https://github.com/Lotulune/Copperbench/releases/download/v0.2.0-linux-stable/Copperbench.0.2.0.Linux.x86_64.tar.gz) | 1434394076 | `9943e7a2671d496d90d633ceb4b1749cd45eb447b52f3eff3f4907d14b7737fd` |

Installation, upgrade, user-file retention and removal results are recorded separately in [public-package acceptance](installed-release-0.2.0.md).

Minecraft 26.3 was not built or run on Linux for this release. This release does not claim full GNOME/Wayland desktop, real-account CLI or player-controlled gameplay certification; `formalSupportClaim=false`. GitHub's normalization of spaces to dots in file names keeps the frozen bytes. Historical records keep their original source and environment.

[Windows publication](maintenance-release-0.2.0.md) and [current downloads](../releases/current.md) cover the other platform and the public entry points.
