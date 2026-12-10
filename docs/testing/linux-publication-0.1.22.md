# Linux 0.1.22 publication

[Linux v0.1.22-linux-stable](https://github.com/Lotulune/Copperbench/releases/tag/v0.1.22-linux-stable) was published at **2026-12-07T14:28:42Z**. Its signed tag points to `eb9223f16a1f665705a7cdfedcb498525cad73a1`, the merge of the authorization in [PR #207](https://github.com/Lotulune/Copperbench/pull/207). The binary source remains `b2da4d8ab8fd96e44632e15f59decb4f6116f4b2`, the merge of the release preparation. The Windows packages were built from `e23f55ea2`; between the two sources only `docs/testing/maintenance-release-0.1.22.md` and `product-status.json` changed.

The release passed these steps:

- The [main producer](https://github.com/Lotulune/Copperbench/actions/runs/47677357278) passed all thirteen required candidate steps.
- The [independent consumer](https://github.com/Lotulune/Copperbench/actions/runs/47824644264) verified every frozen file, the exact source and run provenance, and the package contents.
- The [digest-bound authorization](maintenance-linux-0.1.22.md) permits only candidate `sha256:15d82efff86818d4c9d741bf4ff19ec9bb244024a8b001df39f265271fa346ab`.
- The [promotion](https://github.com/Lotulune/Copperbench/actions/runs/47840820308) was dispatched from the signed tag ref. Before publication it verified the signed latest-main source, the allowed source delta, every frozen file and complete downloaded-draft equality. Its production deployment was approved on the repository owner's instruction.

## Public assets

All 18 public asset digests were checked against the frozen candidate and authorization:

- The 16 files listed in `linux-candidate-sha256.txt` match it exactly, and that list is itself a candidate file. The published list has the same SHA-256 as the one the consumer verified.
- The remaining asset, `LINUX-RELEASE-AUTHORIZATION.json`, has the same SHA-256 as `release-control/linux-candidate-authorization.json` on `main`.

The check compared the GitHub release API digests with the consumer's checksum list. Release assets and workflow records are the permanent retrieval points.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| [Copperbench.0.1.22.Linux.x86_64.Setup.tar.gz](https://github.com/Lotulune/Copperbench/releases/download/v0.1.22-linux-stable/Copperbench.0.1.22.Linux.x86_64.Setup.tar.gz) | 1117065627 | `f5f4867bd70bd386e444614af9c467d54d675c096cf6eeb0302be1abb51503c2` |
| [copperbench_0.1.22_amd64.deb](https://github.com/Lotulune/Copperbench/releases/download/v0.1.22-linux-stable/copperbench_0.1.22_amd64.deb) | 1031541874 | `9c2aa6858a7b77f8333facb4a78158ac9a08d4adef515175597ce842e1d1f3eb` |
| [Copperbench.0.1.22.Linux.x86_64.tar.gz](https://github.com/Lotulune/Copperbench/releases/download/v0.1.22-linux-stable/Copperbench.0.1.22.Linux.x86_64.tar.gz) | 1114076571 | `eff358f2561e1f0639ccf5a6677c76d84e550690f53f5166278f4869ab0a1cd0` |

Installation, upgrade, user-file retention and removal results are recorded separately in [public-package acceptance](installed-release-0.1.22.md).

This release does not claim full GNOME/Wayland desktop, real-account CLI or player-controlled gameplay certification; `formalSupportClaim=false`. GitHub's normalization of spaces to dots in file names keeps the frozen bytes. Historical records keep their original source and environment.

[Windows publication](maintenance-release-0.1.22.md) and [current downloads](../releases/current.md) cover the other platform and the public entry points.
