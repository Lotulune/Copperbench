# Linux 0.1.21 publication

[Linux v0.1.21-linux-stable](https://github.com/Lotulune/Copperbench/releases/tag/v0.1.21-linux-stable) was published at **2026-12-01T20:42:42Z**. Its signed tag points to `c577abbfaaa2bb4ca0a2043cb21f283fcac617a0`, the merge of the authorization in [PR #198](https://github.com/Lotulune/Copperbench/pull/198). The binary source remains `18fa33ee559e92eb956b5a5d6cb2e7a033af2aa0`.

The release passed these steps:

- The [main producer](https://github.com/Lotulune/Copperbench/actions/runs/46710986971) passed all thirteen required candidate steps.
- The [independent consumer](https://github.com/Lotulune/Copperbench/actions/runs/46725687778) verified every frozen file, the exact source and run provenance, and the package contents.
- The [digest-bound authorization](maintenance-linux-0.1.21.md) permits only candidate `sha256:af9a2f95a4f39f7fababe77cbf9893654e54bfdd22866649c37509799ef98cf1`.
- The [promotion](https://github.com/Lotulune/Copperbench/actions/runs/46739614852) was dispatched from the signed tag ref. Before publication it verified the signed latest-main source, the allowed source delta, every frozen file and complete downloaded-draft equality. Its production deployment was approved on the repository owner's instruction.

## Public assets

All 18 public asset digests were checked against the frozen candidate and authorization:

- The 16 files listed in `linux-candidate-sha256.txt` match it exactly, and that list is itself a candidate file.
- The remaining asset, `LINUX-RELEASE-AUTHORIZATION.json`, has the same SHA-256 as `release-control/linux-candidate-authorization.json` on `main`.

The check compared the GitHub release API digests with the consumer's checksum list. Release assets and workflow records are the permanent retrieval points.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| [Copperbench.0.1.21.Linux.x86_64.Setup.tar.gz](https://github.com/Lotulune/Copperbench/releases/download/v0.1.21-linux-stable/Copperbench.0.1.21.Linux.x86_64.Setup.tar.gz) | 1117019860 | `b373f2e8ace756de7d69dd54c959c789baeaaf76c732caa9c21e40f667f4d608` |
| [copperbench_0.1.21_amd64.deb](https://github.com/Lotulune/Copperbench/releases/download/v0.1.21-linux-stable/copperbench_0.1.21_amd64.deb) | 1031502474 | `4c161abf61f127b2efc4d05d88ee18b3449075d541fa6138b8aa5b9d09d2939e` |
| [Copperbench.0.1.21.Linux.x86_64.tar.gz](https://github.com/Lotulune/Copperbench/releases/download/v0.1.21-linux-stable/Copperbench.0.1.21.Linux.x86_64.tar.gz) | 1114014776 | `78a89c711323539bbc463058fac463fb72db5aad8ddf8ab8ed0f6104e31394b2` |

Installation, upgrade, user-file retention and removal results are recorded separately in [public-package acceptance](installed-release-0.1.21.md).

This release does not claim full GNOME/Wayland desktop, real-account CLI or player-controlled gameplay certification; `formalSupportClaim=false`. GitHub's normalization of spaces to dots in file names keeps the frozen bytes. Historical records keep their original source and environment.

[Windows publication](maintenance-release-0.1.21.md) and [current downloads](../releases/current.md) cover the other platform and the public entry points.
